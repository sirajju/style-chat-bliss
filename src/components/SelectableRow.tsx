import { useEffect, useRef, useState, type PointerEvent, type ReactNode } from "react";
import { Check, Reply } from "lucide-react";
import type { Message } from "@/pages/Index";
import { SWIPE_REPLY_DISTANCE, swipeDistance, swipeIntent, swipeOffset, type SwipeDirection } from "@/lib/swipe-reply";

type Gesture = {
  pointer: number;
  x: number;
  y: number;
  swipe: boolean;
  direction: SwipeDirection | null;
  surfaceLeft: number;
  surfaceRight: number;
};
type Feedback = { offset: number; armed: boolean; x: number };

const inertControl = "a, input, textarea, select, audio, video[controls], [role=slider], [contenteditable=true], [data-message-action-trigger]";
const swipeSurface = "[data-reply-swipe-area], [data-reply-swipe-tap]";

export function SelectableRow({ message, selecting, selected, toggle, grouped, children, onSwipeReply }: {
  message: Message;
  selecting: boolean;
  selected: boolean;
  toggle: (id: string) => void;
  grouped: boolean;
  children: ReactNode;
  onSwipeReply?: (id: string) => void;
}) {
  const hold = useRef<number>();
  const gesture = useRef<Gesture | null>(null);
  const suppress = useRef(false);
  const abortOtherTouch = useRef<(() => void) | null>(null);
  const [feedback, setFeedback] = useState<Feedback | null>(null);
  const [settling, setSettling] = useState(false);
  const enabled = !selecting && !!onSwipeReply && !message.id.startsWith("local-") && !message.deleted && !message.system && !message.e2eeError && !message.attachment?.viewOnce;
  const cancelHold = () => window.clearTimeout(hold.current);
  const clearGesture = () => {
    cancelHold();
    gesture.current = null;
    abortOtherTouch.current?.();
    abortOtherTouch.current = null;
  };
  useEffect(() => () => {
    window.clearTimeout(hold.current);
    abortOtherTouch.current?.();
  }, []);
  useEffect(() => {
    if (!settling) return;
    const timer = window.setTimeout(() => setSettling(false), 180);
    return () => window.clearTimeout(timer);
  }, [settling]);
  // Selection or conversation permissions can change during an incoming update.
  useEffect(() => {
    if (!enabled) {
      clearGesture();
      setFeedback(null);
      setSettling(false);
    }
    // Keep the gesture itself in refs, not as an effect dependency.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [enabled]);

  const finish = (event: PointerEvent<HTMLDivElement>, commit: boolean) => {
    const g = gesture.current;
    if (!g || g.pointer !== event.pointerId) return;
    const distance = g.direction ? swipeDistance(g.direction, event.clientX-g.x, event.clientY-g.y) : 0;
    const claimed = g.direction !== null;
    clearGesture();
    setFeedback(null);
    if (claimed) {
      setSettling(true);
      // A swipe starting on a photo/document must never also activate its tap.
      suppress.current = true;
      if (commit) event.preventDefault();
      if (commit && enabled && distance >= SWIPE_REPLY_DISTANCE) onSwipeReply?.(message.id);
    }
  };

  return (
    <div data-message={message.id}
      data-swipe-reply={enabled || undefined}
      data-swipe-active={feedback ? true : undefined}
      data-swipe-armed={feedback?.armed || undefined}
      className={`bliss-message-row relative -mx-3 px-3 py-1 transition-colors sm:-mx-6 sm:px-6 ${grouped ? "" : "mt-2"} ${selected ? "bg-emerald-500/20 dark:bg-emerald-400/25" : ""}`}
      onPointerDown={e => {
        const target = e.target;
        if (!(target instanceof Element) || !e.currentTarget.contains(target)) return;
        if (!e.isPrimary) return;
        clearGesture();
        suppress.current = false;
        setSettling(false);
        setFeedback(null);
        if (selecting || e.pointerType === "mouse" || target.closest(inertControl)) return;
        const tapSurface = target.closest("[data-reply-swipe-tap]");
        if (target.closest("button, [role=button]") && !tapSurface && !message.attachment?.viewOnce) return;
        const surface = target.closest(swipeSurface);
        const bounds = e.currentTarget.getBoundingClientRect();
        const bubble = target.closest("[data-reply-bubble]")?.getBoundingClientRect() ?? surface?.getBoundingClientRect() ?? bounds;
        gesture.current = {
          pointer: e.pointerId, x: e.clientX, y: e.clientY,
          // Preserve OS navigation at the edges and native media gestures.
          swipe: enabled && e.pointerType === "touch" && !!surface &&
            e.clientX >= 18 && e.clientX <= window.innerWidth - 18,
          direction: null, surfaceLeft: bubble.left-bounds.left, surfaceRight: bubble.right-bounds.left,
        };
        // A second finger anywhere cancels the primary gesture (e.g. pinch zoom).
        const secondary = (event: globalThis.PointerEvent) => {
          if (event.pointerId === e.pointerId || event.pointerType !== "touch") return;
          if (gesture.current?.direction) suppress.current = true;
          clearGesture();
          setFeedback(null);
        };
        window.addEventListener("pointerdown", secondary, true);
        abortOtherTouch.current = () => window.removeEventListener("pointerdown", secondary, true);
        hold.current = window.setTimeout(() => {
          if (!gesture.current || gesture.current.direction !== null) return;
          suppress.current = true;
          clearGesture();
          window.getSelection()?.removeAllRanges();
          toggle(message.id);
        }, 480);
      }}
      onPointerMove={e => {
        const g = gesture.current;
        if (!g || e.pointerId !== g.pointer) return;
        const dx = e.clientX-g.x, dy = e.clientY-g.y;
        if (Math.hypot(dx,dy) > 10) cancelHold();
        if (!g.swipe) return;
        if (g.direction === null) {
          const intent = swipeIntent(dx,dy);
          if (intent === "pending") return;
          if (intent === "cancel") { clearGesture(); return; }
          g.direction = intent;
          suppress.current = true;
          window.getSelection()?.removeAllRanges();
        }
        const distance = swipeDistance(g.direction,dx,dy);
        const offset = swipeOffset(g.direction,distance);
        const cueX = g.direction > 0 ? g.surfaceLeft-2 : g.surfaceRight-32;
        setFeedback({offset,armed:distance>=SWIPE_REPLY_DISTANCE,x:Math.max(2,Math.min(e.currentTarget.clientWidth-34,cueX))});
      }}
      onPointerUp={e => finish(e, true)}
      onPointerCancel={e => finish(e, false)}
      onLostPointerCapture={e => finish(e, false)}
      onPointerLeave={e => { if (gesture.current?.direction === null) finish(e, false); }}
      onContextMenu={e => { if (e.target instanceof Node && e.currentTarget.contains(e.target) && (suppress.current || selecting)) e.preventDefault(); }}
      onClickCapture={e => {
        // Don't swallow a later keyboard activation.
        if (suppress.current && e.detail !== 0 && e.target instanceof Node && e.currentTarget.contains(e.target)) { e.preventDefault(); e.stopPropagation(); suppress.current = false; }
      }}>
      {feedback && <span aria-hidden="true" data-swipe-reply-cue
        className={`pointer-events-none absolute top-1/2 grid h-8 w-8 -translate-y-1/2 place-items-center rounded-full border shadow-sm ${feedback.armed ? "border-[var(--bliss-chat-selected-marker)] bg-[var(--bliss-chat-selected-marker)] text-white dark:text-slate-950" : "border-border bg-card text-muted-foreground"}`}
        style={{left:feedback.x,opacity:Math.min(1,Math.abs(feedback.offset)/22)}}>
        <Reply className="h-4 w-4" />
      </span>}
      <div className={selecting ? "pointer-events-none select-none pl-8" : undefined}
        data-swipe-reply-content
        data-swipe-settling={settling || undefined}
        style={feedback ? {transform:`translateX(${feedback.offset}px)`} : undefined}
        onTransitionEnd={() => setSettling(false)}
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
