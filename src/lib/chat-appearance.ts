/**
 * P2.6 — Per-chat bubble accent colour overrides (device-local scope).
 * Pairs with existing per-chat wallpapers in ThemeContext without changing
 * the global account appearance schema.
 */

export type ChatAccent = "emerald" | "blue" | "violet" | "rose" | "amber" | "slate";

export const CHAT_ACCENTS: { id: ChatAccent; label: string; swatch: string }[] = [
  { id: "emerald", label: "Emerald", swatch: "bg-emerald-500" },
  { id: "blue", label: "Blue", swatch: "bg-blue-500" },
  { id: "violet", label: "Violet", swatch: "bg-violet-500" },
  { id: "rose", label: "Rose", swatch: "bg-rose-500" },
  { id: "amber", label: "Amber", swatch: "bg-amber-500" },
  { id: "slate", label: "Slate", swatch: "bg-slate-500" },
];

const CHAT_ACCENT_KEY = "bliss.chat-accents";
const VALID_ACCENTS = new Set<string>(CHAT_ACCENTS.map(a => a.id));

export function isChatAccent(value: unknown): value is ChatAccent {
  return typeof value === "string" && VALID_ACCENTS.has(value);
}

export function listChatAccents(): Record<string, ChatAccent> {
  try {
    const raw = JSON.parse(localStorage.getItem(CHAT_ACCENT_KEY) || "{}");
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) return {};
    const out: Record<string, ChatAccent> = {};
    for (const [k, v] of Object.entries(raw)) {
      if (k && isChatAccent(v)) out[k] = v;
    }
    return out;
  } catch {
    return {};
  }
}

export function getChatAccent(chatId?: string): ChatAccent | null {
  if (!chatId) return null;
  return listChatAccents()[chatId] ?? null;
}

export function setChatAccent(chatId: string, accent: ChatAccent | null) {
  if (!chatId) return;
  const all = listChatAccents();
  if (accent === null) delete all[chatId];
  else if (isChatAccent(accent)) all[chatId] = accent;
  else return;
  try {
    localStorage.setItem(CHAT_ACCENT_KEY, JSON.stringify(all));
  } catch { /* storage unavailable */ }
}
