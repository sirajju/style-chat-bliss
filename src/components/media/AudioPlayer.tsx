import { useEffect, useMemo, useRef, useState } from "react";
import { Captions, Copy, Mic, Pause, Play, Music, Trash2 } from "lucide-react";
import { Attachment, decodeWaveform, formatDuration, markPlayed, wasPlayed } from "@/lib/media";
import { useMediaSrc } from "@/lib/e2ee-files";
import type { Message } from "@/pages/Index";
import { MessageMetadata } from "../MessageMetadata";
import { getLocalSpeechSupport, getSavedTranscript, removeTranscript, saveTranscript } from "@/lib/voice-transcript";

const SPEEDS = [1, 1.5, 2];
const PLAY_EVENT = "bliss:audio-play";

interface Props {
  chatId: string;
  messageId: string;
  attachment: Attachment;
  isOwn: boolean;
  message: Message;
}

/** Voice note or audio file: play/pause, waveform or bar seek, speed, played state. */
export function AudioPlayer({ chatId, messageId, attachment, isOwn, message }: Props) {
  const audio = useRef<HTMLAudioElement>(null);
  const src = useMediaSrc(chatId, messageId, attachment);
  const [playing, setPlaying] = useState(false);
  const [position, setPosition] = useState(0);
  const [length, setLength] = useState((attachment.duration || 0) / 1000);
  const [speed, setSpeed] = useState(1);
  const [played, setPlayed] = useState(() => wasPlayed(messageId));
  const [error, setError] = useState(false);
  const [showTranscript, setShowTranscript] = useState(false);
  const [transcript, setTranscript] = useState<string>(() => getSavedTranscript(messageId)?.text || "");
  const [listening, setListening] = useState(false);
  const [transcriptNotice, setTranscriptNotice] = useState("");
  const voice = /^voice-/.test(attachment.name) || !!attachment.waveform;

  const startLocalTranscript = () => {
    setShowTranscript(true);
    const support = getLocalSpeechSupport();
    if (!support.available) {
      setTranscriptNotice(support.reason);
      return;
    }
    const w = window as unknown as {
      SpeechRecognition?: new () => {
        lang: string;
        interimResults: boolean;
        continuous: boolean;
        onresult: ((e: { results: ArrayLike<{ 0?: { transcript?: string } }> }) => void) | null;
        onerror: (() => void) | null;
        onend: (() => void) | null;
        start: () => void;
        stop: () => void;
      };
      webkitSpeechRecognition?: new () => {
        lang: string;
        interimResults: boolean;
        continuous: boolean;
        onresult: ((e: { results: ArrayLike<{ 0?: { transcript?: string } }> }) => void) | null;
        onerror: (() => void) | null;
        onend: (() => void) | null;
        start: () => void;
        stop: () => void;
      };
    };
    const Ctor = w.SpeechRecognition || w.webkitSpeechRecognition;
    if (!Ctor) {
      setTranscriptNotice(support.reason);
      return;
    }
    try {
      const rec = new Ctor();
      rec.lang = navigator.language || "en-US";
      rec.interimResults = false;
      rec.continuous = false;
      setListening(true);
      setTranscriptNotice("Listening via browser speech engine… play the voice note or speak clearly.");
      rec.onresult = e => {
        const parts: string[] = [];
        for (let i = 0; i < e.results.length; i++) {
          const t = e.results[i]?.[0]?.transcript;
          if (t) parts.push(t);
        }
        const saved = saveTranscript(messageId, parts.join(" "), rec.lang);
        if (saved) setTranscript(saved.text);
        setTranscriptNotice("Saved on this device only.");
      };
      rec.onerror = () => {
        setListening(false);
        setTranscriptNotice("Couldn't transcribe right now. Check microphone permission or browser support.");
      };
      rec.onend = () => setListening(false);
      rec.start();
    } catch {
      setListening(false);
      setTranscriptNotice("Couldn't start browser speech recognition.");
    }
  };
  const bars = useMemo(() => {
    const w = decodeWaveform(attachment.waveform);
    return w.length ? w : Array.from({ length: 40 }, (_, i) => 0.25 + 0.2 * Math.abs(Math.sin(i * 1.7)));
  }, [attachment.waveform]);

  // Only one audio message plays at a time.
  useEffect(() => {
    const stop = (e: Event) => { if ((e as CustomEvent).detail !== messageId) audio.current?.pause(); };
    window.addEventListener(PLAY_EVENT, stop);
    return () => window.removeEventListener(PLAY_EVENT, stop);
  }, [messageId]);

  const toggle = async () => {
    const a = audio.current;
    if (!a) return;
    if (!a.paused) { a.pause(); return; }
    window.dispatchEvent(new CustomEvent(PLAY_EVENT, { detail: messageId }));
    a.playbackRate = speed;
    try { await a.play(); setError(false); } catch { setError(true); }
  };
  const seek = (fraction: number) => {
    const a = audio.current;
    if (!a || !length) return;
    a.currentTime = Math.max(0, Math.min(length, fraction * length));
    setPosition(a.currentTime);
  };
  const cycleSpeed = () => {
    const next = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.length];
    setSpeed(next);
    if (audio.current) audio.current.playbackRate = next;
  };
  const progress = length ? position / length : 0;
  const accent = isOwn ? "bg-[var(--bliss-own-wave)]" : "bg-emerald-600 dark:bg-emerald-400";
  const muted = isOwn ? "bg-[var(--bliss-own-wave-muted)]" : "bg-foreground/25";

  return (
    <div data-message-body className="grid w-72 max-w-full min-w-0 grid-cols-[auto_minmax(0,1fr)_auto] items-center gap-x-2 py-1">
      <audio ref={audio} src={src || undefined} preload="none"
        onPlay={() => { setPlaying(true); if (!played && !isOwn) { markPlayed(messageId); setPlayed(true); } }}
        onPause={() => setPlaying(false)}
        onEnded={() => { setPlaying(false); setPosition(0); }}
        onTimeUpdate={e => setPosition(e.currentTarget.currentTime)}
        onLoadedMetadata={e => { if (Number.isFinite(e.currentTarget.duration)) setLength(e.currentTarget.duration); }}
        onError={() => setError(true)} />
      <button type="button" onClick={() => void toggle()} aria-label={playing ? "Pause" : "Play"}
        className={`row-span-2 grid h-10 w-10 shrink-0 place-items-center rounded-full ${isOwn ? "bliss-own-control" : "bg-emerald-600 text-white hover:bg-emerald-700"} focus-visible:outline focus-visible:outline-2`}>
        {playing ? <Pause className="h-5 w-5 fill-current" /> : <Play className="ml-0.5 h-5 w-5 fill-current" />}
      </button>
      <div role="slider" tabIndex={0} aria-label="Seek" aria-valuemin={0} aria-valuemax={Math.round(length)} aria-valuenow={Math.round(position)}
          onClick={e => { const r = e.currentTarget.getBoundingClientRect(); seek((e.clientX - r.left) / r.width); }}
          onKeyDown={e => { if (e.key === "ArrowRight") seek(progress + 0.05); if (e.key === "ArrowLeft") seek(progress - 0.05); }}
          className="flex h-8 min-w-0 cursor-pointer items-center gap-px overflow-hidden sm:gap-[2px] focus-visible:outline focus-visible:outline-2">
          {bars.map((h, i) => (
            <span key={i} className={`min-w-0 flex-1 rounded-full ${i / bars.length < progress ? accent : muted}`} style={{ height: `${Math.max(12, h * 100)}%` }} />
          ))}
        </div>
      <button type="button" onClick={cycleSpeed} aria-label={`Playback speed ${speed}×`}
        className={`shrink-0 rounded-full px-2 py-0.5 text-xs font-semibold ${isOwn ? "bliss-own-control" : "bg-muted"} focus-visible:outline focus-visible:outline-2`}>
        {speed}×
      </button>
      <div data-reply-swipe-area className={`col-span-2 flex min-w-0 flex-wrap items-center justify-between gap-x-2 text-xs ${isOwn ? "bliss-own-muted" : "text-muted-foreground"}`}>
        <span data-message-content className="flex items-center gap-1">
          {error ? "Can’t play this file" : formatDuration((playing || position ? position : length) * 1000)}
          {voice ? <Mic className={`h-3 w-3 ${played || isOwn ? (isOwn ? "text-[var(--bliss-own-read)]" : "text-sky-500") : ""}`} aria-label={played ? "Played" : "Not played"} /> : <Music className="h-3 w-3" aria-hidden="true" />}
        </span>
        <MessageMetadata message={message} className="ml-auto" />
      </div>
      {voice && (
        <div className="col-span-3 mt-1 border-t border-current/10 pt-1">
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => (showTranscript ? setShowTranscript(false) : startLocalTranscript())}
              className="inline-flex items-center gap-1 text-[11px] font-medium opacity-80 hover:opacity-100 focus-visible:outline focus-visible:outline-2"
            >
              <Captions className="h-3 w-3" />
              {listening ? "Listening…" : showTranscript ? "Hide transcript" : transcript ? "Show transcript" : "Transcribe"}
            </button>
            {showTranscript && transcript && (
              <>
                <button
                  type="button"
                  aria-label="Copy transcript"
                  onClick={() => { void navigator.clipboard?.writeText(transcript).catch(() => {}); }}
                  className="inline-flex items-center text-[11px] opacity-75 hover:opacity-100"
                >
                  <Copy className="h-3 w-3" />
                </button>
                <button
                  type="button"
                  aria-label="Delete transcript"
                  onClick={() => { removeTranscript(messageId); setTranscript(""); setTranscriptNotice(""); }}
                  className="inline-flex items-center text-[11px] opacity-75 hover:opacity-100"
                >
                  <Trash2 className="h-3 w-3" />
                </button>
              </>
            )}
          </div>
          {showTranscript && (
            <div className="mt-1 space-y-0.5 text-xs">
              {transcript && <p className="whitespace-pre-wrap break-words opacity-95">{transcript}</p>}
              {transcriptNotice && <p className="text-[11px] opacity-70">{transcriptNotice}</p>}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
