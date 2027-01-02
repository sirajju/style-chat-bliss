
import { useCallback, useEffect, useRef, useState, type MouseEvent, type RefObject } from "react";
import { Forward, Gift, Sparkles } from "lucide-react";
import { effectInfo, parseFx, type SendEffect } from "@/lib/message-fx";
import { autoPlay, effectPlayed, giftOpened, markEffectPlayed, markGiftOpened, playEffect } from "@/lib/send-effects";
import { isLocalMessage } from "@/lib/outbox";
import { DeleteScope, Message } from "@/pages/Index";
import { Ban } from "lucide-react";
import { CardBubble } from "./CardBubble";
import { EventBubble, StatusQuote, StatusReaction } from "./N58Cards";
import type { RsvpSummary } from "@/lib/cards";
import { attachmentCaption, canDeleteMessageForEveryone, hasLink, linkify, mediaKind, tileSize } from "@/lib/media";
import { FormattedText } from "./FormattedText";
import { plainText } from "@/lib/format";
import { MediaTile } from "./media/MediaTile";
import { MessageMetadata } from "./MessageMetadata";
import { AudioPlayer } from "./media/AudioPlayer";
import { DocumentCard } from "./media/DocumentCard";
import { LinkPreviewCard } from "./media/LinkPreviewCard";
import MessageMenu from "./MessageMenu";
import { reminderEligible } from "@/lib/reminders";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { GifTile, StickerImage } from "./media/GifTile";
import { ViewOnceBubble } from "./media/ViewOnce";
import { isShortEmojiMessage } from "@/lib/emoji/packs";
import { PackedEmojiText } from "./emoji/PackedEmoji";
import { ReactionPicker, ReactionPills } from "./reactions/Reactions";

interface MessageBubbleProps {
  onSelectMessage: (id: string) => void;
  message: Message;
  grouped?: boolean;
  onEdit: (messageId: string, newText: string) => void;
  onDelete: (messageId: string, scope: DeleteScope) => void;
  onRestore?: (messageId: string) => void;
  contactName?: string;
  onCopy: (text: string) => void;
  onReply: (messageId: string) => void;
  onJumpToReply?: (messageId: string) => void;
  onForward: (messageId: string) => void;
  onPin: (messageId: string) => void;
  onShare: (messageId: string) => void;
  onBookmark: (messageId: string) => void;
  onRemind?: (messageId: string, origin: HTMLElement | null) => void;
  onReport: (messageId: string) => void;
  onInfo: (messageId: string) => void;
  onDownload: (messageId: string) => void;
  onPreview?: (messageId: string) => void;
  /** Set when media can be loaded from the server (not in the preview demo). */
  chatId?: string;
  /** Group messages from others: show the author's photo, or keep its space in a run. */
  authorSlot?: "avatar" | "space";
  onReact?: (messageId: string, emoji: string) => void;
  favouriteReaction?: string;
  quickReactionEnabled?: boolean;
  onSaveSticker?: (messageId: string) => void;
  onAuthor?: (userId: string) => void;
  /** Event cards: RSVP counts and the viewer's answer. */
  rsvp?: RsvpSummary;
}

/** Formatted text with the time and ticks at the bottom right, WhatsApp
 * style: an invisible copy of the metadata ends the last line, so the real one,
 * pinned to the corner, shares that line when it fits and gets its own when not. */
const firstEmoji = (text: string) => text.match(/\p{Extended_Pictographic}(?:\uFE0F|\u200D\p{Extended_Pictographic})*/u)?.[0];

/** Plays a message's effect the first time it is on screen on this device. */
function useAutoEffect(ref: RefObject<HTMLElement>, message: Message, effect: SendEffect | undefined, ready: boolean) {
  useEffect(() => {
    const el = ref.current;
    if (!el || !effect || !ready || message.deleted || effectPlayed(message.id)) return;
    let seen = false;
    const fire = () => { if (seen && document.visibilityState === "visible") { autoPlay(message.id, effect, firstEmoji(message.text)); cleanup(); } };
    const io = new IntersectionObserver(entries => { seen = entries.some(e => e.isIntersecting); fire(); }, { threshold: 0.5 });
    io.observe(el);
    document.addEventListener("visibilitychange", fire);
    const cleanup = () => { io.disconnect(); document.removeEventListener("visibilitychange", fire); };
    return cleanup;
  }, [ref, message.id, message.text, message.deleted, effect, ready]);
}

