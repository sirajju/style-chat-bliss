// A single call screen owns its media, transport, timers and terminal state.
// Polling never waits for getUserMedia or SDP; a remote end can interrupt them.
import type { AxiosRequestConfig } from "axios";

export type Call = { id: string; chatId?: string; caller: string; callee: string; callerName: string; calleeName: string; mode: "audio" | "video"; status: "ringing" | "accepted" | "ended"; rang?: boolean };
type Signal = { seq: number; kind: string; data: RTCSessionDescriptionInit | RTCIceCandidateInit };
type Snapshot = { call: Call; signals: Signal[] };
type Action = "accept" | "decline" | "end";
type Phase = "running" | "ending" | "terminal";
export type CallView = { call: Call | null; phase: Phase; pending: Action | null; status: string; error: string; connected: boolean };
export const initialCallView: CallView = { call: null, phase: "running", pending: null, status: "Connecting to signaling…", error: "", connected: false };
export const CALL_RETURN_DELAY = 2200;
export const CALL_FAILURE_RETURN_DELAY = 5000;
const RECOVERY_LIMIT = 30_000;
const CONNECT_LIMIT = 45_000;

type Clock = {
  now: () => number;
  timeout: (fn: () => void, ms: number) => number;
  clearTimeout: (id: number) => void;
  interval: (fn: () => void, ms: number) => number;
  clearInterval: (id: number) => void;
};
type Events = Pick<EventSource, "readyState" | "addEventListener" | "close">;
type Dependencies = {
  id: string; uid: string;
  request: (path: string, config?: AxiosRequestConfig) => Promise<{status: number; data: unknown}>;
  events: () => Events;
  getMedia: (constraints: MediaStreamConstraints) => Promise<MediaStream>;
  createPeer: (iceServers: RTCIceServer[]) => RTCPeerConnection;
  stun?: string;
  local: (stream: MediaStream | null) => void;
  remote: (stream: MediaStream | null) => void;
  keepaliveEnd: () => void;
  onView: (view: CallView) => void;
  onReturn: (chatId?: string) => void;
  clock: Clock;
};

type CloseIntent = { kind: "end" | "decline"; label: string; detail: string };

