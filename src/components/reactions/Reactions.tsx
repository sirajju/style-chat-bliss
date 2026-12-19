import { EmojiGlyph } from "@/components/emoji/PackedEmoji";
import { useEffect, useState } from "react";
import { Plus, SmilePlus, Sticker } from "lucide-react";
import { useAxios } from "@/hooks/use-axios";
import { BUILTIN_STICKERS, builtinStickerPng, stickerUrl, svgDataUrl } from "@/lib/stickers";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { reactionChoices } from "@/lib/quick-reaction";
import { MORE_REACTIONS, QUICK_REACTIONS, STICKER_REACTION, isStickerReaction, myReaction, reactionStickerUrl, type Reaction } from "@/lib/reactions";

/** An emoji, or the small picture of a sticker reaction. */
export function ReactionGlyph({ emoji, size = "sm" }: { emoji: string; size?: "sm" | "lg" }) {
  if (!isStickerReaction(emoji)) return <EmojiGlyph emoji={emoji} />;
  return <img src={reactionStickerUrl(emoji)} alt="sticker" loading="lazy" className={`${size === "lg" ? "h-9 w-9" : "h-6 w-6"} object-contain drop-shadow-sm`} />;
}
const label = (emoji: string) => isStickerReaction(emoji) ? "a sticker" : emoji;

/** Your saved stickers and the built-in pack, for reacting with a sticker. */
function StickerReactions({ onPick }: { onPick: (value: string) => void }) {
  const { fetch } = useAxios();
  const [mine, setMine] = useState<string[] | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    let live = true;
    void fetch("/stickers").then(r => { if (live) setMine(r.status === 200 && Array.isArray(r.data) ? (r.data as unknown[]).filter((s): s is string => typeof s === "string") : []); });
    return () => { live = false; };
  }, [fetch]);
  // A built-in sticker joins your library first, so it has an id to react with.
  const builtin = async (svg: string) => {
    if (busy) return;
    setBusy(true);
    try {
      const png = await builtinStickerPng(svg);
      const r = await fetch("/stickers", { method: "POST", data: png, headers: { "Content-Type": "image/png" }, timeout: 60000 });
      if ((r.status === 200 || r.status === 201) && r.data?.id) onPick(STICKER_REACTION + r.data.id);
    } finally { setBusy(false); }
  };
  const tile = "grid aspect-square w-full place-items-center rounded-lg p-1 transition hover:scale-105 hover:bg-muted focus-visible:outline focus-visible:outline-2 disabled:opacity-50";
  return (
    <div className="mt-1 max-h-56 overflow-y-auto border-t border-border pt-1.5">
      {mine === null ? <p className="p-3 text-center text-xs text-muted-foreground">Loading stickers…</p> : <>
        {mine.length > 0 && <>
          <p className="px-1 pb-1 text-[11px] font-semibold uppercase tracking-wide text-muted-foreground">Your stickers</p>
          <div className="mb-2 grid grid-cols-5 gap-1">
            {mine.map(id => <button key={id} type="button" disabled={busy} className={tile} aria-label="React with this sticker" onClick={() => onPick(STICKER_REACTION + id)}><img src={stickerUrl(id)} alt="" loading="lazy" className="h-full w-full object-contain" /></button>)}
          </div>
        </>}
        <p className="px-1 pb-1 text-[11px] font-semibold uppercase tracking-wide text-muted-foreground">Blip</p>
        <div className="grid grid-cols-5 gap-1">
          {BUILTIN_STICKERS.map(s => <button key={s.id} type="button" disabled={busy} className={tile} aria-label={`React with the ${s.label} sticker`} onClick={() => void builtin(s.svg)}><img src={svgDataUrl(s.svg)} alt="" className="h-full w-full" /></button>)}
        </div>
      </>}
    </div>
  );
}

const who = (r: Reaction) => {
  const shown = r.users.slice(0, 8).join(", ");
  return r.users.length > 8 ? `${shown} and ${r.users.length - 8} more` : shown;
};

