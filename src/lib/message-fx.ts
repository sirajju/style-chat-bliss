/**
 * Decorative text styles and full-screen send effects. A message carries them
 * as { s?: style, e?: effect }: inside the encrypted payload (key "x") in
 * end-to-end encrypted chats, or as the server-checked "fx" field otherwise.
 * The names here must match backend/message_style.go.
 */

export const TEXT_STYLES = [
  { id: "neon", label: "Neon" },
  { id: "typewriter", label: "Typewriter" },
  { id: "serif", label: "Classic" },
  { id: "script", label: "Script" },
  { id: "strong", label: "Strong" },
  { id: "rainbow", label: "Rainbow" },
  { id: "outline", label: "Outline" },
  { id: "retro", label: "Retro" },
  { id: "glitch", label: "Glitch" },
  { id: "wobble", label: "Wobble" },
  { id: "big", label: "Big" },
  { id: "whisper", label: "Whisper" },
  { id: "fire", label: "Fire" },
  { id: "love", label: "Love" },
  { id: "ice", label: "Ice" },
  { id: "gold", label: "Gold" },
] as const;

export const SEND_EFFECTS = [
  { id: "popper", label: "Party popper", icon: "🎉" },
  { id: "confetti", label: "Confetti", icon: "🎊" },
  { id: "balloons", label: "Balloons", icon: "🎈" },
  { id: "fireworks", label: "Fireworks", icon: "🎆" },
  { id: "hearts", label: "Hearts", icon: "💖" },
  { id: "kiss", label: "Kisses", icon: "💋" },
  { id: "stars", label: "Stars", icon: "🌟" },
  { id: "snow", label: "Snow", icon: "❄️" },
  { id: "petals", label: "Petals", icon: "🌸" },
  { id: "bubbles", label: "Bubbles", icon: "🫧" },
  { id: "money", label: "Money rain", icon: "💸" },
  { id: "rain", label: "Rain", icon: "🌧️" },
  { id: "lasers", label: "Lasers", icon: "🪩" },
  { id: "emoji", label: "Emoji rain", icon: "😂" },
] as const;

export type TextStyle = typeof TEXT_STYLES[number]["id"];
export type SendEffect = typeof SEND_EFFECTS[number]["id"];
/** g: sent as a gift, which the recipient taps to unwrap. */
export type MessageFx = { s?: TextStyle; e?: SendEffect; g?: boolean };

const styleIds = new Set<string>(TEXT_STYLES.map(s => s.id));
const effectIds = new Set<string>(SEND_EFFECTS.map(e => e.id));

/** Accepts only known names; anything else is ignored. */
export function parseFx(raw: unknown): MessageFx | undefined {
  if (!raw || typeof raw !== "object") return undefined;
  const { s, e, g } = raw as Record<string, unknown>;
  const out: MessageFx = {};
  if (typeof s === "string" && styleIds.has(s)) out.s = s as TextStyle;
  if (typeof e === "string" && effectIds.has(e)) out.e = e as SendEffect;
  if (g === true) out.g = true;
  return out.s || out.e || out.g ? out : undefined;
}

export const styleLabel = (s?: string) => TEXT_STYLES.find(x => x.id === s)?.label;
export const effectInfo = (e?: string) => SEND_EFFECTS.find(x => x.id === e);