function MessageText({ message }: { message: Message }) {
  const textStyle = message.e2eeError ? "italic opacity-75" : undefined;
  const fx = message.e2eeError ? undefined : parseFx(message.fx);
  const effect = effectInfo(fx?.e);
  const body = useRef<HTMLDivElement>(null);
  // A gift from someone else stays wrapped until it is tapped open on this device.
  const [wrapped, setWrapped] = useState(() => !!fx?.g && !message.isOwn && !giftOpened(message.id));
  const [unwrapping, setUnwrapping] = useState(false);
  useAutoEffect(body, message, fx?.e, !wrapped);
  const unwrap = () => {
    if (unwrapping) return;
    setUnwrapping(true);
    window.setTimeout(() => {
      markGiftOpened(message.id);
      // Opening is the gift's moment: always play its effect (or the popper) now,
      // and count it as played so it doesn't run a second time on screen.
      markEffectPlayed(message.id);
      playEffect(fx?.e || "popper", firstEmoji(message.text));
      setWrapped(false);
      setUnwrapping(false);
    }, 650);
  };
  if (wrapped) return (
    <div data-message-body className="chat-text relative">
      <button type="button" onClick={unwrap} aria-label="Gift message. Tap to unwrap"
        className="bliss-gift group/gift flex w-56 max-w-full flex-col items-center gap-1.5 rounded-xl px-3 pb-6 pt-3 text-center focus-visible:outline focus-visible:outline-2">
        <span aria-hidden="true" className={`bliss-gift-box text-6xl leading-none ${unwrapping ? "bliss-gift-opening" : ""}`}>🎁</span>
        <span className="text-sm font-semibold">{unwrapping ? "Unwrapping…" : "You got a gift!"}</span>
        <span className="text-xs opacity-75">Tap to unwrap</span>
      </button>
      <MessageMetadata message={message} className="absolute bottom-0 right-0 whitespace-nowrap" />
    </div>
  );
  return (
    <div ref={body} data-message-body data-emoji-only={isShortEmojiMessage(message.text) || undefined} data-text-style={fx?.s}
      className={`chat-text relative break-words [overflow-wrap:anywhere] ${fx?.g ? "bliss-gift-revealed" : ""}`}>
      {fx?.g && <p className="mb-1 flex items-center gap-1 text-[11px] font-semibold uppercase tracking-wide opacity-70"><Gift className="h-3 w-3" aria-hidden="true" />{message.isOwn ? "Sent as a gift" : "Gift"}</p>}
      <FormattedText text={message.text} className={[textStyle, fx?.s && `fx-text fx-${fx.s}`].filter(Boolean).join(" ") || undefined} tail={<>
        {effect && <button type="button" onClick={() => playEffect(effect.id, firstEmoji(message.text))} aria-label={`Play ${effect.label} effect again`} title={`Play ${effect.label} again`}
          className="relative z-[1] ml-1.5 inline-grid h-5 w-5 translate-y-0.5 place-items-center rounded-full align-baseline text-[11px] opacity-80 transition hover:scale-110 hover:opacity-100 focus-visible:outline focus-visible:outline-2"><Sparkles className="h-3 w-3 text-amber-500" aria-hidden="true" /></button>}
        <MessageMetadata message={message} spacer className="ml-2" />
      </>} />
      <MessageMetadata message={message} className="absolute bottom-0 right-0 whitespace-nowrap" />
    </div>
  );
}

