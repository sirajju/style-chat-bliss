import { useEffect, useRef, useState } from "react";

type Phase = "idle" | "requesting" | "recording" | "stopping" | "ready";
const MAX_BYTES = 25 * 1024 * 1024;
const MAX_SECONDS = 60;
type Capture = {
  stream?: MediaStream;
  recorder?: MediaRecorder;
  chunks: Blob[];
  bytes: number;
  timer?: number;
  interval?: number;
  cancelled: boolean;
  url?: string;
};

function release(c: Capture) {
  window.clearTimeout(c.timer);
  window.clearInterval(c.interval);
  if (c.recorder && c.recorder.state !== "inactive") {
    try { c.recorder.stop(); } catch { /* already stopped */ }
  }
  c.stream?.getTracks().forEach(track => track.stop());
  if (c.url) URL.revokeObjectURL(c.url);
  c.chunks = [];
}

export function useVoiceRecording() {
  const capture = useRef<Capture | null>(null);
  const [phase, setPhase] = useState<Phase>("idle");
  const [seconds, setSeconds] = useState(0);
  const [error, setError] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [url, setUrl] = useState("");

  function cancel() {
    const c = capture.current;
    capture.current = null;
    if (c) { c.cancelled = true; release(c); }
    setPhase("idle"); setFile(null); setUrl(""); setSeconds(0); setError("");
  }
  useEffect(() => () => {
    const c = capture.current;
    capture.current = null;
    if (c) { c.cancelled = true; release(c); }
  }, []);

  function fail(c: Capture, message: string) {
    if (capture.current !== c) return;
    cancel(); setError(message);
  }
  function stop() {
    const c = capture.current;
    if (!c?.recorder || c.recorder.state === "inactive") return;
    window.clearTimeout(c.timer); window.clearInterval(c.interval);
    setPhase("stopping");
    try { c.recorder.stop(); } catch { fail(c, "Could not finish recording."); }
  }
  async function start() {
    if (capture.current) return;
    setError("");
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === "undefined") {
      setError("Voice recording requires a supported browser and HTTPS or localhost."); return;
    }
    const formats = ["audio/webm;codecs=opus", "audio/ogg;codecs=opus", "audio/mp4", "audio/webm"];
    const mimeType = formats.find(type => MediaRecorder.isTypeSupported(type));
    if (!mimeType) { setError("This browser does not support a compatible recording format."); return; }
    const c: Capture = { chunks: [], bytes: 0, cancelled: false };
    capture.current = c; setPhase("requesting"); setSeconds(0);
    try {
      const stream = await navigator.mediaDevices.getUserMedia({audio:true,video:false});
      if (c.cancelled || capture.current !== c) { stream.getTracks().forEach(t => t.stop()); return; }
      c.stream = stream;
      const recorder = new MediaRecorder(stream, {mimeType, audioBitsPerSecond: 48000});
      c.recorder = recorder;
      recorder.ondataavailable = event => {
        if (capture.current !== c || c.cancelled || !event.data.size) return;
        if (c.bytes + event.data.size > MAX_BYTES) { fail(c, "Recording exceeded 25 MiB. Record a shorter message."); return; }
        c.chunks.push(event.data); c.bytes += event.data.size;
        if (c.bytes >= MAX_BYTES * 0.85 && recorder.state !== "inactive") stop();
      };
      recorder.onerror = () => fail(c, "Microphone recording failed.");
      recorder.onstop = () => {
        window.clearTimeout(c.timer); window.clearInterval(c.interval);
        stream.getTracks().forEach(t => t.stop());
        if (capture.current !== c || c.cancelled) return;
        if (!c.bytes) { fail(c, "No audio was recorded."); return; }
        const type = recorder.mimeType || mimeType;
        const ext = type.includes("ogg") ? "ogg" : type.includes("mp4") ? "m4a" : "webm";
        const result = new File(c.chunks, "voice-" + Date.now() + "." + ext, {type});
        c.chunks = [];
        c.url = URL.createObjectURL(result);
        setFile(result); setUrl(c.url); setPhase("ready");
      };
      const started = Date.now();
      recorder.start(250); setPhase("recording");
      c.interval = window.setInterval(() => setSeconds(Math.min(MAX_SECONDS, Math.floor((Date.now() - started) / 1000))), 250);
      c.timer = window.setTimeout(stop, MAX_SECONDS * 1000);
    } catch { fail(c, "Could not access the microphone or start recording."); }
  }
  return {phase, seconds, error, file, url, start, stop, cancel};
}
