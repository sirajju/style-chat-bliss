import { cardLabel, cardPreview, parseCard, type Card } from "./cards";
import { fileLabel, mergeFileInfo, parseFileInfo, type E2EEAttachment } from "./e2ee-files";
import { parseFx } from "./message-fx";
import { OutboxReviewRequired, OutboxTemporaryError, type OutboxPayload } from "./outbox-core";
import axios from "axios";
import { API_BASE, apiServerOrigin } from "./api-base";
import { androidPairingKeyHash, androidPairingTranscript, parseAndroidPairingChallenge, type AndroidPairingChallenge } from "./android-pairing";
import { isSelfChatId, validSelfRecipients } from "./self-chat";
import { parseStatusContent, type StatusContent } from "./status-media";
import {
  b64, createRecovery, decryptEnvelope, decryptWithRecovery, e2eeSupported, encryptPayload, forgetDevice, loadRecovery, localDevice,
  normalizeRecoveryCode, openRecovery, publicKeys, safetyNumber, saveRecovery, setDeviceId,
  type DeviceKey, type Envelope, type Payload, type RecoveryKeys, type Sealed,
} from "./e2ee";

/** Browser side of end-to-end encryption: one instance per page. */

export interface ChatKeys {
  encrypted: boolean;
  self?: boolean;
  members: { userId: string; name: string; me: boolean }[];
  devices: DeviceKey[];
  /** The server refuses a message that leaves out a device of now, when asked to (allDevices). */
  checksDevices?: boolean;
  fetched: number;
}

type Device = Awaited<ReturnType<typeof localDevice>>;

const http = axios.create({ baseURL: API_BASE, withCredentials: true, timeout: 15000, validateStatus: () => true });

const REASONS: Record<string, string> = {
  "not-for-device": "This message was sent before this browser was linked. Enter your recovery key in Settings › Privacy to read it here.",
  "unknown-sender": "Couldn't verify who sent this message.",
  "bad-signature": "This message failed its security check and was hidden.",
  corrupt: "This message couldn't be decrypted.",
  unavailable: "Encryption isn't available in this browser.",
};

function deviceLabel() {
  const ua = navigator.userAgent;
  const browser = /Edg\//.test(ua) ? "Edge" : /Firefox\//.test(ua) ? "Firefox" : /Chrome\//.test(ua) ? "Chrome" : /Safari\//.test(ua) ? "Safari" : "Browser";
  const os = /Android/.test(ua) ? "Android" : /iPhone|iPad/.test(ua) ? "iOS" : /Windows/.test(ua) ? "Windows" : /Mac OS/.test(ua) ? "macOS" : /Linux/.test(ua) ? "Linux" : "";
  return os ? `${browser} on ${os}` : browser;
}

class E2EEClient {
  private device: Promise<Device | null> | null = null;
  private resolveStarted!: () => void;
  private started = new Promise<void>(resolve => { this.resolveStarted = resolve; });
  private userId = "";
  private keys = new Map<string, Promise<ChatKeys | null>>();
  /** The last list the server gave for each chat. Sending may start from it, because the server checks it again. */
  private kept = new Map<string, ChatKeys>();
  private plain = new Map<string, { ok: boolean; text: string; payload?: Payload }>();
  private recovery: Promise<RecoveryKeys | null> = Promise.resolve(null);

  /** Creates or loads this browser's keys and registers them. Safe to call repeatedly. */
  start(userId: string): Promise<Device | null> {
    if (this.device && this.userId === userId) return this.device;
    this.userId = userId;
    this.keys.clear();
    this.kept.clear();
    this.plain.clear();
    this.recovery = e2eeSupported() ? loadRecovery(userId).then(r => r ? { deviceId: r.deviceId, enc: r.enc } : null, () => null) : Promise.resolve(null);
    this.device = (async () => {
      if (!e2eeSupported()) return null;
      try {
        for (let attempt = 0; attempt < 2; attempt++) {
          const d = await localDevice(userId);
          const r = await http.post("/devices", { ...(await publicKeys(d)), label: deviceLabel() });
          if ((r.status === 200 || r.status === 201) && r.data?.id) {
            await setDeviceId(userId, r.data.id);
            return { ...d, deviceId: r.data.id as string };
          }
          if (r.status === 409 && r.data?.code === "DEVICE_REVOKED") { await forgetDevice(userId); continue; } // this browser was unlinked
          return null;
        }
      } catch { /* storage blocked (private mode) or network */ }
      return null;
    })();
    this.resolveStarted();
    return this.device;
  }

