/**
 * Message formatting: WhatsApp-style markers (*bold*, _italic_, ~strike~,
 * `mono`, ```block```) plus common Markdown (**bold**, __bold__, ~~strike~~,
 * [text](https://…), # headings, > quotes, - bullets, 1. numbered lists).
 *
 * The parser returns a small tree that the UI renders as React elements, so a
 * message can never inject HTML. Plain text parses to a single paragraph with
 * its spacing untouched.
 */

export type Inline =
  | { t: "text"; v: string }
  | { t: "url"; v: string }
  | { t: "code"; v: string }
  | { t: "b" | "i" | "s"; c: Inline[] }
  | { t: "link"; href: string; c: Inline[] };

export type Block =
  | { t: "p"; c: Inline[] }
  | { t: "h"; level: 1 | 2 | 3; c: Inline[] }
  | { t: "quote"; c: Block[] }
  | { t: "ul"; items: Inline[][] }
  | { t: "ol"; start: number; items: Inline[][] }
  | { t: "pre"; v: string };

const URL_AT = /https?:\/\/[^\s<>"'`]+/y;
const LINK_AT = /\[([^\]\n]{1,300})\]\(((?:https?:\/\/|mailto:)[^\s()<>"'`]{1,2000})\)/y;
// A marker opens after a space or punctuation and closes before one.
const EDGE = /[\s\p{P}\p{S}]/u;

function trimUrl(url: string) {
  while (/[.,!?:;'"\]}>*_~]$/.test(url) || (url.endsWith(")") && (url.match(/\(/g) || []).length < (url.match(/\)/g) || []).length)) url = url.slice(0, -1);
  return url;
}

/** Finds the closing marker for one opened at i, or -1. */
function closing(s: string, i: number, m: string, single: boolean): number {
  const from = i + m.length;
  if (from >= s.length || /\s/.test(s[from])) return -1;
  for (let j = s.indexOf(m, from + 1); j > 0; j = s.indexOf(m, j + 1)) {
    if (s.slice(from, j).includes("\n")) return -1;
    if (/\s/.test(s[j - 1])) continue;
    const after = s[j + m.length];
    if (single) {
      if (s[j + 1] === m) { j++; continue; }
      if (after !== undefined && !EDGE.test(after)) continue;
    }
    return j;
  }
  return -1;
}

export function parseInline(s: string, depth = 0): Inline[] {
  const out: Inline[] = [];
  let buf = "";
  const flush = () => { if (buf) { out.push({ t: "text", v: buf }); buf = ""; } };
  let i = 0;
  while (i < s.length) {
    const ch = s[i];
    const prev = i === 0 ? " " : s[i - 1];
    // Links first, so markers inside URLs stay literal.
    if ((ch === "h" || ch === "H") && (i === 0 || !/[\p{L}\p{N}]/u.test(prev))) {
      URL_AT.lastIndex = i;
      const m = URL_AT.exec(s);
      if (m) {
        const url = trimUrl(m[0]);
        if (url.length > 8) { flush(); out.push({ t: "url", v: url }); i += url.length; continue; }
      }
    }
    if (ch === "[" && depth < 3) {
      LINK_AT.lastIndex = i;
      const m = LINK_AT.exec(s);
      if (m) { flush(); out.push({ t: "link", href: m[2], c: parseInline(m[1], depth + 1) }); i += m[0].length; continue; }
    }
    if (ch === "`" && s[i + 1] !== "`") {
      const j = s.indexOf("`", i + 1);
      if (j > i + 1 && !s.slice(i + 1, j).includes("\n")) { flush(); out.push({ t: "code", v: s.slice(i + 1, j) }); i = j + 1; continue; }
    }
    if (depth < 4 && (ch === "*" || ch === "_" || ch === "~")) {
      const double = s[i + 1] === ch;
      const m = double ? ch + ch : ch;
      const opens = EDGE.test(prev) && prev !== ch;
      const j = opens ? closing(s, i, m, !double) : -1;
      if (j > 0) {
        flush();
        out.push({ t: ch === "_" ? (double ? "b" : "i") : ch === "*" ? "b" : "s", c: parseInline(s.slice(i + m.length, j), depth + 1) });
        i = j + m.length;
        continue;
      }
    }
    buf += ch;
    i++;
  }
  flush();
  return out;
}

const HEADING = /^(#{1,3})\s+(.+)$/;
const QUOTE = /^>\s?(.*)$/;
const BULLET = /^\s{0,3}[-*•]\s+(.+)$/;
const NUMBER = /^\s{0,3}(\d{1,4})[.)]\s+(.+)$/;
const FENCE = /^\s*```/;

export function parseBlocks(text: string, depth = 0): Block[] {
  const lines = text.split("\n");
  const blocks: Block[] = [];
  let para: string[] = [];
  const flush = () => {
    // Keep the writer's spacing inside a paragraph, but not around blocks.
    while (para.length && !para[0].trim()) para.shift();
    while (para.length && !para[para.length - 1].trim()) para.pop();
    if (para.length) blocks.push({ t: "p", c: parseInline(para.join("\n")) });
    para = [];
  };
  for (let n = 0; n < lines.length; n++) {
    const line = lines[n];
    if (FENCE.test(line)) {
      const rest = line.trim().slice(3);
      // ```one line``` or a fenced block that runs to a closing ```.
      if (rest.length > 3 && rest.endsWith("```")) { flush(); blocks.push({ t: "pre", v: rest.slice(0, -3) }); continue; }
      const body: string[] = [];
      let end = -1;
      if (rest !== "```") {
        const first = /^[\w+-]{0,20}$/.test(rest) ? null : rest; // drop a language tag
        if (first) body.push(first);
        for (let k = n + 1; k < lines.length; k++) {
          const l = lines[k];
          if (l.trimEnd().endsWith("```")) { const before = l.trimEnd().slice(0, -3); if (before) body.push(before); end = k; break; }
          body.push(l);
        }
      }
      if (end > 0) { flush(); blocks.push({ t: "pre", v: body.join("\n") }); n = end; continue; }
    }
    let m: RegExpMatchArray | null;
    if ((m = line.match(HEADING))) { flush(); blocks.push({ t: "h", level: m[1].length as 1 | 2 | 3, c: parseInline(m[2].trim()) }); continue; }
    if (depth < 3 && QUOTE.test(line)) {
      flush();
      const inner: string[] = [];
      while (n < lines.length && (m = lines[n].match(QUOTE))) { inner.push(m[1]); n++; }
      n--;
      blocks.push({ t: "quote", c: parseBlocks(inner.join("\n"), depth + 1) });
      continue;
    }
    if (BULLET.test(line) && !/^\s{0,3}\*\S.*\*\s*$/.test(line)) {
      flush();
      const items: Inline[][] = [];
      while (n < lines.length && (m = lines[n].match(BULLET))) { items.push(parseInline(m[1])); n++; }
      n--;
      blocks.push({ t: "ul", items });
      continue;
    }
    if ((m = line.match(NUMBER))) {
      flush();
      const start = Number(m[1]);
      const items: Inline[][] = [];
      while (n < lines.length && (m = lines[n].match(NUMBER))) { items.push(parseInline(m[2])); n++; }
      n--;
      blocks.push({ t: "ol", start, items });
      continue;
    }
    para.push(line);
  }
  flush();
  return blocks.length ? blocks : [{ t: "p", c: [] }];
}

const inlineText = (c: Inline[]): string => c.map(x => "c" in x ? inlineText(x.c) : x.v).join("");

function blockText(b: Block): string {
  switch (b.t) {
    case "p": case "h": return inlineText(b.c);
    case "quote": return b.c.map(blockText).join("\n");
    case "ul": return b.items.map(i => "• " + inlineText(i)).join("\n");
    case "ol": return b.items.map((i, k) => `${b.start + k}. ${inlineText(i)}`).join("\n");
    case "pre": return b.v;
  }
}

/** Message text without formatting markers, for previews, notifications and quotes. */
export const plainText = (text: string): string => hasFormatting(text) ? parseBlocks(text).map(blockText).join("\n") : text;

/** True when the text uses any formatting, so the plain fast path can be skipped. */
export const hasFormatting = (text: string) => /[*_~`[#>]|^\s*(\d{1,4}[.)]|[-•])\s/m.test(text);
