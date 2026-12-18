import { fileLabel, mergeFileInfo, parseFileInfo, type E2EEAttachment } from "./e2ee-files";
import axios from "axios";
import {
  decryptEnvelope, e2eeSupported, encryptPayload, forgetDevice, localDevice, publicKeys, safetyNumber, setDeviceId,
  type DeviceKey, type Envelope, type Payload,
} from "./e2ee";

/** Browser side of end-to-end encryption: one instance per page. */

export interface ChatKeys {
  encrypted: boolean;
  members: { userId: string; name: string; me: boolean }[];
  devices: DeviceKey[];
  fetched: number;
}

type Device = Awaited<ReturnType<typeof localDevice>>;

const http = axios.create({ baseURL: import.meta.env.VITE_API_BASE_URL || "/api", withCredentials: true, timeout: 15000, validateStatus: () => true });

const REASONS: Record<string, string> = {
  "not-for-device": "This message was sent before this browser was linked, so it can't be read here.",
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
  private plain = new Map<string, { ok: boolean; text: string; payload?: Payload }>();

  /** Creates or loads this browser's keys and registers them. Safe to call repeatedly. */
  start(userId: string): Promise<Device | null> {
    if (this.device && this.userId === userId) return this.device;
    this.userId = userId;
    this.keys.clear();
    this.plain.clear();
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

  /** This browser's device id, once registered. */
  async currentDeviceId() { return (await this.me())?.deviceId ?? null; }

  /** Device keys for a chat; cached for a short while. */
  chatKeys(chatId: string, force = false): Promise<ChatKeys | null> {
    const cached = this.keys.get(chatId);
    if (cached && !force) return cached.then(k => k && Date.now() - k.fetched < 60000 ? k : this.chatKeys(chatId, true));
    const p = http.get("/chats/" + encodeURIComponent(chatId) + "/devices").then(r =>
      r.status === 200 && Array.isArray(r.data?.devices) ? { ...r.data, fetched: Date.now() } as ChatKeys : null,
    ).catch(() => null);
    this.keys.set(chatId, p);
    return p;
  }

  invalidate(chatId?: string) {
    if (chatId) this.keys.delete(chatId); else this.keys.clear();
  }

  /** Who in the chat has no device yet (their messages can't be encrypted to them). */
  missing(k: ChatKeys) {
    return k.members.filter(m => !k.devices.some(d => d.userId === m.userId && !d.revoked));
  }

  /**
   * Encrypts for everyone in the chat, or returns null when the chat should stay
   * plain for now (not yet encrypted and someone has no device).
   */
  /** Whether a message sent now would be encrypted; throws if it must be but can't. */
  async mode(chatId: string, force = false): Promise<"e2ee" | "plain"> {
    const me = await this.me();
    let keys = await this.chatKeys(chatId, force);
    if (keys && me?.deviceId && !keys.devices.some(d => d.id === me.deviceId && !d.revoked)) keys = await this.chatKeys(chatId, true);
    if (!keys) throw new Error("keys unavailable");
    const ready = !!me?.deviceId && keys.devices.some(d => d.id === me.deviceId && !d.revoked);
    if (!ready) {
      if (keys.encrypted) throw new Error("this browser has no encryption keys");
      return "plain";
    }
    return !keys.encrypted && this.missing(keys).length ? "plain" : "e2ee";
  }

  async encrypt(chatId: string, payload: Payload, force = false): Promise<Envelope | null> {
    const me = await this.me();
    let keys = await this.chatKeys(chatId, force);
    if (keys && me?.deviceId && !keys.devices.some(d => d.id === me.deviceId && !d.revoked)) keys = await this.chatKeys(chatId, true);
    if (!keys) throw new Error("keys unavailable");
    const ready = !!me?.deviceId && keys.devices.some(d => d.id === me.deviceId && !d.revoked);
    if (!ready) {
      if (keys.encrypted) throw new Error("this browser has no encryption keys");
      return null;
    }
    if (!keys.encrypted && this.missing(keys).length) return null;
    return encryptPayload(chatId, me!, keys.devices, payload);
  }

  private async open(chatId: string, env: Envelope): Promise<{ ok: boolean; text: string; payload?: Payload }> {
    const cacheKey = chatId + ":" + env.sig;
    const hit = this.plain.get(cacheKey);
    if (hit) return hit;
    const me = await this.me();
    if (!me) return { ok: false, text: REASONS.unavailable };
    let keys = await this.chatKeys(chatId);
    let map = new Map((keys?.devices || []).map(d => [d.id, d]));
    if (!map.has(env.s)) { keys = await this.chatKeys(chatId, true); map = new Map((keys?.devices || []).map(d => [d.id, d])); }
    const out = await decryptEnvelope(chatId, me, env, map);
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
  async decryptMessages<T extends { text: string; e2ee?: unknown; encrypted?: boolean; e2eeError?: boolean; replyTo?: { text: string; e2ee?: unknown }; attachment?: E2EEAttachment }>(chatId: string, list: T[]): Promise<T[]> {
    if (!list.some(m => m.e2ee || m.replyTo?.e2ee)) return list;
    return Promise.all(list.map(async m => {
      let next = m;
      if (m.e2ee) {
        const r = await this.open(chatId, m.e2ee as Envelope);
        next = { ...next, text: r.text, encrypted: true, e2eeError: !r.ok || undefined };
        const f = r.ok ? parseFileInfo(r.payload?.f) : undefined;
        if (m.attachment?.encrypted) {
          next = f ? { ...next, attachment: mergeFileInfo(m.attachment, f) } : { ...next, attachment: undefined, e2eeError: true, text: r.ok ? "🔒 This file couldn't be read." : r.text };
        }
      }
      if (m.replyTo?.e2ee) {
        const r = await this.open(chatId, m.replyTo.e2ee as Envelope);
        const f = r.ok ? parseFileInfo(r.payload?.f) : undefined;
        next = { ...next, replyTo: { ...m.replyTo, text: r.ok ? r.text || (f ? fileLabel(f) : "") : "🔒 Encrypted message" } };
      }
      return next;
    }));
  }

  /** Chat-list previews of encrypted last messages. */
  async decryptPreviews<T extends { id: string; lastMessage: string; lastE2ee?: unknown }>(chats: T[]): Promise<T[]> {
    return Promise.all(chats.map(async c => {
      if (!c.lastE2ee) return c;
      const r = await this.open(c.id, c.lastE2ee as Envelope);
      const f = r.ok ? parseFileInfo(r.payload?.f) : undefined;
      return { ...c, lastMessage: r.ok ? r.text || (f ? fileLabel(f) : "") : "🔒 Encrypted message" };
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
