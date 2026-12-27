import type { OutgoingMessage } from "@/lib/outgoing";
import { OutgoingRow } from "./OutgoingRow";

import { useEffect, useLayoutEffect, useRef, useState, useMemo, useCallback, Fragment } from "react";
import { SelectableRow } from "./SelectableRow";
import { Phone, Video, ArrowDown, Lock, MessageCircle, ShieldAlert, Timer } from "lucide-react";
import { Button } from "@/components/ui/button";
import { DeleteScope, Message } from "@/pages/Index";
import { attachmentCaption, isVisual } from "@/lib/media";
import { AlbumBubble } from "./media/AlbumBubble";
import { ChatWallpaper } from "./appearance/ChatWallpaper";
import { MessageBubble } from "./MessageBubble";
import { ChatLoadFeedback } from "./ChatLoadFeedback";
import { canShowEmpty, readyLoad, type LoadState } from "@/lib/chat-load-state";
import { chatDateLabel, intersectingDay, localDay, messageDay } from "@/lib/chat-date";
import { useDoubleTapReaction } from "@/hooks/use-double-tap-reaction";
import { quickReactEligible } from "@/lib/quick-reaction";
import { chatScrollPosition } from "@/lib/chat-scroll";
import { blissNoteKind } from "@/lib/bliss-notes";
import { BlissNote } from "./BlissNote";
import { RSVP_LABELS, aggregateRsvps } from "@/lib/cards";
import { REVEAL_MESSAGE } from "@/lib/message-sync";

/** Long local histories render their newest rows first and grow upward from local data. */
const RENDER_STEP = 150;

interface MessagesAreaProps {
  selection: Set<string> | null;
  toggle: (id: string) => void;
  onLoadEarlier?: () => Promise<void>;
  messages: Message[];
  outgoing?: OutgoingMessage[];
  onDismissOutgoing?: (id: string) => void;
  onRetryOutgoing?: (id: string) => void;
  onCancelOutgoing?: (id: string) => void;
  onJumpToReply?: (id: string) => void;
  loadState?: LoadState;
  onRetry?: () => void;
  onEditMessage: (messageId: string, newText: string) => void;
  onDeleteMessage: (messageId: string, scope: DeleteScope) => void;
  onRestoreMessage: (messageId: string) => void;
  contactName?: string;
  chatId?: string;
  onCopyMessage: (text: string) => void;
  onReplyMessage: (messageId: string) => void;
  onSwipeReply?: (messageId: string) => void;
  onForwardMessage: (messageId: string) => void;
  onPinMessage: (messageId: string) => void;
  onShareMessage: (messageId: string) => void;
  onBookmarkMessage: (messageId: string) => void;
  onRemindMessage?: (messageId: string, origin: HTMLElement | null) => void;
  onReportMessage: (messageId: string) => void;
  onMessageInfo: (messageId: string) => void;
  onDownloadMessage: (messageId: string) => void;
  onReactMessage?: (messageId: string, emoji: string) => void;
  onQuickReact?: (messageId: string) => void;
  favouriteReaction?: string;
  onSaveSticker?: (messageId: string) => void;
  /** Groups: opens the author's Contact info. */
  onAuthor?: (userId: string) => void;
  onPreviewMessage?: (messageId: string) => void;
  /** Show the end-to-end encryption banner. */
  encrypted?: boolean;
  self?: boolean;
  onSecurityNotice?: () => void;
  /** The read-only Bliss chat: its notes render as cards, some with actions. */
  official?: boolean;
  onDecideRequest?: (userId: string, approve: boolean) => Promise<boolean>;
  onRecoverySetup?: () => void;
}

