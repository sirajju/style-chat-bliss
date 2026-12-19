import { EmojiGlyph } from "@/components/emoji/PackedEmoji";
import { useState } from "react";
import { Plus, SmilePlus } from "lucide-react";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { MORE_REACTIONS, QUICK_REACTIONS, myReaction, type Reaction } from "@/lib/reactions";

const who = (r: Reaction) => {
  const shown = r.users.slice(0, 8).join(", ");
  return r.users.length > 8 ? `${shown} and ${r.users.length - 8} more` : shown;
};

/** Reaction chips under a message; tapping one adds or removes yours. */
export function ReactionPills({ reactions, isOwn, onReact }: { reactions?: Reaction[]; isOwn: boolean; onReact?: (emoji: string) => void }) {
  if (!reactions?.length) return null;
  return (
    <div className={`-mt-2 flex flex-wrap gap-1 px-2 ${isOwn ? "justify-end" : "justify-start"}`}>
      {reactions.map(r => (
        <button key={r.emoji} type="button" disabled={!onReact}
          onClick={() => onReact?.(r.mine ? "" : r.emoji)}
          title={`${who(r)}${r.mine ? " · tap to remove" : ""}`}
          aria-label={`${r.emoji} ${r.count}: ${who(r)}${r.mine ? ". Remove your reaction" : `. React with ${r.emoji}`}`}
          aria-pressed={!!r.mine}
          className={`relative z-[1] flex h-8 items-center gap-1 rounded-full border px-2 text-xs shadow-sm transition ${r.mine ? "border-emerald-500 bg-emerald-50 dark:bg-emerald-950/60" : "border-border bg-card"} hover:scale-105 focus-visible:outline focus-visible:outline-2 disabled:hover:scale-100`}>
          <span className="text-lg leading-none"><EmojiGlyph emoji={r.emoji} /></span>
          {r.count > 1 && <span className="tabular-nums text-muted-foreground">{r.count}</span>}
        </button>
      ))}
    </div>
  );
}

/** The quick-react button beside a message. */
export function ReactionPicker({ reactions, onReact, align }: { reactions?: Reaction[]; onReact: (emoji: string) => void; align: "start" | "end" }) {
  const [open, setOpen] = useState(false);
  const [more, setMore] = useState(false);
  const mine = myReaction(reactions);
  const pick = (emoji: string) => { onReact(emoji === mine ? "" : emoji); setOpen(false); };
  const button = (emoji: string) => (
    <button key={emoji} type="button" onClick={() => pick(emoji)} aria-label={emoji === mine ? `Remove ${emoji}` : `React with ${emoji}`} aria-pressed={emoji === mine}
      className={`grid h-11 min-w-0 w-full place-items-center rounded-lg text-2xl transition hover:scale-105 hover:bg-muted focus-visible:outline focus-visible:outline-2 ${emoji === mine ? "bg-emerald-100 dark:bg-emerald-900/60" : ""}`}><EmojiGlyph emoji={emoji} /></button>
  );
  return (
    <Popover open={open} onOpenChange={o => { setOpen(o); if (!o) setMore(false); }}>
      <PopoverTrigger asChild>
        <button type="button" data-message-action-trigger aria-label="React" className="rounded p-1 transition-opacity hover:bg-accent opacity-0 pointer-events-none group-hover:opacity-100 group-hover:pointer-events-auto group-focus-within:opacity-100 group-focus-within:pointer-events-auto focus-visible:opacity-100 focus-visible:pointer-events-auto data-[state=open]:opacity-100 data-[state=open]:pointer-events-auto">
          <SmilePlus className="h-4 w-4 text-muted-foreground" />
        </button>
      </PopoverTrigger>
      <PopoverContent align={align} side="top" collisionPadding={8} aria-label="Choose reaction" className="w-[min(22rem,calc(100vw-1rem))] max-h-[var(--radix-popover-content-available-height)] overflow-auto rounded-xl p-1.5">
        <div className="grid grid-cols-7 items-center gap-0.5">
          {QUICK_REACTIONS.map(button)}
          <button type="button" aria-label="More reactions" aria-expanded={more} onClick={() => setMore(m => !m)}
            className="grid h-11 w-full min-w-0 place-items-center rounded-lg bg-muted text-muted-foreground hover:bg-accent focus-visible:outline focus-visible:outline-2"><Plus className="h-4 w-4" /></button>
        </div>
        {more && <div className="mt-1 grid max-h-48 grid-cols-7 gap-0.5 overflow-y-auto border-t border-border pt-1">{MORE_REACTIONS.map(button)}</div>}
      </PopoverContent>
    </Popover>
  );
}
