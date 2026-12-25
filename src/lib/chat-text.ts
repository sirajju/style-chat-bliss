/** Device-only chat text size and font (N58 §2). Scales message text, quotes,
 * captions and the composer; the rest of the UI keeps its size. Not synced. */
export const TEXT_SIZE_KEY = "bliss:text-size";
export const CHAT_FONT_KEY = "bliss:chat-font";

export type TextSize = "small" | "default" | "large" | "xlarge";
export type ChatFont = "system" | "rounded" | "serif" | "mono";

export const TEXT_SIZES: readonly { id: TextSize; label: string; scale: number }[] = [
  { id: "small", label: "Small", scale: 0.875 },
  { id: "default", label: "Default", scale: 1 },
  { id: "large", label: "Large", scale: 1.15 },
  { id: "xlarge", label: "Extra large", scale: 1.3 },
];

/** CSS families with system fallbacks. "System" keeps the app font. */
export const CHAT_FONTS: readonly { id: ChatFont; label: string; css: string }[] = [
  { id: "system", label: "System", css: "inherit" },
  { id: "rounded", label: "Rounded", css: 'ui-rounded, "SF Pro Rounded", "Nunito", "Varela Round", "Quicksand", system-ui, sans-serif' },
  { id: "serif", label: "Serif", css: 'ui-serif, Georgia, Cambria, "Times New Roman", serif' },
  { id: "mono", label: "Monospace", css: 'ui-monospace, SFMono-Regular, Menlo, Consolas, "Liberation Mono", monospace' },
];

export const normalizeTextSize = (v: unknown): TextSize => TEXT_SIZES.some(s => s.id === v) ? v as TextSize : "default";
export const normalizeChatFont = (v: unknown): ChatFont => CHAT_FONTS.some(f => f.id === v) ? v as ChatFont : "system";
export const textScale = (size: unknown): number => TEXT_SIZES.find(s => s.id === normalizeTextSize(size))!.scale;
export const chatFontFamily = (font: unknown): string => CHAT_FONTS.find(f => f.id === normalizeChatFont(font))!.css;

type Get = Pick<Storage, "getItem">;
type Set = Pick<Storage, "setItem">;
const store = (): Storage | undefined => { try { return globalThis.localStorage; } catch { return undefined; } };

export function readChatText(storage: Get | undefined = store()): { size: TextSize; font: ChatFont } {
  try { return { size: normalizeTextSize(storage?.getItem(TEXT_SIZE_KEY)), font: normalizeChatFont(storage?.getItem(CHAT_FONT_KEY)) }; }
  catch { return { size: "default", font: "system" }; }
}

export function saveChatText(value: { size?: TextSize; font?: ChatFont }, storage: Set | undefined = store()): boolean {
  try {
    if (value.size) storage?.setItem(TEXT_SIZE_KEY, normalizeTextSize(value.size));
    if (value.font) storage?.setItem(CHAT_FONT_KEY, normalizeChatFont(value.font));
    return !!storage;
  } catch { return false; }
}

/** Applies the setting to the document: `--bliss-text-scale` and `data-chat-font`. */
export function applyChatText(value = readChatText(), root: HTMLElement | undefined = globalThis.document?.documentElement) {
  if (!root) return;
  root.style.setProperty("--bliss-text-scale", String(textScale(value.size)));
  if (value.font === "system") root.removeAttribute("data-chat-font");
  else root.dataset.chatFont = value.font;
}