export function MessagesArea({
  selection, toggle, encrypted = false, self = false,
  onSecurityNotice, official = false, onDecideRequest, onRecoverySetup,
  messages, outgoing = [], onDismissOutgoing, onRetryOutgoing, onCancelOutgoing, onJumpToReply,
  loadState = readyLoad, onRetry = () => {},
  onLoadEarlier,
  onEditMessage, 
  onDeleteMessage, onRestoreMessage, contactName, chatId,
  onCopyMessage, 
  onReplyMessage, onSwipeReply,
  onForwardMessage, 
  onPinMessage, 
  onShareMessage, 
  onBookmarkMessage, onRemindMessage,
  onReportMessage, 
  onMessageInfo, 
  onDownloadMessage, onPreviewMessage, onReactMessage, onQuickReact, favouriteReaction, onSaveSticker, onAuthor 
}: MessagesAreaProps) {
  const viewport = useRef<HTMLDivElement>(null);
  const {cancel: cancelDoubleTap, handlers: doubleTapHandlers} = useDoubleTapReaction(onQuickReact);
  const nearBottom = useRef(true);
  const atEnd = useRef(true);
  const latestLane = useRef<HTMLDivElement>(null);
  const [showLatest, setShowLatest] = useState(false);
  const [loadingEarlier, setLoadingEarlier] = useState(false);
  const [calendarDay, setCalendarDay] = useState(() => localDay(new Date()));
  const [floatingDay, setFloatingDay] = useState<string | null>(null);
  const [dateVisible, setDateVisible] = useState(false);
  const dayRows = useRef<HTMLElement[]>([]);
  const dateTimer = useRef<number>();
  const scrollFrame = useRef<number>();
  const scrolling = useRef(false);
  const [rendered, setRendered] = useState(RENDER_STEP);
  const shown = useMemo(() => messages.length > rendered ? messages.slice(-rendered) : messages, [messages, rendered]);
  const hiddenEarlier = messages.length - shown.length;
  // Re-label Today/Yesterday on local midnight even if the conversation stays open.
  useEffect(() => {
    const tick = () => setCalendarDay(localDay(new Date()));
    const timer = window.setInterval(tick, 60_000);
    window.addEventListener("focus", tick);
    return () => { window.clearInterval(timer); window.removeEventListener("focus", tick); };
  }, []);
  const readIntersectingDay = useCallback(() => {
    const view = viewport.current;
    if (!view) return;
    const bounds = view.getBoundingClientRect();
    setFloatingDay(intersectingDay(dayRows.current.length, i => {
      const element = dayRows.current[i];
      const r = element.getBoundingClientRect();
      return { day: element.dataset.messageDay!, top: r.top, bottom: r.bottom };
    }, bounds.top, bounds.bottom));
  }, []);
  const scrollDate = useCallback(() => {
    scrolling.current = true;
    if (scrollFrame.current === undefined) scrollFrame.current = window.requestAnimationFrame(() => {
      scrollFrame.current = undefined;
      readIntersectingDay();
      setDateVisible(true);
    });
    window.clearTimeout(dateTimer.current);
    dateTimer.current = window.setTimeout(() => {
      scrolling.current = false;
      setDateVisible(false);
    }, 1800);
  }, [readIntersectingDay]);
  useEffect(() => () => {
    window.clearTimeout(dateTimer.current);
    if (scrollFrame.current !== undefined) window.cancelAnimationFrame(scrollFrame.current);
  }, []);
  const anchor = useRef<{ element: HTMLElement; offset: number } | null>(null);
  const returnJumpFocus = useCallback(() => {
    // The temporary action disappears at the end. Return keyboard focus to
    // scrollable history, not the composer (which would summon a mobile IME).
    if (latestLane.current?.contains(document.activeElement)) viewport.current?.focus({ preventScroll: true });
  }, []);
  const jump = useCallback(() => {
    returnJumpFocus();
    const view = viewport.current;
    if (view) view.scrollTop = view.scrollHeight;
    nearBottom.current = true;
    atEnd.current = true;
    setShowLatest(false);
  }, [returnJumpFocus]);
  const syncPosition = useCallback(() => {
    const view = viewport.current;
    if (!view) return;
    const position = chatScrollPosition(view.scrollHeight, view.scrollTop, view.clientHeight, latestLane.current?.getBoundingClientRect().height);
    nearBottom.current = position.nearBottom;
    atEnd.current = position.atEnd;
    if (!position.showLatest) returnJumpFocus();
    setShowLatest(position.showLatest);
  }, [returnJumpFocus]);
  const growUpward = useCallback(() => {
    const view = viewport.current;
    if (!view || !hiddenEarlier || anchor.current || view.scrollTop > view.clientHeight) return;
    const element = view.querySelector<HTMLElement>("[data-message]");
    if (element) anchor.current = { element, offset: element.offsetTop };
    setRendered(count => count + RENDER_STEP);
  }, [hiddenEarlier]);
  const updatePosition = useCallback(() => {
    cancelDoubleTap();
    syncPosition();
    scrollDate();
    growUpward();
  }, [syncPosition, scrollDate, cancelDoubleTap, growUpward]);
  // A jump to an older message (reply, reminder, starred) renders far enough back to reach it.
  useEffect(() => {
    const reveal = (event: Event) => {
      const id = (event as CustomEvent<{ id?: string }>).detail?.id;
      const index = id ? messages.findIndex(m => m.id === id) : -1;
      if (index >= 0 && index < hiddenEarlier) setRendered(messages.length - index + 20);
    };
    window.addEventListener(REVEAL_MESSAGE, reveal);
    return () => window.removeEventListener(REVEAL_MESSAGE, reveal);
  }, [messages, hiddenEarlier]);
  const loadEarlier = async () => {
    if (!onLoadEarlier || loadingEarlier) return;
    const element = viewport.current?.querySelector<HTMLElement>("[data-message]");
    if (element) anchor.current = { element, offset: element.offsetTop };
    setLoadingEarlier(true);
    try {
      await onLoadEarlier();
    } finally {
      setLoadingEarlier(false);
    }
  };

  // Photos and videos one sender sends within a minute form an album (view once media never joins one).
  const selecting = selection !== null;
  const rows = useMemo(() => {
    const out: Message[][] = [];
    for (const m of shown) {
      const row = out.at(-1), prev = row?.at(-1);
      if (!selecting && row && prev && chatId && isVisual(m) && isVisual(prev) && !attachmentCaption(m) && !attachmentCaption(prev) && !m.replyTo && !prev.replyTo && prev.isOwn === m.isOwn && prev.author === m.author && messageDay(m.sentAt) === messageDay(prev.sentAt)
        && Math.abs((m.sentAt ?? 0) - (prev.sentAt ?? 0)) <= 60) row.push(m);
      else out.push([m]);
    }
    return out;
  }, [shown, chatId, selecting]);

  useLayoutEffect(() => {
    const view = viewport.current;
    if (!view) return;
    dayRows.current = Array.from(view.querySelectorAll<HTMLElement>("[data-message-day]"));
    if (scrolling.current) readIntersectingDay();
    const observer = typeof ResizeObserver !== "undefined" ? new ResizeObserver(() => {
      // Composer/viewport resizing and decoded media can change the available
      // room without a scroll event. Follow only a reader already at the end;
      // otherwise keep their offset and refresh the control's visibility.
      if (atEnd.current) jump();
      else syncPosition();
      if (scrolling.current) readIntersectingDay();
    }) : null;
    observer?.observe(view);
    const content = view.querySelector("[data-message-list]");
    if (content) observer?.observe(content);
    return () => observer?.disconnect();
  }, [rows, readIntersectingDay, jump, syncPosition]);
  // Event RSVPs: the latest answer per person per event wins.
  const rsvps = useMemo(() => aggregateRsvps(messages), [messages]);
  const lastId = outgoing.at(-1)?.id ?? messages.at(-1)?.id;
  const showStale = loadState.hasSnapshot && loadState.failed;
  useLayoutEffect(() => {
    if (nearBottom.current || outgoing.length || messages.at(-1)?.isOwn) jump();
    // Only a changed last row triggers new-message follow. A receipt/reaction
    // refresh must not jump a reader away from older history.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [lastId, jump]);
  // The retry notice occupies its own lane, so it stays reachable without
  // covering messages or moving a reader who has scrolled into older history.
  useLayoutEffect(() => {
    if (nearBottom.current) jump();
  }, [showStale, jump]);

  useLayoutEffect(() => {
    if (loadingEarlier || !anchor.current) return;
    const { element, offset } = anchor.current;
    anchor.current = null;
    if (element.isConnected && viewport.current && !nearBottom.current) {
      viewport.current.scrollTop += element.offsetTop - offset;
      updatePosition();
    }
  }, [loadingEarlier, messages, rendered, updatePosition]);

  return (
    <div className="relative flex flex-1 min-h-0 min-w-0 flex-col">
      <ChatWallpaper chatId={chatId} />
      {showStale && <div className="relative shrink-0 px-3 sm:px-6"><ChatLoadFeedback state={loadState} kind="history" onRetry={onRetry} compact /></div>}
      <div className="relative flex min-h-0 flex-1 flex-col">
      <div className="relative flex min-h-0 flex-1 flex-col">
      <div ref={viewport} onScroll={updatePosition} {...doubleTapHandlers} data-chat-history-viewport tabIndex={0} role="region" aria-label="Message history"
        className="relative min-h-0 flex-1 [overflow-anchor:none] overscroll-contain overflow-y-auto px-3 sm:px-6 py-5 focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-ring">
        <div data-message-list className="max-w-4xl mx-auto">
      {!showStale && <ChatLoadFeedback state={loadState} kind="history" onRetry={onRetry}/>}
      {onLoadEarlier && (
        <div className="flex justify-center">
          <Button variant="outline" size="sm" className="rounded-full" disabled={loadingEarlier} onClick={loadEarlier}>
            {loadingEarlier ? "Loading…" : "Load earlier messages"}
          </Button>
        </div>
      )}
      {encrypted && (
        <div className="mb-3 flex justify-center">
          <p className="max-w-md rounded-lg border border-amber-200/70 bg-amber-50/95 px-3 py-1.5 text-center text-xs leading-relaxed text-amber-900 shadow-sm dark:border-border/60 dark:bg-card/90 dark:text-muted-foreground">
            <Lock className="mr-1 inline h-3 w-3 -translate-y-px align-middle" aria-hidden="true" />
            {self ? "Saved messages are end-to-end encrypted for your own devices." : "Messages are end-to-end encrypted. No one outside this chat, not even Bliss, can read them."}
          </p>
        </div>
      )}
      {!messages.length && !outgoing.length && canShowEmpty(loadState) && <div className="text-center py-16 text-muted-foreground"><MessageCircle className="mx-auto mb-3 h-9 w-9 text-emerald-500"/><p className="font-medium">{self ? "Your private space" : "Start a conversation"}</p><p className="text-sm mt-1">{self ? "Save notes, links and files to your linked devices." : "Send your first message below."}</p></div>}
      {rows.map((row, index) => {
        const message = row[0];
        const previous = index > 0 ? rows[index-1].at(-1)! : undefined;
        const day = messageDay(message.sentAt);
        const newDay = !!day && day !== messageDay(previous?.sentAt);
        const grouped = !!previous && !newDay && !previous.system && previous.isOwn === message.isOwn && previous.author === message.author && !previous.deleted === !message.deleted;
        const authorSlot = message.author !== undefined && !message.isOwn ? (grouped ? "space" : "avatar") : undefined;
        const props = { message, grouped, selecting: !!selection, selected: !!selection?.has(message.id), toggle };
        const wrap = (content: React.ReactNode) => <Fragment key={message.id}>
          {newDay && <div data-chat-date-separator={day} className="my-3 flex justify-center"><time dateTime={day!} className="rounded-full border border-border bg-card px-3 py-1 text-xs font-semibold text-foreground shadow-sm">{chatDateLabel(day!)}</time></div>}
          <div data-message-day={day ?? undefined} className="flow-root">{content}</div>
        </Fragment>;
        if (message.system?.startsWith("call:")) {
          const Icon = message.text.startsWith("video") ? Video : Phone;
          const missed = message.text.endsWith("missed");
          return wrap(<SelectableRow key={message.id} {...props}>
            <div className="flex justify-center">
              <div className="flex flex-wrap items-center justify-center gap-2 rounded-xl border bg-card px-3 py-2 text-xs shadow-sm">
                <Icon size={16} className={missed && !message.isOwn ? "text-destructive" : "text-primary"}/>
                <span className="font-medium">{message.isOwn ? "Outgoing" : "Incoming"} {message.isOwn && missed ? message.text.replace("missed", "unanswered") : message.text}</span>
                <time className="text-muted-foreground">{message.timestamp}</time>
              </div>
            </div>
          </SelectableRow>);
        }
        const note = official ? blissNoteKind(message.system) : null;
        if (note && message.system) return wrap(<BlissNote key={message.id} id={message.id} text={message.text} timestamp={message.timestamp} kind={note} system={message.system} onDecide={onDecideRequest} onRecoverySetup={onRecoverySetup} />);
        if (message.system) return wrap(<div key={message.id} data-message={message.id} className="mt-4 flex justify-center"><p className="max-w-[85%] rounded-lg border border-border/60 bg-white/90 px-3 py-1.5 text-center text-xs leading-relaxed text-muted-foreground shadow-sm backdrop-blur-sm dark:bg-card/90">{message.system.startsWith("disappearing") && <Timer className="mr-1 inline h-3.5 w-3.5 -translate-y-px align-middle" aria-hidden="true" />}{message.system.startsWith("security:") && <ShieldAlert className="mr-1 inline h-3.5 w-3.5 -translate-y-px align-middle" aria-hidden="true" />}{message.system.startsWith("security:") && onSecurityNotice ? <button type="button" onClick={onSecurityNotice} className="underline-offset-2 hover:underline focus-visible:outline-none focus-visible:underline">{message.text}</button> : message.text}</p></div>);
        if (message.card?.type === "rsvp" && !message.deleted) {
          const event = messages.find(m => m.id === (message.card as { event: string }).event);
          const who = message.isOwn ? "You" : message.author || contactName || "Someone";
          return wrap(<div key={message.id} data-message={message.id} data-rsvp-line className="mt-2 flex justify-center">
            <p className="max-w-[85%] rounded-lg border border-border/60 bg-white/90 px-3 py-1 text-center text-xs text-muted-foreground shadow-sm backdrop-blur-sm dark:bg-card/90">
              <span className="font-medium text-foreground">{who}: {RSVP_LABELS[message.card.answer]}</span>
              {event?.card?.type === "event" && <span> · 📅 {event.card.title}</span>}
            </p>
          </div>);
        }
        if (row.length > 1 && chatId) return wrap(<div key={message.id} className={grouped ? "mt-1.5" : "mt-4"}><AlbumBubble chatId={chatId} messages={row} onOpen={id => onPreviewMessage?.(id)} /></div>);
        return wrap(
        <SelectableRow key={message.id} {...props} onSwipeReply={onSwipeReply}>
        <MessageBubble onSelectMessage={toggle}
          grouped={grouped}
          authorSlot={authorSlot}
          chatId={chatId}
          message={message}
          onEdit={onEditMessage}
          onDelete={onDeleteMessage}
          onRestore={onRestoreMessage}
          contactName={contactName}
          onCopy={onCopyMessage}
          onReply={onReplyMessage}
          onJumpToReply={onJumpToReply}
          onForward={onForwardMessage}
          onPin={onPinMessage}
          onShare={onShareMessage}
          onBookmark={onBookmarkMessage}
          onRemind={onRemindMessage}
          onReport={onReportMessage}
          onInfo={onMessageInfo}
          onDownload={onDownloadMessage}
          onPreview={onPreviewMessage}
          onReact={onReactMessage}
          favouriteReaction={favouriteReaction}
          quickReactionEnabled={!!onQuickReact && !selection && quickReactEligible(message)}
          onSaveSticker={onSaveSticker}
          onAuthor={onAuthor}
          rsvp={message.card?.type === "event" ? rsvps.get(message.id) : undefined}
        /></SelectableRow>);
      })}
      {outgoing.map(m => <OutgoingRow key={m.id} message={m} onDismiss={onDismissOutgoing} onRetry={onRetryOutgoing} onCancel={onCancelOutgoing} />)}
      </div></div>
      {dateVisible && floatingDay && <div data-floating-chat-date={floatingDay} key={calendarDay} className="pointer-events-none absolute inset-x-0 top-2 z-10 flex justify-center" aria-hidden="true">
        <span className="rounded-full border border-border bg-card px-3 py-1 text-xs font-semibold text-foreground shadow-md">{chatDateLabel(floatingDay)}</span>
      </div>}
      </div>
      {showLatest && <div ref={latestLane} data-chat-latest-lane className="relative flex shrink-0 justify-end bg-transparent px-3 py-1 sm:px-6">
        <Button type="button" variant="outline" aria-label="Jump to latest message" onClick={jump}
          className="h-11 w-fit max-w-full flex-none shrink-0 self-end rounded-full px-3 border-border bg-card shadow-sm text-[var(--bliss-selected-text)] hover:bg-[var(--bliss-selected)] hover:text-[var(--bliss-selected-text)]">
          <ArrowDown className="h-5 w-5" aria-hidden="true"/>Latest messages
        </Button>
      </div>}
      </div>
    </div>
  );
}
