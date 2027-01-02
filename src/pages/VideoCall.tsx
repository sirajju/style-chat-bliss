import { useContext, useEffect, useRef, useState } from "react";
import { API_BASE } from "@/lib/api-base";
import { withAccount } from "@/lib/accounts";
import { useNavigate, useSearchParams } from "react-router-dom";
import { Mic, MicOff, Video, VideoOff, Phone, PhoneOff, ArrowLeft } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Avatar, AvatarFallback } from "@/components/ui/avatar";
import { useAxios } from "@/hooks/use-axios";
import { AccountIdContext } from "@/auth/Protected";
import { createCallSession, initialCallView } from "@/lib/call-session";
import { useAndroidBack } from "@/hooks/use-android-back";
import { useToast } from "@/hooks/use-toast";
import { withPermissionHint } from "@/lib/permission-hint";

export default function VideoCall() {
  const [params] = useSearchParams();
  const id = params.get("id") || "";
  // Query-only navigation must dispose the old call, not reuse its peer or timers.
  return <CallScreen key={id} id={id} fallbackName={params.get("contact") || "Contact"} />;
}

function CallScreen({ id, fallbackName }: { id: string; fallbackName: string }) {
  const navigate = useNavigate(), { fetch } = useAxios();
  const uid = useContext(AccountIdContext) || "";
  const [view, setView] = useState(initialCallView);
  const [muted, setMuted] = useState(false), [camera, setCamera] = useState(true), [seconds, setSeconds] = useState(0);
  const local = useRef<HTMLVideoElement>(null), remote = useRef<HTMLVideoElement>(null);
  const session = useRef<ReturnType<typeof createCallSession> | null>(null);
  const deferredAbandon = useRef<number>();
  const returnButton = useRef<HTMLButtonElement>(null);
  const { call, phase, pending, status, error, connected } = view;
  const name = call && uid ? (call.caller === uid ? call.calleeName : call.callerName) || fallbackName : fallbackName;

  useEffect(() => {
    // StrictMode effect replay shouldn't hang up a newly restarted same-ID screen.
    // A different ID unmounts this keyed screen and owns an independent timer.
    window.clearTimeout(deferredAbandon.current);
    setView(initialCallView);
    const base = API_BASE;
    const controller = createCallSession({
      id, uid, request: fetch,
      events: () => new EventSource(withAccount(base + "/events"), { withCredentials: true }),
      getMedia: constraints => {
        if (!navigator.mediaDevices?.getUserMedia) return Promise.reject(Error("Camera and microphone require HTTPS or localhost."));
        const kind = constraints.video ? (constraints.audio ? "media" : "camera") : "microphone";
        return withPermissionHint(kind, () => navigator.mediaDevices.getUserMedia(constraints));
      },
      createPeer: iceServers => new RTCPeerConnection({ iceServers }),
      stun: import.meta.env.VITE_STUN_URL,
      local: stream => { if (local.current) local.current.srcObject = stream; },
      remote: stream => { if (remote.current) remote.current.srcObject = stream; },
      keepaliveEnd: () => { void window.fetch(base + "/calls/" + encodeURIComponent(id) + "/signals", {
        method: "POST", credentials: "include", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ kind: "end" }), keepalive: true,
      }).catch(() => {}); },
      onView: setView,
      onReturn: chatId => navigate("/chat", { replace: true, state: chatId ? { callReturnChatId: chatId, callReturnAccountId: uid } : null }),
      clock: { now: Date.now, timeout: (fn, ms) => window.setTimeout(fn, ms), clearTimeout: id => window.clearTimeout(id),
        interval: (fn, ms) => window.setInterval(fn, ms), clearInterval: id => window.clearInterval(id) },
    });
    session.current = controller;
    const onPageHide = (event: PageTransitionEvent) => { if (!event.persisted) { controller.abandon(); controller.dispose(); } };
    window.addEventListener("pagehide", onPageHide);
    controller.start();
    return () => {
      window.removeEventListener("pagehide", onPageHide);
      controller.dispose();
      deferredAbandon.current = window.setTimeout(controller.abandon, 0);
      session.current = null;
    };
  }, [id, uid, fetch, navigate]);

  useEffect(() => {
    if (!connected) return;
    const timer = window.setInterval(() => setSeconds(s => s + 1), 1000);
    return () => window.clearInterval(timer);
  }, [connected]);
  useEffect(() => { if (phase === "terminal") returnButton.current?.focus({ preventScroll: true }); }, [phase]);

  const incoming = phase === "running" && call?.status === "ringing" && call.callee === uid;
  const terminal = phase === "terminal";
  const liveVideo = connected && call?.mode === "video" && !terminal;
  const ending = phase === "ending";
  const { toast } = useToast();
  useAndroidBack(80, () => {
    if (terminal) session.current?.leave();
    else if (!pending) toast({ title: "Call in progress", description: "Use the call controls to decline, end or return to the chat." });
    return true;
  });
  const duration = Math.floor(seconds / 60) + ":" + String(seconds % 60).padStart(2, "0");
  return <div data-call-phase={phase} className={"relative flex h-[100dvh] flex-col items-center justify-between overflow-hidden p-4 sm:p-8 " + (liveVideo ? "bg-black text-white" : "bg-background text-foreground")}>
    <video ref={remote} autoPlay playsInline className={"absolute inset-0 h-full w-full object-contain " + (liveVideo ? "bg-black" : "opacity-0")}/>
    {/* Like WhatsApp: once video is live the other person fills the screen; name and timer sit small on top. */}
    {liveVideo && <div aria-hidden="true" className="pointer-events-none absolute inset-x-0 top-0 h-40 bg-gradient-to-b from-black/70 to-transparent"/>}
    {liveVideo && <div aria-hidden="true" className="pointer-events-none absolute inset-x-0 bottom-0 h-40 bg-gradient-to-t from-black/70 to-transparent"/>}
    <div className={"relative z-10 max-w-full " + (liveVideo ? "mt-2 self-start px-2 text-left" : "mt-[12vh] p-4 text-center")}>
      <Avatar className={"mx-auto h-36 w-36 text-4xl" + (liveVideo ? " hidden" : "")}><AvatarFallback name={name}>{name.slice(0, 2).toUpperCase()}</AvatarFallback></Avatar>
      <h1 className={"break-words font-semibold " + (liveVideo ? "text-lg" : "mt-6 text-3xl tracking-tight")}>{name}</h1>
      <div className={"mt-1 flex flex-wrap items-baseline gap-2 font-medium " + (liveVideo ? "justify-start text-sm" : "justify-center text-base text-muted-foreground")}><span role="status" aria-live="polite">{status}</span>{(connected || terminal && seconds > 0) && <span role="timer" aria-live="off" aria-label="Connected duration">{duration}</span>}</div>
      {error && <p role="alert" className={"mx-auto mt-2 max-w-sm text-sm " + (liveVideo ? "text-red-200" : "text-red-700 dark:text-red-300")}>{error}</p>}
    </div>
    <video ref={local} muted autoPlay playsInline className={"absolute right-4 top-4 h-auto max-h-[30vh] w-28 rounded-2xl border-2 border-white/20 bg-black object-contain sm:w-48 " + (phase === "running" && call?.mode === "video" && camera && !incoming ? "" : "hidden")}/>
    <div className={"relative z-20 mb-[env(safe-area-inset-bottom)] flex max-w-full flex-wrap items-center justify-center gap-3 text-foreground " + (terminal || ending ? "" : "bliss-island rounded-[32px] p-2.5")}>
      {terminal ? <div className="flex flex-col items-center gap-2 text-center">
        <Button ref={returnButton} onClick={() => session.current?.leave()} className="min-h-12 gap-2"><ArrowLeft aria-hidden="true" className="h-5 w-5"/>Return to chat</Button>
        <p className="text-xs opacity-75">Returning automatically…</p>
      </div> : ending ? <>
        {pending ? <Button disabled className="min-h-12 rounded-full bg-red-700 px-5 text-white"><PhoneOff aria-hidden="true" className="mr-2 h-5 w-5"/>{pending === "decline" ? "Declining…" : "Ending…"}</Button> : <>
          <Button onClick={() => void session.current?.retry()} className="min-h-12 rounded-full bg-red-700 px-5 text-white hover:bg-red-800">Retry</Button>
          <Button onClick={() => session.current?.leave()} variant="secondary" className="min-h-12 rounded-full">Return to chat</Button>
        </>}
      </> : incoming ? <>
        <Button aria-label="Decline call" disabled={!!pending} onClick={() => void session.current?.act("decline")} className="h-14 w-14 rounded-full bg-red-700 text-white hover:bg-red-800"><PhoneOff aria-hidden="true"/></Button>
        <Button aria-label="Accept call" disabled={!!pending} onClick={() => void session.current?.act("accept")} className="h-14 w-14 rounded-full bg-teal-600 text-white hover:bg-teal-700"><Phone aria-hidden="true"/></Button>
      </> : <>
        <Button aria-label={muted ? "Unmute microphone" : "Mute microphone"} aria-pressed={muted} disabled={!connected} onClick={() => { session.current?.mute(!muted); setMuted(!muted); }} variant="secondary" className="h-14 w-14 rounded-full aria-pressed:bg-primary aria-pressed:text-primary-foreground">{muted ? <MicOff aria-hidden="true"/> : <Mic aria-hidden="true"/>}</Button>
        {call?.mode === "video" && <Button aria-label={camera ? "Turn camera off" : "Turn camera on"} aria-pressed={!camera} disabled={!connected} onClick={() => { session.current?.camera(!camera); setCamera(!camera); }} variant="secondary" className="h-14 w-14 rounded-full aria-pressed:bg-primary aria-pressed:text-primary-foreground">{camera ? <Video aria-hidden="true"/> : <VideoOff aria-hidden="true"/>}</Button>}
        <Button aria-label="End call" disabled={!!pending} onClick={() => void session.current?.act("end")} className="h-14 w-14 rounded-full bg-red-700 text-white hover:bg-red-800"><PhoneOff aria-hidden="true"/></Button>
      </>}
      {!terminal && !ending && error && <Button variant="secondary" onClick={() => session.current?.leave()} className="min-h-12 rounded-full">Return to chat</Button>}
    </div>
  </div>;
}
