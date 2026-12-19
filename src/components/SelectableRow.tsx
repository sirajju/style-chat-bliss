import { useEffect, useRef, type ReactNode } from "react";
import { Check } from "lucide-react";
import type { Message } from "@/pages/Index";

export function SelectableRow({ message, selecting, selected, toggle, grouped, children }: {
  message: Message;
  selecting: boolean;
  selected: boolean;
  toggle: (id: string) => void;
  grouped: boolean;
  children: ReactNode;
}) {
  const hold = useRef<number>();
  const origin = useRef([0, 0]);
  const suppress = useRef(false);
  const cancel = () => window.clearTimeout(hold.current);
  useEffect(() => cancel, []);
  return (
    <div data-message={message.id}
      className={`bliss-message-row relative -mx-3 px-3 py-1 transition-colors sm:-mx-6 sm:px-6 ${grouped ? "" : "mt-2"} ${selected ? "bg-emerald-500/20 dark:bg-emerald-400/25" : ""}`}
      onPointerDown={e => {
        suppress.current = false;
        if (selecting || e.pointerType === "mouse" || !e.isPrimary || (e.target as Element).closest("a,input,audio,video")) return;
        origin.current = [e.clientX, e.clientY];
        hold.current = window.setTimeout(() => {
          suppress.current = true;
          window.getSelection()?.removeAllRanges();
          toggle(message.id);
        }, 480);
      }}
      onPointerMove={e => {
        if (Math.hypot(e.clientX - origin.current[0], e.clientY - origin.current[1]) > 10) cancel();
      }}
      onPointerUp={cancel} onPointerCancel={cancel} onPointerLeave={cancel}
      onContextMenu={e => { if (suppress.current || selecting) e.preventDefault(); }}
      onClickCapture={e => {
        if (suppress.current) { e.preventDefault(); e.stopPropagation(); suppress.current = false; }
      }}>
      <div className={selecting ? "pointer-events-none select-none pl-8" : undefined}
        ref={el => { if (el) el.inert = selecting; }}>
        {children}
      </div>
      {selecting && (
        <button type="button" aria-pressed={selected}
          aria-label={"Select message " + (message.text || message.attachment?.name || message.timestamp)}
          className="absolute inset-0 z-10 flex items-center pl-3 sm:pl-6 hover:bg-emerald-500/10 focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-primary"
          onClick={() => toggle(message.id)}>
          <span className={`grid h-5 w-5 place-items-center rounded-full border-2 ${selected ? "border-emerald-600 bg-emerald-600 text-white" : "border-muted-foreground bg-background"}`}>
            {selected && <Check size={14} strokeWidth={3}/>}
          </span>
        </button>
      )}
    </div>
  );
}