/** Reaction chips under a message; tapping one adds or removes yours. */
export function ReactionPills({ reactions, isOwn, onReact }: { reactions?: Reaction[]; isOwn: boolean; onReact?: (emoji: string) => void }) {
  if (!reactions?.length) return null;
  return (
    <div className={`-mt-2 flex min-w-0 max-w-full flex-wrap gap-1 px-2 ${isOwn ? "justify-end" : "justify-start"}`}>
      {reactions.map(r => (
        <button key={r.emoji} type="button" disabled={!onReact}
          onClick={() => onReact?.(r.mine ? "" : r.emoji)}
          title={`${who(r)}${r.mine ? " · tap to remove" : ""}`}
          aria-label={`${label(r.emoji)} ${r.count}: ${who(r)}${r.mine ? ". Remove your reaction" : `. React with ${label(r.emoji)}`}`}
          aria-pressed={!!r.mine}
          className={`relative z-[1] flex h-8 items-center gap-1 rounded-full border px-2 text-xs shadow-sm transition ${r.mine ? "border-emerald-500 bg-emerald-50 dark:bg-emerald-950/60" : "border-border bg-card"} hover:scale-105 focus-visible:outline focus-visible:outline-2 disabled:hover:scale-100`}>
          <span className="text-lg leading-none"><ReactionGlyph emoji={r.emoji} /></span>
          {r.count > 1 && <span className="tabular-nums text-muted-foreground">{r.count}</span>}
        </button>
      ))}
    </div>
  );
}

/** The quick-react button beside a message. */
export function ReactionPicker({ reactions, onReact, align, favourite }: { favourite?: string; reactions?: Reaction[]; onReact: (emoji: string) => void; align: "start" | "end" }) {
  const [open, setOpen] = useState(false);
  const [more, setMore] = useState<"" | "emoji" | "stickers">("");
  const mine = myReaction(reactions);
  const choices = favourite ? reactionChoices(favourite) : {quick:QUICK_REACTIONS,more:MORE_REACTIONS};
  const pick = (emoji: string) => { onReact(emoji === mine ? "" : emoji); setOpen(false); };
  const button = (emoji: string) => (
    <button key={emoji} type="button" onClick={() => pick(emoji)} aria-label={emoji === mine ? `Remove ${emoji}` : `React with ${emoji}`} aria-pressed={emoji === mine} title={emoji === favourite ? "Favourite reaction" : undefined}
      className={`grid h-11 min-w-0 w-full place-items-center rounded-lg text-2xl transition hover:scale-105 hover:bg-muted focus-visible:outline focus-visible:outline-2 ${emoji === mine ? "bg-emerald-100 dark:bg-emerald-900/60" : ""}`}><EmojiGlyph emoji={emoji} /></button>
  );
  return (
    <Popover open={open} onOpenChange={o => { setOpen(o); if (!o) setMore(""); }}>
      <PopoverTrigger asChild>
        <button type="button" data-message-action-trigger aria-label="React" className="rounded p-1 transition-opacity hover:bg-accent opacity-0 pointer-events-none group-hover:opacity-100 group-hover:pointer-events-auto group-focus-within:opacity-100 group-focus-within:pointer-events-auto focus-visible:opacity-100 focus-visible:pointer-events-auto data-[state=open]:opacity-100 data-[state=open]:pointer-events-auto">
          <SmilePlus className="h-4 w-4 text-muted-foreground" />
        </button>
      </PopoverTrigger>
      <PopoverContent align={align} side="top" collisionPadding={8} aria-label="Choose reaction" className="w-[min(22rem,calc(100vw-1rem))] max-w-[var(--radix-popover-content-available-width)] max-h-[min(24rem,var(--radix-popover-content-available-height))] overflow-y-auto overflow-x-hidden overscroll-contain rounded-xl p-1.5">
        <div className="grid grid-cols-4 min-[400px]:grid-cols-8 items-center gap-0.5">
          {choices.quick.map(button)}
          <button type="button" aria-label="React with a sticker" aria-expanded={more === "stickers"} onClick={() => setMore(m => m === "stickers" ? "" : "stickers")}
            className={`grid h-11 w-full min-w-0 place-items-center rounded-lg text-muted-foreground hover:bg-accent focus-visible:outline focus-visible:outline-2 ${more === "stickers" ? "bg-emerald-100 text-emerald-700 dark:bg-emerald-900/60 dark:text-emerald-300" : "bg-muted"}`}><Sticker className="h-4 w-4" /></button>
          <button type="button" aria-label="More reactions" aria-expanded={more === "emoji"} onClick={() => setMore(m => m === "emoji" ? "" : "emoji")}
            className={`grid h-11 w-full min-w-0 place-items-center rounded-lg text-muted-foreground hover:bg-accent focus-visible:outline focus-visible:outline-2 ${more === "emoji" ? "bg-emerald-100 text-emerald-700 dark:bg-emerald-900/60 dark:text-emerald-300" : "bg-muted"}`}><Plus className="h-4 w-4" /></button>
        </div>
        {more === "emoji" && <div className="mt-1 grid max-h-48 grid-cols-4 min-[400px]:grid-cols-8 gap-0.5 overflow-y-auto border-t border-border pt-1">{choices.more.map(button)}</div>}
        {more === "stickers" && <StickerReactions onPick={value => { onReact(value); setOpen(false); setMore(""); }} />}
      </PopoverContent>
    </Popover>
  );
}