  private async me() { await this.started; return this.device; }

  currentUser() { return this.userId; }
  async recoveryHere() { return (await this.recovery)?.deviceId ?? null; }
  /** Starts using a restored recovery key; messages that failed are tried again. */
  useRecovery(keys: RecoveryKeys) {
    this.recovery = Promise.resolve(keys);
    this.plain.clear();
    window.dispatchEvent(new Event("bliss:e2ee-restored"));
  }

  /** This browser's device id, once registered. */
  async currentDeviceId() { return (await this.me())?.deviceId ?? null; }

  /** Sign only the dedicated pairing transcript with this browser's
   * registered signing key, never the recovery key or arbitrary JS bytes. */
  async signAndroidPairing(challenge: AndroidPairingChallenge): Promise<string> {
    const owner = this.userId;
    const me = await this.me();
    if (!owner || this.userId !== owner || !me?.deviceId || me.userId !== owner) throw Error("Current encryption identity unavailable.");
    const checked = parseAndroidPairingChallenge(challenge, challenge.deviceId, me.deviceId, apiServerOrigin());
    if (!checked) throw Error("Pairing challenge does not match this server or device.");
    const keys = await publicKeys(me);
    if (await androidPairingKeyHash(keys.enc, keys.sig) !== checked.e2eeHash) throw Error("Encryption keys do not match the pairing challenge.");
    if (this.userId !== owner) throw Error("Account changed.");
    const signature = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, me.sig.privateKey, androidPairingTranscript(checked));
    if (this.userId !== owner) throw Error("Account changed.");
    return b64(signature);
  }

  /** Device keys for a chat; cached for a short while. */
  chatKeys(chatId: string, force = false): Promise<ChatKeys | null> {
    const cached = this.keys.get(chatId);
    if (cached && !force) return cached.then(k => k && Date.now() - k.fetched < 60000 ? k : this.chatKeys(chatId, true));
    const owner = this.userId;
    const p = http.get("/chats/" + encodeURIComponent(chatId) + "/devices").then(r => {
      const keys = r.status === 200 && Array.isArray(r.data?.devices) ? { ...r.data, fetched: Date.now() } as ChatKeys : null;
      if (owner === this.userId) { if (keys) this.kept.set(chatId, keys); else this.kept.delete(chatId); }
      return keys;
    }).catch(() => null);
    this.keys.set(chatId, p);
    return p;
  }

  /** A forced device-list refetch for decryption, shared by the messages of one page
   * (many old messages from a removed device must not each refetch it). */
  private forced = new Map<string, { at: number; keys: Promise<ChatKeys | null> }>();
  private freshKeys(chatId: string): Promise<ChatKeys | null> {
    const recent = this.forced.get(chatId);
    if (recent && Date.now() - recent.at < 5000 && this.keys.get(chatId) === recent.keys) return recent.keys;
    const keys = this.chatKeys(chatId, true);
    this.forced.set(chatId, { at: Date.now(), keys });
    return keys;
  }

  invalidate(chatId?: string) {
    if (chatId) this.keys.delete(chatId); else this.keys.clear();
    window.dispatchEvent(new Event("bliss:e2ee-keys"));
  }

  /**
   * "verified" when every other member's safety number was marked verified on
   * this browser and still matches; "changed" when one no longer matches.
   */
  async verification(chatId: string): Promise<"verified" | "changed" | null> {
    const keys = await this.chatKeys(chatId);
    const others = keys?.members.filter(m => !m.me) ?? [];
    if (!others.length || !keys) return null;
    const key = this.deviceKey(chatId, keys);
    if (!localStorage.getItem(key)) localStorage.setItem(key, this.deviceList(keys));
    let all = true;
    for (const m of others) {
      const stored = localStorage.getItem(`bliss-verified:${chatId}:${m.userId}`);
      if (!stored) { all = false; continue; }
      const now = await this.safetyNumberWith(chatId, m.userId);
      if (!now || now !== stored) return "changed";
    }
    return all ? "verified" : null;
  }

  /** Who in the chat has no device yet (their messages can't be encrypted to them). */
  missing(k: ChatKeys) {
    return k.members.filter(m => !k.devices.some(d => d.userId === m.userId && !d.revoked));
  }

  private deviceKey(chatId:string,keys:ChatKeys) {
    return "bliss-devices:"+keys.members.find(m=>m.me)?.userId+":"+chatId;
  }

  private deviceList(keys:ChatKeys) {
    return JSON.stringify(keys.devices.filter(d=>!d.revoked).map(d=>[d.userId,d.id,d.enc,d.sig].join(":")).sort());
  }

  // Check the exact recipients used for this send, including retries and file uploads.
  private async checkRecipients(chatId:string,keys:ChatKeys,interactive=true,reviewQueued=false) {
    if ((keys.self || isSelfChatId(chatId)) && !validSelfRecipients(chatId, this.userId, keys)) throw Error("Private chat recipient mismatch");
    const key=this.deviceKey(chatId,keys);
    const previous=localStorage.getItem(key);
    const current=this.deviceList(keys);
    const changed=!!previous && previous!==current;
    const own=keys.members.find(m=>m.me);
    if(!own || own.userId!==this.userId)throw Error("Account changed");
    const signatures=(id:string)=>keys.devices.filter(d=>d.userId===id&&!d.revoked).map(d=>d.sig);
    for(const member of keys.members){
      if(member.me)continue;
      const verified=localStorage.getItem(`bliss-verified:${chatId}:${member.userId}`);
      if(!verified)continue;
      const actual=await safetyNumber({userId:own.userId,keys:signatures(own.userId)},{userId:member.userId,keys:signatures(member.userId)});
      if(verified!==actual){
        if (!interactive) throw new OutboxReviewRequired("Verified safety number changed");
        window.alert("A verified safety number has changed. Open Encryption and verify the new number before sending.");
        throw Error("Verification required");
      }
    }
    if ((changed || reviewQueued) && !interactive) throw new OutboxReviewRequired("Recipient devices changed");
    if((changed || reviewQueued) && !window.confirm(reviewQueued ? "The queued message’s device list is missing or changed. Compare safety numbers if needed. Continue sending to the current devices?" : "The devices or members in this chat have changed. Cancel to compare safety numbers, or continue sending to the current devices."))throw Error("Send cancelled");
    localStorage.setItem(key,current);
  }

  /** The kept list, if it is exactly the devices this browser last approved for the chat. */
  private keptKeys(chatId: string): ChatKeys | null {
    const keys = this.kept.get(chatId);
    if (!keys?.checksDevices || !keys.encrypted) return null;
    try { return localStorage.getItem(this.deviceKey(chatId, keys)) === this.deviceList(keys) ? keys : null; }
    catch { return null; }
  }

  forgetKept(chatId: string) { this.kept.delete(chatId); }

  /** Encrypts without asking for the device list first. Null when that isn't possible: then use encrypt().
   * Send it with allDevices, so the server refuses it if the devices have changed since. */
  async encryptKept(chatId: string, payload: Payload): Promise<Envelope | null> {
    const keys = this.keptKeys(chatId);
    const me = keys && await this.me();
    if (!keys || !me?.deviceId || !keys.devices.some(d => d.id === me.deviceId && !d.revoked)) return null;
    // Anything to ask about is asked with a fresh list.
    try { await this.checkRecipients(chatId, keys, false); } catch { return null; }
    return encryptPayload(chatId, me, keys.devices, payload);
  }

  /** Capture only the previously checked recipients, without a network call. */
  outboxRecipients(owner: string, chatId: string): string | null {
    if (owner !== this.userId) return null;
    try { return localStorage.getItem("bliss-devices:"+owner+":"+chatId); }
    catch { return null; }
  }

  /** Never fall back to plaintext or change recipients on unattended retry. */
  async encryptOutbox(owner: string, chatId: string, payload: OutboxPayload, interactive: boolean, fresh = false) {
    const me = await this.me();
    if (owner !== this.userId) throw new OutboxReviewRequired("Account changed");
    // The list this message was written for can be used as it is: the server takes a queued message only when it
    // is for exactly the devices of now. If it isn't, the caller comes back for a fresh one.
    const kept = fresh || interactive ? null : this.keptKeys(chatId);
    const known = !!kept && payload.recipients === this.deviceList(kept) && payload.device === me?.deviceId;
    const keys = known ? kept : await this.chatKeys(chatId, true);
    if (!keys) throw new OutboxTemporaryError("Device list unavailable");
    if (owner !== this.userId || !keys.encrypted || keys.members.length !== 2 ||
        !keys.members.some(member=>member.me && member.userId===owner) ||
        !me?.deviceId || me.userId!==owner || !keys.devices.some(d=>d.id===me.deviceId && d.userId===owner && !d.revoked) || this.missing(keys).length)
      throw new OutboxReviewRequired("Encryption or device availability changed");
    const recipients = this.deviceList(keys);
    const changed = payload.recipients !== recipients || payload.device !== me.deviceId;
    if (changed && !interactive) throw new OutboxReviewRequired("Review current recipient devices");
    try { await this.checkRecipients(chatId, keys, interactive, changed); }
    catch { throw new OutboxReviewRequired("Check the conversation encryption details before retrying"); }
    if(owner !== this.userId) throw new OutboxReviewRequired("Account changed");
    const envelope=await encryptPayload(chatId, me, keys.devices, {t:payload.text,...(payload.fx?{x:payload.fx}:{})});
    return { envelope, payload: {...payload, recipients, device:me.deviceId}, kept: known };
  }

  /** Whether a message sent now would be encrypted; throws if it must be but can't. */
  async mode(chatId: string, _force = false): Promise<"e2ee" | "plain"> {
    const me = await this.me();
    const keys = await this.chatKeys(chatId, true);
    if (!keys) throw new Error("keys unavailable");
    await this.checkRecipients(chatId,keys);
    const ready = !!me?.deviceId && keys.devices.some(d => d.id === me.deviceId && !d.revoked);
    if (!ready) {
      if (keys.encrypted) throw new Error("this browser has no encryption keys");
      return "plain";
    }
    return !keys.encrypted && this.missing(keys).length ? "plain" : "e2ee";
  }

  async encrypt(chatId: string, payload: Payload, _force = false): Promise<Envelope | null> {
    const me = await this.me();
    const keys = await this.chatKeys(chatId, true);
    if (!keys) throw new Error("keys unavailable");
    await this.checkRecipients(chatId,keys);
    const ready = !!me?.deviceId && keys.devices.some(d => d.id === me.deviceId && !d.revoked);
    if (!ready) {
      if (keys.encrypted) throw new Error("this browser has no encryption keys");
      return null;
    }
    if (!keys.encrypted && this.missing(keys).length) return null;
    return encryptPayload(chatId, me!, keys.devices, payload);
  }

  async encryptStatus(chatId: string, payload: Payload) {
    const me = await this.me();
    const keys = await this.chatKeys(chatId, true);
    if (!me?.deviceId || !keys || keys.self || keys.members.length !== 2 ||
        new Set(keys.members.map(m => m.userId)).size !== 2 ||
        keys.devices.some(d => !keys.members.some(m => m.userId === d.userId)) ||
        this.missing(keys).length) throw Error("Missing device or invalid status audience");
    await this.checkRecipients(chatId, keys);
    return encryptPayload("status:" + chatId, me, keys.devices, payload);
  }

  async openStatus(chatId: string, author: string, envelope: Envelope, mediaId?: unknown): Promise<StatusContent | null> {
    if (!envelope || typeof envelope.s !== "string") return null;
    const me = await this.me();
    let keys = await this.chatKeys(chatId);
    let devices = new Map(keys?.devices.map(d => [d.id, d]));
    if (!devices.has(envelope.s)) {
      keys = await this.chatKeys(chatId, true);
      devices = new Map(keys?.devices.map(d => [d.id, d]));
    }
    if (!me || devices.get(envelope.s)?.userId !== author) return null;
    let result = await decryptEnvelope("status:" + chatId, me, envelope, devices);
    if (!result.ok && (result as {reason: string}).reason === "not-for-device") {
      const rec = await this.recovery;
      if (rec && envelope.k?.some(k => k.d === rec.deviceId))
        result = await decryptWithRecovery("status:" + chatId, this.userId, rec, envelope, devices);
    }
    return result.ok ? parseStatusContent(result.payload, mediaId) : null;
  }

  private async open(chatId: string, env: Envelope): Promise<{ ok: boolean; text: string; payload?: Payload }> {
    const cacheKey = chatId + ":" + env.sig;
    const hit = this.plain.get(cacheKey);
    if (hit) return hit;
    const me = await this.me();
    if (!me) return { ok: false, text: REASONS.unavailable };
    let keys = await this.chatKeys(chatId);
    let map = new Map((keys?.devices || []).map(d => [d.id, d]));
    if (!map.has(env.s)) { keys = await this.freshKeys(chatId); map = new Map((keys?.devices || []).map(d => [d.id, d])); }
    let out = await decryptEnvelope(chatId, me, env, map);
    if (out.ok !== true && (out as { reason: string }).reason === "not-for-device") {
      const rec = await this.recovery;
      if (rec && env.k?.some(k => k.d === rec.deviceId)) out = await decryptWithRecovery(chatId, this.userId, rec, env, map);
    }
    if (out.ok === true) {
      const result = { ok: true, text: typeof out.payload.t === "string" ? out.payload.t : "", payload: out.payload };
      this.plain.set(cacheKey, result);
      return result;
    }
    const failed = out as { ok: false; reason: string };
    const result = { ok: false, text: REASONS[failed.reason] };
    if (failed.reason !== "unknown-sender") this.plain.set(cacheKey, result); // a new device may appear later
    return result;
  }

  /** Replaces envelopes with readable text; undecryptable ones get an explanation. */
  async decryptMessages<T extends { text: string; card?: Card; forwarded?: boolean; e2ee?: unknown; encrypted?: boolean; e2eeError?: boolean; replyTo?: { text: string; e2ee?: unknown }; attachment?: E2EEAttachment }>(chatId: string, list: T[]): Promise<T[]> {
    if (!list.some(m => m.e2ee || m.replyTo?.e2ee)) return list;
    return Promise.all(list.map(async m => {
      let next = m;
      if (m.e2ee) {
        const r = await this.open(chatId, m.e2ee as Envelope);
        next = { ...next, text: r.text, encrypted: true, e2eeError: !r.ok || undefined };
        const card = r.ok ? parseCard(r.payload?.c) : undefined;
        if (card) next = { ...next, card };
        // A card this version can't read (unknown type or invalid fields): keep
        // the message and show its text, or say what it is when there is none.
        else if (r.ok && r.payload?.c !== undefined && !r.text.trim() && !r.payload?.f) next = { ...next, text: "This message isn't supported on this version of Bliss." };
        const fx = r.ok ? parseFx(r.payload?.x) : undefined;
        if (fx) next = { ...next, fx };
        if (r.ok && r.payload?.fw === true) next = { ...next, forwarded: true };
        const f = r.ok ? parseFileInfo(r.payload?.f) : undefined;
        if (m.attachment?.encrypted) {
          next = f ? { ...next, attachment: mergeFileInfo(m.attachment, f) } : { ...next, attachment: undefined, e2eeError: true, text: r.ok ? "🔒 This file couldn't be read." : r.text };
        }
      }
      if (m.replyTo?.e2ee) {
        const r = await this.open(chatId, m.replyTo.e2ee as Envelope);
        const f = r.ok ? parseFileInfo(r.payload?.f) : undefined;
        const rc = r.ok ? parseCard(r.payload?.c) : undefined;
        const gift = r.ok && parseFx(r.payload?.x)?.g;
        next = { ...next, replyTo: { ...m.replyTo, text: r.ok ? gift ? "🎁 Gift" : r.text || (rc ? cardLabel(rc) : f ? fileLabel(f) : "") : "🔒 Encrypted message" } };
      }
      return next;
    }));
  }

  /** Chat-list previews of encrypted last messages. */
  async decryptPreviews<T extends { id: string; lastMessage: string; lastE2ee?: unknown; name?: string; lastSenderName?: string; lastOwn?: boolean }>(chats: T[]): Promise<T[]> {
    return Promise.all(chats.map(async c => {
      if (!c.lastE2ee) return c;
      const r = await this.open(c.id, c.lastE2ee as Envelope);
      const f = r.ok ? parseFileInfo(r.payload?.f) : undefined;
      const card = r.ok ? parseCard(r.payload?.c) : undefined;
      const gift = r.ok && parseFx(r.payload?.x)?.g;
      const who = c.lastOwn ? "You" : c.lastSenderName || c.name || "Someone";
      return { ...c, lastMessage: r.ok ? gift ? "🎁 Gift" : card ? cardPreview(card, r.text, who) : r.text || (f ? fileLabel(f) : "") : "🔒 Encrypted message" };
    }));
  }

  /** Safety number between me and another member, from the chat's device list. */
  async safetyNumberWith(chatId: string, otherUserId: string): Promise<string | null> {
    const keys = await this.chatKeys(chatId, true);
    if (!keys) return null;
    const me = keys.members.find(m => m.me);
    if (!me) return null;
    const of = (uid: string) => keys.devices.filter(d => d.userId === uid && !d.revoked).map(d => d.sig);
    if (!of(me.userId).length || !of(otherUserId).length) return null;
    return safetyNumber({ userId: me.userId, keys: of(me.userId) }, { userId: otherUserId, keys: of(otherUserId) });
  }
}

