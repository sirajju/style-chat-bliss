import { useEffect, useRef, useState } from "react";
import { Sparkles } from "lucide-react";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { SEND_EFFECTS, TEXT_STYLES, type MessageFx } from "@/lib/message-fx";
import { CANCEL_EFFECT_PREVIEW, playEffect } from "@/lib/send-effects";

/** Chooses a decorative text style and/or a send effect for the next message. */
export function MessageFxPicker({ value, onChange, onClosed, disabled }: { value?: MessageFx; onChange: (fx?: MessageFx) => void; onClosed?: () => void; disabled?: boolean }) {
  const [open, setOpen] = useState(false);
  const timer = useRef<number>();
  const cancelPreview = () => {
    window.clearTimeout(timer.current);
    window.dispatchEvent(new Event(CANCEL_EFFECT_PREVIEW));
  };
  useEffect(() => () => { window.clearTimeout(timer.current); window.dispatchEvent(new Event(CANCEL_EFFECT_PREVIEW)); }, []);
  const preview = (effect?: MessageFx["e"]) => {
    cancelPreview();
    if (effect) timer.current = window.setTimeout(() => playEffect(effect, effect === "emoji" ? "😂" : undefined, true), 180);
  };
  const set = (next: MessageFx) => onChange(next.s || next.e ? next : undefined);
  const tile = (on: boolean) => `flex min-w-0 flex-col items-center justify-center gap-1 rounded-xl border px-1 py-2 text-[11px] font-medium transition focus-visible:outline focus-visible:outline-2 ${on ? "border-emerald-500 bg-emerald-50 dark:border-emerald-400 dark:bg-emerald-400/10" : "border-transparent hover:bg-muted"}`;
  const active = !!(value?.s || value?.e);
  return (
    <Popover open={open} onOpenChange={next => { if (!next) cancelPreview(); setOpen(next); }}>
      <PopoverTrigger asChild>
        <button type="button" disabled={disabled} aria-label="Text style and effects" title="Text style and effects" data-emoji-keep-open
          className={`grid h-8 w-8 place-items-center rounded-full transition hover:bg-muted focus-visible:outline focus-visible:outline-2 disabled:opacity-50 ${active ? "text-amber-500" : "text-muted-foreground"}`}>
          <Sparkles className="h-[18px] w-[18px]" />
        </button>
      </PopoverTrigger>
      <PopoverContent side="top" align="end" collisionPadding={8} aria-label="Text style and effects"
        className="w-[min(22rem,calc(100vw-1rem))] max-h-[min(30rem,var(--radix-popover-content-available-height))] overflow-y-auto rounded-2xl p-3"
        onCloseAutoFocus={e => { e.preventDefault(); onClosed?.(); }}>
        <div className="mb-1.5 flex items-center justify-between">
          <h3 className="text-xs font-semibold uppercase tracking-wide text-muted-foreground">Text style</h3>
          {active && <button type="button" className="text-xs font-medium text-emerald-700 hover:underline dark:text-emerald-300" onClick={() => { onChange(undefined); cancelPreview(); }}>Clear</button>}
        </div>
        <div className="grid grid-cols-4 gap-1">
          {TEXT_STYLES.map(s => (
            <button key={s.id} type="button" aria-pressed={value?.s === s.id} className={tile(value?.s === s.id)}
              onClick={() => set({ ...value, s: value?.s === s.id ? undefined : s.id })}>
              <span data-fx-sample data-fx-selected={value?.s === s.id || undefined} className={`fx-text fx-${s.id} max-w-full truncate text-base leading-6`}><span data-message-content>Aa</span></span>
              <span className="max-w-full truncate text-muted-foreground">{s.label}</span>
            </button>
          ))}
        </div>
        <h3 className="mb-1.5 mt-3 text-xs font-semibold uppercase tracking-wide text-muted-foreground">Send effect</h3>
        <div className="grid grid-cols-4 gap-1">
          {SEND_EFFECTS.map(e => (
            <button key={e.id} type="button" aria-pressed={value?.e === e.id} className={tile(value?.e === e.id)}
              onClick={() => { const on = value?.e !== e.id; set({ ...value, e: on ? e.id : undefined }); preview(on ? e.id : undefined); }}>
              <span className="text-2xl leading-7" aria-hidden="true">{e.icon}</span>
              <span className="max-w-full truncate text-muted-foreground">{e.label}</span>
            </button>
          ))}
        </div>
        <p className="mt-3 text-[11px] leading-snug text-muted-foreground">Effects play once for everyone when the message arrives. Tap ✨ on a message to replay it. Format text with *bold*, _italic_, ~strike~ or `code`, or select text for the toolbar.</p>
      </PopoverContent>
    </Popover>
  );
}
