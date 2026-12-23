/**
 * P2.7 — Custom notification sounds (device-local, zero external audio assets).
 * Synthesizes gentle chimes locally via the Web Audio API, respecting mute,
 * browser autoplay restrictions, and explicit user preference.
 */

export type NotificationSoundId = "default" | "chime" | "pop" | "bell" | "soft" | "mute";

export const NOTIFICATION_SOUNDS: { id: NotificationSoundId; label: string; freqs: number[]; durationMs: number }[] = [
  { id: "default", label: "Bliss default", freqs: [587.33, 880], durationMs: 180 },
  { id: "chime", label: "Chime", freqs: [523.25, 659.25, 783.99], durationMs: 260 },
  { id: "pop", label: "Pop", freqs: [420, 620], durationMs: 110 },
  { id: "bell", label: "Bell", freqs: [783.99, 1046.5], durationMs: 280 },
  { id: "soft", label: "Soft pulse", freqs: [392], durationMs: 190 },
  { id: "mute", label: "Silent", freqs: [], durationMs: 0 },
];

const GLOBAL_SOUND_KEY = "bliss.sound.global";
const CHAT_SOUNDS_KEY = "bliss.sound.chats";
const VALID_SOUNDS = new Set<string>(NOTIFICATION_SOUNDS.map(s => s.id));

export function isNotificationSound(value: unknown): value is NotificationSoundId {
  return typeof value === "string" && VALID_SOUNDS.has(value);
}

export function getGlobalSound(): NotificationSoundId {
  try {
    const raw = localStorage.getItem(GLOBAL_SOUND_KEY);
    return isNotificationSound(raw) ? raw : "default";
  } catch {
    return "default";
  }
}

export function setGlobalSound(sound: NotificationSoundId) {
  if (!isNotificationSound(sound)) return;
  try { localStorage.setItem(GLOBAL_SOUND_KEY, sound); } catch { /* storage unavailable */ }
}

export function listChatSounds(): Record<string, NotificationSoundId> {
  try {
    const raw = JSON.parse(localStorage.getItem(CHAT_SOUNDS_KEY) || "{}");
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) return {};
    const out: Record<string, NotificationSoundId> = {};
    for (const [k, v] of Object.entries(raw)) {
      if (k && isNotificationSound(v)) out[k] = v;
    }
    return out;
  } catch {
    return {};
  }
}

export function getChatSound(chatId?: string): NotificationSoundId | null {
  if (!chatId) return null;
  return listChatSounds()[chatId] ?? null;
}

export function setChatSound(chatId: string, sound: NotificationSoundId | null) {
  if (!chatId) return;
  const all = listChatSounds();
  if (sound === null) delete all[chatId];
  else if (isNotificationSound(sound)) all[chatId] = sound;
  else return;
  try { localStorage.setItem(CHAT_SOUNDS_KEY, JSON.stringify(all)); } catch { /* storage unavailable */ }
}

export function resolveNotificationSound(chatId?: string, chatMuted = false): NotificationSoundId {
  if (chatMuted) return "mute";
  return getChatSound(chatId) ?? getGlobalSound();
}

/** Synthesizes the selected chime locally; fails silently if autoplay is blocked. */
export function playNotificationSound(
  soundOrChatId: NotificationSoundId | string,
  opts?: { muted?: boolean; isSoundId?: boolean },
): boolean {
  const id = opts?.isSoundId && isNotificationSound(soundOrChatId)
    ? soundOrChatId
    : resolveNotificationSound(soundOrChatId, !!opts?.muted);
  if (id === "mute" || typeof window === "undefined") return false;
  const preset = NOTIFICATION_SOUNDS.find(s => s.id === id);
  if (!preset || !preset.freqs.length) return false;
  const Ctx = (window as unknown as { AudioContext?: typeof AudioContext; webkitAudioContext?: typeof AudioContext }).AudioContext
    || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
  if (!Ctx) return false;
  try {
    const ctx = new Ctx();
    const now = ctx.currentTime;
    const step = preset.durationMs / 1000 / preset.freqs.length;
    preset.freqs.forEach((freq, i) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = "sine";
      osc.frequency.setValueAtTime(freq, now + i * step);
      gain.gain.setValueAtTime(0.0001, now + i * step);
      gain.gain.exponentialRampToValueAtTime(0.12, now + i * step + 0.015);
      gain.gain.exponentialRampToValueAtTime(0.0001, now + (i + 1) * step + 0.04);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now + i * step);
      osc.stop(now + (i + 1) * step + 0.05);
    });
    window.setTimeout(() => { void ctx.close().catch(() => {}); }, preset.durationMs + 150);
    return true;
  } catch {
    return false;
  }
}