export const e2ee = new E2EEClient();

export type RecoveryStatus = { on: false } | { on: true; created: number; deviceId: string; here: boolean };

/** Recovery key: lets a newly linked browser read older messages. */
export const recoveryKey = {
  async status(): Promise<RecoveryStatus | null> {
    const r = await http.get("/e2ee/recovery");
    if (r.status === 404) return { on: false };
    if (r.status !== 200) return null;
    const local = await e2ee.recoveryHere();
    return { on: true, created: r.data.created, deviceId: r.data.deviceId, here: local === r.data.deviceId };
  },
  /** Creates (or replaces) the recovery key; returns the code to show once. */
  async create(): Promise<string> {
    const userId = e2ee.currentUser();
    if (!userId) throw new Error("not signed in");
    const made = await createRecovery(userId);
    const r = await http.put("/e2ee/recovery", { enc: made.enc, sig: made.sig, sealed: made.sealed });
    if (r.status !== 201) throw Object.assign(new Error("recovery not saved"), { code: r.data?.code });
    e2ee.invalidate();
    return made.code;
  },
  /** Unlocks older messages on this browser. */
  async restore(code: string): Promise<"ok" | "invalid" | "wrong" | "none" | "error"> {
    const userId = e2ee.currentUser();
    if (!userId || !normalizeRecoveryCode(code)) return "invalid";
    const r = await http.get("/e2ee/recovery");
    if (r.status === 404) return "none";
    if (r.status !== 200) return "error";
    let opened;
    try { opened = await openRecovery(userId, code, r.data.sealed as Sealed); } catch { return "wrong"; }
    await saveRecovery(userId, { deviceId: r.data.deviceId, enc: opened.enc });
    e2ee.useRecovery({ deviceId: r.data.deviceId, enc: opened.enc });
    return "ok";
  },
  async turnOff(): Promise<boolean> {
    const r = await http.delete("/e2ee/recovery");
    e2ee.invalidate();
    return r.status === 200;
  },
};
