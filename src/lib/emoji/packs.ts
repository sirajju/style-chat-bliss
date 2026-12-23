import catalog from './catalog.json';
import atlas from './atlas.json';
import modern from './modern-atlas.json';

export const EMOJI_PACKS = [
  { id: 'twemoji', label: 'Twemoji', description: 'Classic Twemoji with modern Noto fallback' },
  { id: 'noto', label: 'Noto', description: 'Rounded, colourful artwork' },
  { id: 'system', label: 'System', description: 'Your device’s emoji (coverage depends on device)' },
] as const;
export type EmojiPack = typeof EMOJI_PACKS[number]['id'];
export const DEFAULT_EMOJI_PACK: EmojiPack = 'twemoji';
export const normalizeEmojiPack = (value: unknown): EmojiPack =>
  EMOJI_PACKS.find(pack => pack.id === value)?.id ?? DEFAULT_EMOJI_PACK;
export const EMOJI_CATALOG = catalog;
type Sprite = { sheet: number; row: number; col: number; twemoji?: boolean; noto?: boolean };
const entries: Record<string, Sprite> = atlas.emojis;
const images = import.meta.glob<string>('../../assets/emoji/*.webp', { eager: true, query: '?url', import: 'default' });

const modernEntries: Record<string, number[]> = modern.emojis;
const aliases: Record<string, string> = modern.aliases;

/** Original pack artwork takes priority; newer Unicode sequences use local Noto artwork.
 * System deliberately uses the device renderer, not a third-party download. */
export function emojiSprite(emoji: string, pack: EmojiPack) {
  if (pack === 'system' || emoji.includes("\uFE0E")) return undefined;
  const canonical = entries[emoji] || modernEntries[emoji] ? emoji : aliases[emoji];
  const entry = entries[canonical];
  if (entry?.[pack]) {
    const url = images[`../../assets/emoji/${pack}-${entry.sheet}.webp`];
    if (url) return {
      backgroundImage: `url("${url}")`,
      backgroundSize: `${atlas.columns * 100}% ${atlas.rows * 100}%`,
      backgroundPosition: `${entry.col * 100 / (atlas.columns - 1)}% ${entry.row * 100 / (atlas.rows - 1)}%`,
    };
  }
  const fallback = modernEntries[canonical];
  if (!fallback) return undefined;
  const [sheet, row, col] = fallback;
  const url = images[`../../assets/emoji/modern-${sheet}.webp`];
  return url ? {
    backgroundImage: `url("${url}")`,
    backgroundSize: `${modern.columns * 100}% ${modern.rows * 100}%`,
    backgroundPosition: `${col * 100 / (modern.columns - 1)}% ${row * 100 / (modern.rows - 1)}%`,
  } : undefined;
}

type GraphemeSegmenter = { segment(text: string): Iterable<{ segment: string }> };
const Segmenter = (Intl as unknown as { Segmenter?: new (locale: string | undefined, options: { granularity: 'grapheme' }) => GraphemeSegmenter }).Segmenter;
const segmenter = Segmenter ? new Segmenter(undefined, { granularity: 'grapheme' }) : undefined;

/** Identify emoji presentation without treating ordinary text symbols as emoji. */
function isEmojiGrapheme(value: string): boolean {
  return !value.includes("\uFE0E") && (!!entries[value] || !!modernEntries[value] || /\p{Emoji_Presentation}/u.test(value) ||
    (/\p{Emoji}/u.test(value) && /[\uFE0F\u20E3]/u.test(value)));
}

/** A short emoji-only message gets a display-size glyph, never a rewritten payload. */
export function isShortEmojiMessage(text: string): boolean {
  if (!segmenter || !text.trim() || /[\r\n]/.test(text)) return false;
  const graphemes = [...segmenter.segment(text.trim())].map(part => part.segment).filter(value => value.trim());
  return graphemes.length <= 3 && graphemes.every(isEmojiGrapheme);
}

/** Never split a ZWJ, variation selector, skin-tone or flag sequence.
 * Keep unsupported graphemes exactly as typed; old engines use native emoji. */
export function splitPackedText(text: string, pack: EmojiPack, styleNative = false): { text: string; packed: boolean; nativeEmoji?: boolean }[] {
  if ((!styleNative && pack === 'system') || !segmenter || !/[^\p{ASCII}]/u.test(text)) return [{ text, packed: false }];
  const result: { text: string; packed: boolean; nativeEmoji?: boolean }[] = [];
  for (const { segment } of segmenter.segment(text)) {
    const packed = isEmojiGrapheme(segment) && !!emojiSprite(segment, pack);
    const nativeEmoji = !packed && styleNative && isEmojiGrapheme(segment);
    const last = result.at(-1);
    if (!packed && !nativeEmoji && last && !last.packed && !last.nativeEmoji) last.text += segment;
    else result.push({ text: segment, packed, nativeEmoji });
  }
  return result;
}
