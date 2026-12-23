/**
 * P2.4 — Voice message transcription (local-only, zero external transmission).
 *
 * Uses the browser's built-in speech capability only when explicitly requested
 * by the user. Never uploads voice audio or transcripts to Bliss or third-party
 * APIs. Users can also inspect, copy, or remove saved device-local transcripts.
 */

const TRANSCRIPTS_KEY = "bliss.voice-transcripts";
const MAX_STORED_TRANSCRIPTS = 200;
const MAX_TRANSCRIPT_CHARS = 4000;

export type TranscriptEntry = {
  text: string;
  lang: string;
  updatedAt: number;
};

export type LocalSpeechSupport = {
  available: boolean;
  reason: string;
};

/** Cleans transcript text, preserving spaces between lines and capping length. */
export function sanitizeTranscript(input: string): string {
  let out = "";
  for (const ch of input) {
    const code = ch.codePointAt(0) ?? 0;
    if (code >= 0x20 && code !== 0x7f) out += ch;
    else if (ch === "\n" || ch === "\r" || ch === "\t") out += " ";
  }
  return out.replace(/\s+/g, " ").trim().slice(0, MAX_TRANSCRIPT_CHARS);
}

/** Checks whether the current browser exposes a SpeechRecognition constructor. */
export function getLocalSpeechSupport(): LocalSpeechSupport {
  if (typeof window === "undefined") {
    return { available: false, reason: "Speech recognition is only available in a browser." };
  }
  const w = window as unknown as {
    SpeechRecognition?: unknown;
    webkitSpeechRecognition?: unknown;
  };
  if (typeof w.SpeechRecognition === "function" || typeof w.webkitSpeechRecognition === "function") {
    return {
      available: true,
      reason: "Uses this browser's built-in speech engine only when you press Transcribe. Browser vendors may process audio according to your browser settings.",
    };
  }
  return {
    available: false,
    reason: "Local transcription isn't available in this browser. Play the voice note directly or use your device's built-in live captions.",
  };
}

function readAll(): Record<string, TranscriptEntry> {
  try {
    const raw = JSON.parse(localStorage.getItem(TRANSCRIPTS_KEY) || "{}");
    if (raw && typeof raw === "object" && !Array.isArray(raw)) return raw as Record<string, TranscriptEntry>;
  } catch { /* corrupt or unavailable storage */ }
  return {};
}

function writeAll(map: Record<string, TranscriptEntry>) {
  try {
    const entries = Object.entries(map)
      .sort((a, b) => (b[1]?.updatedAt || 0) - (a[1]?.updatedAt || 0))
      .slice(0, MAX_STORED_TRANSCRIPTS);
    localStorage.setItem(TRANSCRIPTS_KEY, JSON.stringify(Object.fromEntries(entries)));
  } catch { /* quota or storage unavailable */ }
}

export function getSavedTranscript(messageId: string): TranscriptEntry | null {
  if (!messageId) return null;
  const entry = readAll()[messageId];
  if (!entry || typeof entry.text !== "string") return null;
  const text = sanitizeTranscript(entry.text);
  if (!text) return null;
  return {
    text,
    lang: typeof entry.lang === "string" ? entry.lang : "",
    updatedAt: typeof entry.updatedAt === "number" ? entry.updatedAt : 0,
  };
}

export function saveTranscript(messageId: string, text: string, lang = ""): TranscriptEntry | null {
  const cleaned = sanitizeTranscript(text);
  if (!messageId || !cleaned) return null;
  const entry: TranscriptEntry = { text: cleaned, lang, updatedAt: Date.now() };
  const all = readAll();
  all[messageId] = entry;
  writeAll(all);
  return entry;
}

export function removeTranscript(messageId: string) {
  if (!messageId) return;
  const all = readAll();
  if (!(messageId in all)) return;
  delete all[messageId];
  writeAll(all);
}