export function createCallSession(d: Dependencies) {
  const endpoint = "/calls/" + encodeURIComponent(d.id);
  let view = { ...initialCallView };
  let disposed = false, returned = false, knownActive = false, abandoned = false;
  let stream: Events | undefined;
  let pollTimer: number | undefined, reconcile: number | undefined, returnTimer: number | undefined;
  let restartTimer: number | undefined, connectionTimer: number | undefined;
  let peer: RTCPeerConnection | null = null, media: MediaStream | null = null;
  const remoteTracks = new Set<MediaStreamTrack>();
  let pollRunning = false, pollQueued = false, processing = false;
  let latest: Snapshot | null = null;
  let offered = false, awaitingAnswer = false, restartCount = 0, disconnectedAt: number | null = null, last = 0;
  const candidates: RTCIceCandidateInit[] = [];
  const pollAbort = new AbortController(), mediaAbort = new AbortController();
  let signals = Promise.resolve();
  let intent: CloseIntent | null = null;

  const publish = (patch: Partial<CallView>) => {
    if (!disposed) { view = { ...view, ...patch }; d.onView(view); }
  };
  const alive = () => !disposed && view.phase !== "terminal";
  const working = () => alive() && view.phase === "running";
  const assertWorking = () => { if (!working()) throw Error("Call closed"); };
  const stopTracks = (s: MediaStream | null) => s?.getTracks().forEach(t => t.stop());
  const clearRestart = () => { if (restartTimer !== undefined) d.clock.clearTimeout(restartTimer); restartTimer = undefined; };
  const clearConnectionTimer = () => { if (connectionTimer !== undefined) d.clock.clearTimeout(connectionTimer); connectionTimer = undefined; };
  const stopMedia = () => {
    mediaAbort.abort(); clearRestart(); clearConnectionTimer(); latest = null; candidates.length = 0;
    if (peer) {
      peer.ontrack = null; peer.onicecandidate = null; peer.onconnectionstatechange = null; peer.onicegatheringstatechange = null;
      peer.close(); peer = null;
    }
    stopTracks(media); media = null; remoteTracks.forEach(t => t.stop()); remoteTracks.clear();
    d.local(null); d.remote(null);
  };
  const stopPolling = () => {
    pollAbort.abort();
    stream?.close(); stream = undefined;
    if (pollTimer !== undefined) d.clock.clearInterval(pollTimer);
    if (reconcile !== undefined) d.clock.clearInterval(reconcile);
    pollTimer = reconcile = undefined;
  };
  const goBack = () => {
    if (disposed || returned) return;
    returned = true;
    const chatId = view.call?.chatId;
    dispose();
    d.onReturn(chatId);
  };
  const finish = (label: string, detail = "") => {
    if (!alive()) return;
    knownActive = false;
    // Mark terminal before closing: close() may synchronously emit callbacks.
    publish({ phase: "terminal", status: label, error: detail, connected: false, pending: null });
    stopPolling(); stopMedia();
    returnTimer = d.clock.timeout(goBack, detail ? CALL_FAILURE_RETURN_DELAY : CALL_RETURN_DELAY);
  };
  const abandon = () => {
    // An acknowledged terminal state never sends another signal. An in-flight
    // explicit close owns its request; don't send a second one on unmount.
    if (abandoned || !knownActive || view.phase === "terminal" || view.pending === "end" || view.pending === "decline") return;
    abandoned = true; knownActive = false; d.keepaliveEnd();
  };
  const leave = () => { if (disposed || returned) return; abandon(); goBack(); };
  const dispose = () => {
    if (disposed) return;
    disposed = true;
    if (returnTimer !== undefined) d.clock.clearTimeout(returnTimer);
    stopPolling(); stopMedia();
  };

  async function act(kind: Action) {
    if (!alive() || view.pending || (kind === "accept" && !working())) return;
    if (kind !== "accept") {
      intent ??= { kind, label: kind === "decline" ? "Call declined" : "Call ended", detail: "" };
      kind = intent.kind;
      publish({ phase: "ending", pending: kind, connected: false, status: kind === "decline" ? "Declining call…" : "Ending call…", error: intent.detail });
      stopMedia();
    } else publish({ pending: kind, status: "Accepting call…", error: "" });
    let result: {status: number; data: unknown};
    try { result = await d.request(endpoint + "/signals", { method: "POST", data: {kind}, timeout: 8000 }); }
    catch { result = {status: 0, data: null}; }
    if (disposed) {
      // If a close was still in flight on navigation, only attempt the
      // existing idempotent end fallback after its acknowledgement failed.
      // An acknowledged end or a remote terminal observation needs no retry.
      if (kind !== "accept") {
        const acknowledged = result.status === 404 || result.status === 200 && (result.data as Call | null)?.status === "ended";
        if (acknowledged) knownActive = false;
        else if (knownActive && !abandoned) { abandoned = true; knownActive = false; d.keepaliveEnd(); }
      }
      return;
    }
    if (!alive()) return; // Remote end already won; never overwrite it.
    if (result.status === 404) { finish("Call ended or expired"); return; }
    const call = result.data as Call | null;
    if (result.status === 200 && call?.status === "ended") {
      publish({ call }); finish(intent?.label ?? "Call ended", intent?.detail); return;
    }
    if (kind === "accept") {
      if (result.status === 200 && call?.status === "accepted") {
        knownActive = true; publish({ call, pending: null, status: "Connecting media…", error: "" }); void poll();
      } else {
        publish({ pending: null, status: "Could not accept call", error: "Try again or return to chat." }); void poll();
      }
    } else {
      // A lost acknowledgement is not proof of termination. Media remains off;
      // the existing endpoint is safe to retry and polling can confirm remote end.
      publish({ pending: null, status: "Could not confirm the call ended", error: "Your microphone and camera are off. Retry or return to chat." });
      void poll();
    }
  }
  const fail = (detail: string) => {
    if (!working()) return;
    intent = { kind: "end", label: "Call could not connect", detail };
    // The accepted call must be released even when permission/ICE/signaling fails.
    void act("end");
  };

  const wait = (ms: number) => new Promise<void>(resolve => {
    if (mediaAbort.signal.aborted) { resolve(); return; }
    const done = () => { d.clock.clearTimeout(timer); mediaAbort.signal.removeEventListener("abort", done); resolve(); };
    const timer = d.clock.timeout(done, ms);
    mediaAbort.signal.addEventListener("abort", done, { once: true });
  });
  const send = (kind: string, data: unknown) => {
    const job = signals.then(async () => {
      assertWorking();
      for (let attempt = 0; attempt < 3; attempt++) {
        assertWorking();
        const r = await d.request(endpoint + "/signals", { method: "POST", data: {kind,data}, timeout: 5000, signal: mediaAbort.signal });
        assertWorking();
        if (r.status === 200) return;
        if (r.status === 404) { finish("Call ended or expired"); throw Error("Call closed"); }
        if (r.status === 409) {
          // A remote end can race an SDP/ICE POST. Confirm its authoritative
          // state before treating the rejected signal as a connection failure.
          const check = await d.request(endpoint, { signal: pollAbort.signal, timeout: 5000 });
          assertWorking();
          const snapshot = check.data as Snapshot | null;
          if (check.status === 404) finish("Call ended or expired");
          else if (check.status === 200 && snapshot?.call?.status === "ended") { publish({ call: snapshot.call }); finish("Call ended"); }
          assertWorking();
        }
        if (r.status !== 0 && r.status < 500) throw Error("Signaling rejected");
        if (attempt < 2) await wait(500 * (attempt + 1));
      }
      throw Error("Signaling unavailable");
    });
    signals = job.catch(() => {});
    return job;
  };
  const signalFailure = () => { if (working()) fail("Signaling failed. Check your connection and try again."); };
  const attemptRecovery = () => { restartTimer = undefined; void poll(); };
  const setConnectionDeadline = (ms: number) => {
    clearConnectionTimer();
    connectionTimer = d.clock.timeout(() => { if (working() && peer?.connectionState !== "connected") fail("No stable media connection. Check your network and TURN relay, then retry."); }, ms);
  };
  const setup = async (c: Call) => {
    if (peer) return peer;
    publish({ status: "Waiting for microphone" + (c.mode === "video" ? " and camera…" : "…") });
    let localStream: MediaStream;
    try { localStream = await d.getMedia({ audio: true, video: c.mode === "video" }); }
    catch { throw Error("Microphone or camera unavailable. Check access and try again."); }
    if (!working()) { stopTracks(localStream); throw Error("Call closed"); }
    media = localStream; d.local(media);
    const iceServers: RTCIceServer[] = d.stun ? [{urls: d.stun}] : [];
    const relay = await d.request("/ice-servers", { timeout: 5000, signal: mediaAbort.signal });
    assertWorking();
    if (relay.status === 200 && Array.isArray(relay.data)) iceServers.push(...relay.data);
    // Always some STUN: without it a call only connects when both people share a network.
    const hasStun = iceServers.some(server => [server.urls].flat().some(url => String(url).startsWith("stun:")));
    if (!hasStun) iceServers.push({ urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] });
    const p = d.createPeer(iceServers); peer = p;
    localStream.getTracks().forEach(t => p.addTrack(t, localStream));
    p.ontrack = e => {
      if (!working()) { e.track.stop(); return; }
      const remoteStream = e.streams[0] || new MediaStream([e.track]);
      remoteStream.getTracks().forEach(t => remoteTracks.add(t)); d.remote(remoteStream);
    };
    let foundCandidate = false;
    p.onicegatheringstatechange = () => {
      if (working() && !foundCandidate && p.iceGatheringState === "complete") publish({ status: "Checking media connection…", error: "No media route yet. Checking your network and TURN relay." });
    };
    p.onicecandidate = e => {
      if (working() && e.candidate) { foundCandidate = true; void send("ice", e.candidate.toJSON()).catch(signalFailure); }
    };
    p.onconnectionstatechange = () => {
      if (!working()) return;
      const state = p.connectionState;
      if (state === "connected") {
        disconnectedAt = null; clearRestart(); clearConnectionTimer(); publish({ connected: true, status: "Connected", error: "" }); return;
      }
      if (state === "disconnected" || state === "failed") {
        if (disconnectedAt === null) { disconnectedAt = d.clock.now(); setConnectionDeadline(RECOVERY_LIMIT); }
        publish({ connected: false, status: "Reconnecting…" });
        if (c.caller === d.uid && restartTimer === undefined) restartTimer = d.clock.timeout(attemptRecovery, state === "failed" ? 0 : 5000);
      } else publish({ connected: false, status: "Connecting media…" });
    };
    publish({ status: "Connecting media…", error: "" });
    setConnectionDeadline(CONNECT_LIMIT);
    return p;
  };
  async function process() {
    if (!working() || processing) return;
    processing = true;
    try {
      while (latest && working()) {
        const {call: c, signals: incoming} = latest; latest = null;
        const p = await setup(c); assertWorking();
        if (c.caller === d.uid && !offered) {
          const offer = await p.createOffer(); assertWorking();
          await p.setLocalDescription(offer); assertWorking();
          await send("offer", offer);
          offered = true; awaitingAnswer = true;
        }
        for (const s of incoming) {
          assertWorking(); if (s.seq <= last) continue;
          if (s.kind === "offer" || s.kind === "answer") {
            await p.setRemoteDescription(s.data as RTCSessionDescriptionInit); assertWorking();
            for (const ice of candidates.splice(0)) { await p.addIceCandidate(ice); assertWorking(); }
            if (s.kind === "offer") {
              const answer = await p.createAnswer(); assertWorking();
              await p.setLocalDescription(answer); assertWorking(); await send("answer", answer);
            }
          } else if (s.kind === "ice") {
            if (p.remoteDescription) { await p.addIceCandidate(s.data as RTCIceCandidateInit); assertWorking(); }
            else candidates.push(s.data as RTCIceCandidateInit);
          }
          last = s.seq;
          if (s.kind === "answer") awaitingAnswer = false;
        }
        if (c.caller === d.uid && offered && !awaitingAnswer && p.signalingState === "stable" && disconnectedAt !== null &&
          (p.connectionState === "failed" || d.clock.now() - disconnectedAt >= 5000)) {
          if (restartCount >= 2) { fail("Media reconnection failed. Please try again."); return; }
          restartCount++; disconnectedAt = d.clock.now();
          const offer = await p.createOffer({iceRestart: true}); assertWorking();
          await p.setLocalDescription(offer); assertWorking(); await send("offer", offer); awaitingAnswer = true;
        }
      }
    } catch (e) { if (working()) fail(e instanceof Error ? e.message : "Unable to connect media."); }
    finally { processing = false; if (latest && working()) void process(); }
  }
  async function poll() {
    if (!alive()) return;
    if (pollRunning) { pollQueued = true; return; }
    pollRunning = true;
    try {
      do {
        pollQueued = false;
        const result = await d.request(endpoint, { signal: pollAbort.signal, timeout: 5000 });
        if (!alive()) return;
        if (result.status === 404) { finish("Call ended or expired"); return; }
        if (result.status !== 200) {
          if (working() && !view.pending) publish({ error: "Call service unavailable. Reconnecting…" });
          continue;
        }
        const snapshot = result.data as Snapshot;
        const c = snapshot?.call;
        if (!c || !Array.isArray(snapshot.signals) || !["ringing", "accepted", "ended"].includes(c.status)) {
          if (working()) publish({ error: "Call service returned an invalid response." });
          continue;
        }
        // Don't regress to ringing from a GET that overlapped an accepted POST.
        if (view.call?.status === "accepted" && c.status === "ringing") continue;
        publish({ call: c, ...(view.error === "Call service unavailable. Reconnecting…" ? { error: "" } : {}) });
        if (c.status === "ended") { finish("Call ended", intent?.detail); return; }
        knownActive = true;
        if (!working() || view.pending === "accept") continue; // Wait for the accept acknowledgement; do not restart closed media.
        if (c.status === "ringing") {
          if (!view.pending && view.status !== "Could not accept call") publish({ status: c.callee === d.uid ? "Incoming call…" : c.rang ? "Ringing…" : "Calling…", error: "" });
          continue;
        }
        latest = snapshot; void process();
      } while (pollQueued && alive());
    } catch { if (working()) publish({ error: "Call service unavailable. Reconnecting…" }); }
    finally { pollRunning = false; if (pollQueued && alive()) { pollQueued = false; void poll(); } }
  }
  const start = () => {
    if (!d.id) { finish("No call selected"); return; }
    try { stream = d.events(); stream.addEventListener("change", poll); stream.addEventListener("open", poll); } catch { /* polling fallback */ }
    pollTimer = d.clock.interval(() => { if (stream?.readyState !== 1) void poll(); }, 1000);
    // Expiry may not emit an event: reconcile even when SSE is open.
    reconcile = d.clock.interval(() => void poll(), 15000);
    void poll();
  };
  return { start, act, retry: () => intent ? act(intent.kind) : Promise.resolve(), leave, abandon, dispose,
    mute: (muted: boolean) => media?.getAudioTracks().forEach(t => t.enabled = !muted),
    camera: (enabled: boolean) => media?.getVideoTracks().forEach(t => t.enabled = enabled) };
}