export function MessageBubble({ 
  message, grouped, onSelectMessage,
  onEdit, 
  onDelete, 
  onCopy, 
  onReply, onJumpToReply,
  onForward, 
  onPin, 
  onShare, 
  onBookmark, onRemind,
  onReport, 
  onInfo, 
  onDownload, onPreview, onRestore, contactName, chatId, authorSlot, onReact, favouriteReaction, quickReactionEnabled, onSaveSticker, onAuthor, rsvp
}: MessageBubbleProps) {
  const now = Date.now() / 1000;
  const canDeleteForEveryone = canDeleteMessageForEveryone(message, now);
  const kind = message.attachment && chatId ? mediaKind(message.attachment) : "document";
  const caption = attachmentCaption(message);
  const visual = !!message.attachment && (kind === "image" || kind === "video");
  const sticker = !!chatId && message.attachment?.kind === "sticker";
  const gif = !!chatId && message.attachment?.kind === "gif";
  const mediaOverlay = !!chatId && !message.attachment?.viewOnce && !sticker && (visual || gif);
  const compactAttachment = !!message.attachment && !sticker;
  const local = isLocalMessage(message.id);
  const react = onReact && !message.deleted && !local ? <ReactionPicker favourite={favouriteReaction} reactions={message.reactions} onReact={emoji => onReact(message.id, emoji)} align={message.isOwn ? "end" : "start"} /> : null;
  // Right-click (or the context-menu key) opens this message's actions at the
  // pointer. Touch long-press keeps selecting the message instead, and a text
  // selection keeps the browser menu so it can still be copied.
  const [menuAt, setMenuAt] = useState<{ x: number; y: number } | null>(null);
  const clearMenuAt = useCallback(() => setMenuAt(null), []);
  const onContextMenu = (e: MouseEvent<HTMLDivElement>) => {
    if ((e.nativeEvent as PointerEvent).pointerType === "touch") return;
    const target = e.target as Element;
    if (target.closest?.("a[href], input, textarea, audio, video, [contenteditable=true], [role=menu]")) return;
    const sel = window.getSelection();
    if (sel && !sel.isCollapsed && sel.anchorNode && e.currentTarget.contains(sel.anchorNode)) return;
    e.preventDefault();
    if (e.clientX || e.clientY) setMenuAt({ x: e.clientX, y: e.clientY });
    else { const r = e.currentTarget.querySelector("[data-reply-bubble]")?.getBoundingClientRect(); if (r) setMenuAt({ x: r.left + 16, y: r.top + 16 }); }
  };
  const menu = local ? null : (
    <MessageMenu onSelectMessage={onSelectMessage}
      messageId={message.id}
      messageText={message.text}
      isOwn={message.isOwn}
      deleted={message.deleted}
      bookmarked={message.bookmarked}
      card={!!message.card}
      canDeleteForEveryone={canDeleteForEveryone}
      onEdit={onEdit}
      onDelete={onDelete}
      onCopy={onCopy}
      onReply={onReply}
      onForward={onForward}
      onPin={onPin}
      onShare={onShare}
      onBookmark={onBookmark}
      onRemind={reminderEligible(message) ? onRemind : undefined}
      onReport={onReport}
      onInfo={onInfo}
      onDownload={onDownload}
      onSaveSticker={sticker && !message.isOwn ? onSaveSticker : undefined}
      openAt={menuAt}
      onOpenAtHandled={clearMenuAt}
    />
  );
  const authorColumn = authorSlot && (
    <div className="w-7 shrink-0 self-start">
      {authorSlot === "avatar" && (
        <button type="button" disabled={!onAuthor || !message.authorId} onClick={() => message.authorId && onAuthor?.(message.authorId)}
          aria-label={`${message.author || "Sender"}: contact info`} className="rounded-full focus-visible:outline focus-visible:outline-2 disabled:cursor-default">
          <Avatar className="h-7 w-7">
            <AvatarImage src={message.authorAvatar} alt="" />
            <AvatarFallback name={message.author} className="text-[10px]">{(message.author || "?").split(/\s+/).map(w => Array.from(w)[0]).slice(0, 2).join("").toUpperCase()}</AvatarFallback>
          </Avatar>
        </button>
      )}
    </div>
  );
  if (message.deleted) {
    const label = message.isOwn ? "You deleted this message"
      : message.removedByAdmin ? "This message was removed by an admin"
      : `${message.author || contactName || "The sender"} deleted this message`;
    const until = message.isOwn && !message.removedByAdmin ? message.restorableUntil : undefined;
    return (
      <div tabIndex={-1} onContextMenu={onContextMenu} className={`flex group outline-none ${message.isOwn ? 'justify-end' : 'justify-start'} w-full`}>
        <div className="flex items-start space-x-2 max-w-[96%] sm:max-w-[80%] min-w-0">
          {authorColumn}
          {message.isOwn && menu}
          <div className={`px-4 py-2 rounded-[22px] border border-dashed min-w-0 text-muted-foreground ${message.isOwn ? 'border-teal-600/40 bg-teal-50/70 dark:bg-teal-950/30' : 'border-border bg-card/70'}`}>
            <div data-message-body className="text-sm italic leading-relaxed [overflow-wrap:anywhere]">
              {until && until > now && onRestore ? <>
                <span data-message-content><Ban className="mr-1 inline h-3.5 w-3.5 align-text-bottom" aria-hidden="true" />{label}</span>{" "}
                <span className="inline-flex max-w-full flex-wrap items-baseline gap-1.5 not-italic">
                  <button data-message-detail type="button" onClick={() => onRestore(message.id)} className="inline-flex max-w-full text-xs font-semibold text-teal-700 dark:text-teal-300 underline-offset-4 hover:underline focus-visible:outline focus-visible:outline-2">
                    Restore · {Math.max(1, Math.ceil((until - now) / 3600))}h left
                  </button>
                  <MessageMetadata message={message} muted showFlags={false} showStatus={false} />
                </span>
              </> : <span className="inline-flex max-w-full items-end gap-1.5">
                <span data-message-content className="min-w-0"><Ban className="mr-1 inline h-3.5 w-3.5 align-text-bottom" aria-hidden="true" />{label}</span>
                <MessageMetadata message={message} muted showFlags={false} showStatus={false} className="shrink-0 not-italic" />
              </span>}
            </div>
          </div>
          {!message.isOwn && menu}
        </div>
      </div>
    );
  }
  return (
    <div tabIndex={-1} onContextMenu={onContextMenu} className={`flex group outline-none ${message.isOwn ? 'justify-end' : 'justify-start'} w-full`}>
      <div className="flex items-start space-x-2 max-w-[96%] sm:max-w-[80%] min-w-0">
        {authorColumn}
        {message.isOwn && <>{menu}{react}</>}
        <div className="flex min-w-0 flex-col">
        <div
          data-reply-bubble
          data-quick-reaction-message={quickReactionEnabled ? message.id : undefined}
          data-reply-swipe-area={!message.attachment || sticker || undefined}
          style={caption && visual && message.attachment ? { maxWidth: "min(100%, " + (tileSize(message.attachment).width + 10) + "px)" } : undefined}
          className={sticker ? 'min-w-0' : `${mediaOverlay ? 'p-1' : compactAttachment ? 'p-1.5' : 'px-4 py-2'} rounded-[22px] min-w-0 break-words ${
            message.isOwn
              ? 'bliss-own-bubble ' + (grouped ? '' : 'rounded-br-[7px]')
              : 'bg-card border border-border text-foreground dark:bg-card dark:border-border ' + (grouped ? '' : 'rounded-bl-[7px]')
          }`}
        >
          {!message.isOwn && message.author && authorSlot !== "space" && (onAuthor && message.authorId
            ? <button type="button" onClick={() => onAuthor(message.authorId!)} className="mb-1 block break-all text-left text-xs font-semibold text-emerald-700 hover:underline focus-visible:outline focus-visible:outline-2 dark:text-emerald-300">{message.author}</button>
            : <p className="text-xs font-semibold text-emerald-700 dark:text-emerald-300 break-all mb-1">{message.author}</p>)}
          {message.forwarded && !message.deleted && !sticker && <p data-forwarded className={`mb-1 flex items-center gap-1 text-xs italic opacity-70 ${mediaOverlay ? "px-1.5 pt-0.5" : ""}`}><Forward className="h-3 w-3" aria-hidden="true" />Forwarded</p>}
          {message.replyTo && <button type="button" data-reply-jump aria-label="Jump to replied message" onClick={e => { e.stopPropagation(); onJumpToReply?.(message.replyTo!.id); }} className={`block w-full text-left focus-visible:outline focus-visible:outline-2 hover:brightness-95 mb-2 rounded-lg border-l-[3px] px-2.5 py-1.5 ${message.isOwn ? "border-[var(--bliss-own-border)] bliss-own-inset" : "border-emerald-500 bg-emerald-50 dark:bg-emerald-950/30"}`}><p className={`text-xs font-semibold ${message.isOwn ? "bliss-own-muted" : "text-emerald-600 dark:text-emerald-400"}`}>{message.replyTo.sender}</p><p className="chat-quote line-clamp-2 opacity-90"><PackedEmojiText text={plainText(message.replyTo.text)} /></p></button>}
          {message.attachment ? (
            message.attachment.viewOnce ? <ViewOnceBubble message={message} />
            : sticker && chatId ? <StickerImage chatId={chatId} messageId={message.id} attachment={message.attachment} metadata={{ message }} />
            : gif && chatId ? <GifTile chatId={chatId} messageId={message.id} attachment={message.attachment} metadata={{ message }} />
            : visual && chatId ? <div className="relative"><MediaTile chatId={chatId} messageId={message.id} attachment={message.attachment} onOpen={id => onPreview?.(id)} metadata={{ message }} />{message.attachment.hd && <span data-hd-badge className="pointer-events-none absolute left-2 top-2 rounded bg-black/55 px-1.5 py-0.5 text-[10px] font-bold tracking-wide text-white">HD</span>}</div>
            : kind === "audio" && chatId ? <AudioPlayer chatId={chatId} messageId={message.id} attachment={message.attachment} isOwn={message.isOwn} message={message} />
            : <DocumentCard attachment={message.attachment} isOwn={message.isOwn} message={message} onDownload={() => onDownload(message.id)} />
          ) : <>
            {message.card?.type === "status" ? <StatusQuote card={message.card} own={message.isOwn} />
              : message.card?.type === "event" ? <EventBubble card={message.card} own={message.isOwn} message={message} chatId={chatId} rsvp={rsvp} />
              : message.card && message.card.type !== "rsvp" && <CardBubble card={message.card} own={message.isOwn} message={message.text ? undefined : message} />}
            {chatId && !message.encrypted && !message.card && hasLink(message.text) && <LinkPreviewCard chatId={chatId} messageId={message.id} isOwn={message.isOwn} />}
            {message.card?.type === "status" && message.card.emoji && !message.text.trim() ? <StatusReaction card={message.card} message={message} />
              : (!message.card || message.text || message.card.type === "status" || message.card.type === "rsvp") && <MessageText message={message} />}
          </>}
          {caption && <p data-attachment-caption dir="auto" className="chat-text px-2 pb-1 pt-1.5 whitespace-pre-wrap [overflow-wrap:anywhere]">
            {linkify(caption).map((part, i) => part.href
              ? <a key={i} href={part.href} target="_blank" rel="noopener noreferrer nofollow" className="underline underline-offset-2 break-all">{part.text}</a>
              : <PackedEmojiText key={i} text={part.text} />)}
          </p>}
        </div>
        <ReactionPills reactions={message.reactions} isOwn={message.isOwn} onReact={onReact ? emoji => onReact(message.id, emoji) : undefined} />
        </div>
        {!message.isOwn && <>{react}{menu}</>}
      </div>
    </div>
  );
}

