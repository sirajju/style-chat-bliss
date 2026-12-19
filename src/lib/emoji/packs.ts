import catalog from './catalog.json';
import atlas from './atlas.json';

export const EMOJI_PACKS = [
  { id: 'twemoji', label: 'Twemoji', description: 'Clean, expressive artwork' },
  { id: 'noto', label: 'Noto', description: 'Rounded, colourful artwork' },
  { id: 'system', label: 'System', description: 'Your device’s emoji' },
] as const;
export type EmojiPack = typeof EMOJI_PACKS[number]['id'];
export const DEFAULT_EMOJI_PACK: EmojiPack = 'twemoji';
export const normalizeEmojiPack = (value: unknown): EmojiPack =>
  EMOJI_PACKS.find(pack => pack.id === value)?.id ?? DEFAULT_EMOJI_PACK;
export const EMOJI_CATALOG = catalog;
type Sprite = { sheet: number; row: number; col: number; twemoji?: boolean; noto?: boolean };
const entries: Record<string, Sprite> = atlas.emojis;
const images = import.meta.glob<string>('../../assets/emoji/*.webp', { eager: true, query: '?url', import: 'default' });

export function emojiSprite(emoji: string, pack: EmojiPack) {
  if (pack === 'system') return undefined;
  const entry = entries[emoji];
  if (!entry?.[pack]) return undefined;
  const url = images[`../../assets/emoji/${pack}-${entry.sheet}.webp`];
  return url ? {
    backgroundImage: `url("${url}")`,
    backgroundSize: `${atlas.columns * 100}% ${atlas.rows * 100}%`,
    backgroundPosition: `${entry.col * 100 / (atlas.columns - 1)}% ${entry.row * 100 / (atlas.rows - 1)}%`,
  } : undefined;
}

type GraphemeSegmenter = { segment(text: string): Iterable<{ segment: string }> };
const Segmenter = (Intl as unknown as { Segmenter?: new (locale: string | undefined, options: { granularity: 'grapheme' }) => GraphemeSegmenter }).Segmenter;
const segmenter = Segmenter ? new Segmenter(undefined, { granularity: 'grapheme' }) : undefined;

/** Identify emoji presentation without treating ordinary text symbols as emoji. */
function isEmojiGrapheme(value: string): boolean {
  return !value.includes("\uFE0E") && (/\p{Emoji_Presentation}/u.test(value) ||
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
  if ((!styleNative && pack === 'system') || !segmenter || !/[\p{Emoji_Presentation}\p{Extended_Pictographic}\u20e3]/u.test(text)) return [{ text, packed: false }];
  const result: { text: string; packed: boolean; nativeEmoji?: boolean }[] = [];
  for (const { segment } of segmenter.segment(text)) {
    const packed = !!emojiSprite(segment, pack);
    const nativeEmoji = !packed && styleNative && isEmojiGrapheme(segment);
    const last = result.at(-1);
    if (!packed && !nativeEmoji && last && !last.packed && !last.nativeEmoji) last.text += segment;
    else result.push({ text: segment, packed, nativeEmoji });
  }
  return result;
}
