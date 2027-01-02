import catalog from "./emoji/catalog.json" with { type: "json" };

export type EmojiItem = { emoji: string; name: string; aliases?: string };
export type EmojiGroup = { label: string; items: EmojiItem[] };
export type EmojiHistory = { recent: string[]; favourites: string[] };
export const MAX_RECENT_EMOJI = 32;
export const MAX_FAVOURITE_EMOJI = 256;
export const EMPTY_EMOJI_HISTORY: EmojiHistory = { recent: [], favourites: [] };

const catalogItems = new Map(catalog.flatMap(group => group.items.map(item => [item.emoji, item] as const)));
type Segmenter = { segment(text: string): Iterable<{segment: string}> };
const SegmenterConstructor = (Intl as unknown as {Segmenter?: new (locale: string|undefined, options:{granularity:"grapheme"})=>Segmenter}).Segmenter;
const segmenter = SegmenterConstructor ? new SegmenterConstructor(undefined,{granularity:"grapheme"}) : undefined;

/** Only one actual emoji grapheme can enter the history. This never accepts
 * arbitrary search text, message text, sticker identifiers or URLs. Sticker
 * use is tracked separately in sticker-usage.ts. */
export function validPickerEmoji(value: unknown): value is string {
  if (typeof value !== "string" || !value || value.length > 64) return false;
  if (catalogItems.has(value)) return true;
  if (!segmenter || [...segmenter.segment(value)].length !== 1 || value.includes("\uFE0E")) return false;
  if (/^[0-9#*]\uFE0F?\u20E3$/u.test(value)) return true;
  if (/^[\p{Regional_Indicator}]{2}$/u.test(value)) return true;
  if (/[\p{Regional_Indicator}]/u.test(value) || /^\p{Emoji_Modifier}$/u.test(value)) return false;
  const codepoints=Array.from(value);
  if (codepoints.some(point=>point.codePointAt(0)!<0x80)) return false;
  // Allow emoji bases, modifiers, presentation selectors, joiners and
  // subdivision-flag tags; reject lone joiners and unrelated combining text.
  return codepoints.every(point=>{
    const code=point.codePointAt(0)!;
    return /\p{Emoji}/u.test(point) || code===0xFE0F || code===0x200D || (code>=0xE0020&&code<=0xE007F);
  }) && (/\p{Emoji_Presentation}/u.test(value) || /\p{Emoji}\uFE0F/u.test(value));
}
function uniqueEmoji(value: unknown, max: number): string[] {
  if (!Array.isArray(value)) return [];
  const result: string[] = [], seen = new Set<string>();
  // Bound validation work even for corrupt or oversized local storage.
  for (const item of value.slice(0, 1024)) {
    if (validPickerEmoji(item) && !seen.has(item)) { result.push(item); seen.add(item); }
    if (result.length === max) break;
  }
  return result;
}
export function normalizeEmojiHistory(value: unknown): EmojiHistory {
  const raw = value && typeof value === "object" && !Array.isArray(value) ? value as Partial<EmojiHistory> : {};
  return { recent: uniqueEmoji(raw.recent, MAX_RECENT_EMOJI), favourites: uniqueEmoji(raw.favourites, MAX_FAVOURITE_EMOJI) };
}
export function recordEmoji(history: EmojiHistory, emoji: string): EmojiHistory {
  if (!validPickerEmoji(emoji) || history.recent[0] === emoji) return history;
  return {...history, recent:[emoji,...history.recent.filter(e=>e!==emoji)].slice(0,MAX_RECENT_EMOJI)};
}
export function toggleFavouriteEmoji(history: EmojiHistory, emoji: string): EmojiHistory {
  if (!validPickerEmoji(emoji)) return history;
  if (history.favourites.includes(emoji)) return {...history,favourites:history.favourites.filter(e=>e!==emoji)};
  if (history.favourites.length >= MAX_FAVOURITE_EMOJI) return history;
  return {...history,favourites:[emoji,...history.favourites]};
}
export function clearRecentEmoji(history: EmojiHistory): EmojiHistory {
  return history.recent.length ? {...history,recent:[]} : history;
}
export const emojiHistoryKey = (account: string|null) => account
  ? "bliss.emoji-history.v1.account:"+encodeURIComponent(account)
  : "bliss.emoji-history.v1.preview";

export function parseEmojiHistory(value: string|null): EmojiHistory {
  try { return normalizeEmojiHistory(JSON.parse(value && value.length<=60000 ? value : "null")); }
  catch { return {recent:[],favourites:[]}; }
}
export function readEmojiHistory(account: string|null, storage?: Pick<Storage,"getItem">): EmojiHistory {
  try { return parseEmojiHistory((storage??localStorage).getItem(emojiHistoryKey(account))); }
  catch { return {recent:[],favourites:[]}; }
}
export function writeEmojiHistory(account: string|null, history: EmojiHistory, storage?: Pick<Storage,"setItem">): boolean {
  try { (storage??localStorage).setItem(emojiHistoryKey(account), JSON.stringify(normalizeEmojiHistory(history))); return true; }
  catch { return false; }
}

export function emojiItem(emoji: string): EmojiItem {
  return catalogItems.get(emoji) ?? {emoji,name:"native emoji"};
}
const searchText = (text: string) => text.normalize("NFKD").toLowerCase().replace(/\p{M}/gu,"").replace(/[_:-]+/g," ").trim();
export function searchEmoji(query: string, history: EmojiHistory): EmojiGroup[] {
  const term = searchText(query);
  if (!query.trim()) return catalog;
  const raw = query.trim();
  const exact = catalogItems.get(raw);
  if (exact) return [{ label: "Emoji", items: [exact] }];
  const words=term.split(/\s+/).filter(Boolean);
  const match=(item:EmojiItem,group="")=>item.emoji.includes(raw) ||
    (words.length>0 && (words.every(word=>searchText(item.name + " " + (item.aliases ?? "")).includes(word)) ||
      words.every(word=>searchText(group).includes(word))));
  const groups: EmojiGroup[] = catalog.map(group=>({...group,items:group.items.filter(item=>match(item,group.label))})).filter(group=>group.items.length);
  // Unknown future emoji can be pasted into search even if a local pack has no sprite.
  // Persisted native-only choices stay searchable without importing a third party.
  const native = [...new Set([...(validPickerEmoji(raw)?[raw]:[]),...history.favourites,...history.recent])]
    .filter(e=>!catalogItems.has(e)&&validPickerEmoji(e)).map(emojiItem).filter(item=>match(item));
  if(native.length)groups.unshift({label:"System emoji",items:native});
  return groups;
}

/** The ":word" being typed right before the caret (WhatsApp's emoji search): at least 2 letters, after a space,
 *  the start or another emoji. Not after a letter: Enter picks a match, and "time:ok" must stay as typed. */
export function colonQuery(text: string, caret: number): { start: number; term: string } | null {
  const before = text.slice(0, caret);
  const match = /(?:^|\s|\p{Extended_Pictographic}|\p{Emoji_Modifier}|\p{Regional_Indicator}|\uFE0F|\u20E3|\u{E007F}):([\p{L}\p{N}_+-]{2,30})$/u.exec(before);
  if (!match) return null;
  return { start: caret - match[1].length - 1, term: match[1] };
}

// Everyday chat words the Unicode names miss (WhatsApp's keywords cover these).
const CHAT_WORDS: Record<string, string> = {
  lol: "😂", haha: "😂", lmao: "🤣", ok: "👌", okay: "👌", yes: "👍", no: "👎", love: "❤️", sad: "😢", angry: "😠",
  kiss: "😘", cool: "😎", wow: "😮", party: "🥳", clap: "👏", pray: "🙏", thanks: "🙏", think: "🤔", sleep: "😴", hi: "👋", bye: "👋",
};

/** Emoji whose name or alias matches [term]: name prefixes first, then word prefixes, then anywhere. */
export function emojiSuggestions(term: string, limit = 8): EmojiItem[] {
  const t = searchText(term);
  if (t.length < 2) return [];
  const ranked: [number, EmojiItem][] = [];
  for (const item of catalogItems.values()) {
    if (/[\u{1F3FB}-\u{1F3FF}]/u.test(item.emoji)) continue; // the base emoji only, no skin tones, like WhatsApp
    const name = searchText(item.name), words = searchText(`${item.name} ${item.aliases ?? ""}`).split(" ");
    const rank = name === t || name.split(" ").includes(t) ? 0 : name.startsWith(t) ? 1 : words.includes(t) ? 2
      : words.some(w => w.startsWith(t)) ? 3 : words.join(" ").includes(t) ? 4 : -1;
    if (rank >= 0) ranked.push([rank * 100 + Math.min(name.length, 99), item]);
  }
  for (const [word, emoji] of Object.entries(CHAT_WORDS)) {
    const item = catalogItems.get(emoji);
    if (item && word.startsWith(t)) ranked.push([word === t ? -2 : -1, item]);
  }
  const seen = new Set<string>();
  return ranked.sort((a, b) => a[0] - b[0]).map(([, item]) => item).filter(item => !seen.has(item.emoji) && !!seen.add(item.emoji)).slice(0, limit);
}
