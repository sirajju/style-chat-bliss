import { Fragment, useMemo, type ReactNode } from "react";
import { hasFormatting, parseBlocks, parseInline, type Block, type Inline } from "@/lib/format";
import { PackedEmojiText } from "./emoji/PackedEmoji";

const link = "underline underline-offset-2 [overflow-wrap:anywhere]";

function Inlines({ nodes }: { nodes: Inline[] }) {
  return <>{nodes.map((n, i) => {
    switch (n.t) {
      case "text": return <PackedEmojiText key={i} text={n.v} message />;
      case "url": return <a key={i} href={n.v} target="_blank" rel="noopener noreferrer nofollow" className={`${link} break-all`}>{n.v}</a>;
      case "link": return <a key={i} href={n.href} target="_blank" rel="noopener noreferrer nofollow" title={n.href} className={link}><Inlines nodes={n.c} /></a>;
      case "code": return <code key={i} className="rounded bg-black/[.07] px-1 py-px font-mono text-[0.88em] dark:bg-white/10">{n.v}</code>;
      case "b": return <strong key={i} className="font-semibold"><Inlines nodes={n.c} /></strong>;
      case "i": return <em key={i}><Inlines nodes={n.c} /></em>;
      case "s": return <s key={i}><Inlines nodes={n.c} /></s>;
    }
  })}</>;
}

/** Text content plus, on the last line, the reserved space for the time. */
function Line({ nodes, tail, className }: { nodes: Inline[]; tail?: ReactNode; className?: string }) {
  return <><span data-message-content dir="auto" className={className}><Inlines nodes={nodes} /></span>{tail}</>;
}

function Blocks({ blocks, tail, className }: { blocks: Block[]; tail?: ReactNode; className?: string }) {
  return <>{blocks.map((b, i) => {
    const end = i === blocks.length - 1 ? tail : undefined;
    switch (b.t) {
      case "p": return <p key={i} className="whitespace-pre-wrap"><Line nodes={b.c} tail={end} className={className} /></p>;
      case "h": {
        const size = b.level === 1 ? "text-[1.3em] font-bold" : b.level === 2 ? "text-[1.15em] font-bold" : "font-semibold";
        return <p key={i} role="heading" aria-level={b.level} className={`${size} leading-snug`}><Line nodes={b.c} tail={end} className={className} /></p>;
      }
      case "quote": return <blockquote key={i} className="border-l-[3px] border-emerald-600/70 pl-2 opacity-90 dark:border-emerald-400/70"><Blocks blocks={b.c} tail={end} className={className} /></blockquote>;
      case "ul": case "ol": {
        const List = b.t === "ul" ? "ul" : "ol";
        return <List key={i} start={b.t === "ol" ? b.start : undefined} className={`${b.t === "ul" ? "list-disc" : "list-decimal"} space-y-0.5 pl-5 marker:opacity-70`}>
          {b.items.map((item, k) => <li key={k}><Line nodes={item} tail={k === b.items.length - 1 ? end : undefined} className={className} /></li>)}
        </List>;
      }
      case "pre": return <Fragment key={i}>
        <pre className="my-0.5 overflow-x-auto whitespace-pre-wrap rounded-md bg-black/[.07] px-2 py-1.5 font-mono text-[0.85em] leading-relaxed dark:bg-white/10"><span data-message-content dir="ltr" className={className}>{b.v}</span></pre>
        {end}
      </Fragment>;
    }
  })}</>;
}

/** A message's text with formatting, safely rendered as elements. */
export function FormattedText({ text, tail, className }: { text: string; tail?: ReactNode; className?: string }) {
  const blocks = useMemo<Block[]>(() => hasFormatting(text) ? parseBlocks(text) : [{ t: "p", c: parseInline(text) }], [text]);
  if (blocks.length === 1 && blocks[0].t === "p") return <p className="whitespace-pre-wrap"><Line nodes={blocks[0].c} tail={tail} className={className} /></p>;
  return <div className="space-y-1"><Blocks blocks={blocks} tail={tail} className={className} /></div>;
}
