
import { DeleteScope, Message } from "@/pages/Index";
import { Ban } from "lucide-react";
import { CardBubble } from "./CardBubble";
import { attachmentCaption, canDeleteMessageForEveryone, hasLink, linkify, mediaKind, tileSize } from "@/lib/media";
import { MediaTile } from "./media/MediaTile";
import { MessageMetadata } from "./MessageMetadata";
import { AudioPlayer } from "./media/AudioPlayer";
import { DocumentCard } from "./media/DocumentCard";
import { LinkPreviewCard } from "./media/LinkPreviewCard";
import MessageMenu from "./MessageMenu";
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
  onForward: (messageId: string) => void;
  onPin: (messageId: string) => void;
  onShare: (messageId: string) => void;
  onBookmark: (messageId: string) => void;
  onReport: (messageId: string) => void;
  onInfo: (messageId: string) => void;
  onDownload: (messageId: string) => void;
  onPreview?: (messageId: string) => void;
  /** Set when media can be loaded from the server (not in the preview demo). */
  chatId?: string;
  /** Group messages from others: show the author's photo, or keep its space in a run. */
  authorSlot?: "avatar" | "space";
  onReact?: (messageId: string, emoji: string) => void;
  onSaveSticker?: (messageId: string) => void;
  onAuthor?: (userId: string) => void;
}

/** Keep the last word and the metadata in one inline group. Long words can
 * wrap inside the group, but the time stays beside their final line. A URL
 * remains a single link and uses a nonbreaking separator instead. */
function MessageText({ message }: { message: Message }) {
  const parts = linkify(message.text);
  const last = parts.at(-1);
  const tail = !last?.href ? last?.text.match(/\S+\s*$/u)?.[0] : undefined;
  if (tail && last) {
    parts[parts.length - 1] = { text: last.text.slice(0, -tail.length) };
  }
  const textStyle = message.e2eeError ? "italic opacity-75" : undefined;
  return (
    <p data-message-body data-emoji-only={isShortEmojiMessage(message.text) || undefined} className="chat-text whitespace-pre-wrap break-words [overflow-wrap:anywhere]">
      <span data-message-content dir="auto" className={textStyle}>
        {parts.map((part, i) => part.href
          ? <a key={i} href={part.href} target="_blank" rel="noopener noreferrer nofollow" className="underline underline-offset-2 break-all">{part.text}</a>
          : <span key={i}><PackedEmojiText text={part.text} message /></span>)}
      </span>
      {tail ? <span className="inline-flex max-w-full items-end gap-1.5 align-baseline">
        <span data-message-content dir="auto" className={`min-w-0 [overflow-wrap:anywhere] ${textStyle || ""}`}><PackedEmojiText text={tail} message /></span>
        <MessageMetadata message={message} className="min-w-min shrink whitespace-normal" />
      </span> : <>{'\u00a0'}<MessageMetadata message={message} className="ml-0.5 whitespace-normal" /></>}
    </p>
  );
}

export function MessageBubble({ 
  message, grouped, onSelectMessage,
  onEdit, 
  onDelete, 
  onCopy, 
  onReply, 
  onForward, 
  onPin, 
  onShare, 
  onBookmark, 
  onReport, 
  onInfo, 
  onDownload, onPreview, onRestore, contactName, chatId, authorSlot, onReact, onSaveSticker, onAuthor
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
  const react = onReact && !message.deleted ? <ReactionPicker reactions={message.reactions} onReact={emoji => onReact(message.id, emoji)} align={message.isOwn ? "end" : "start"} /> : null;
  const menu = (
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
      onReport={onReport}
      onInfo={onInfo}
      onDownload={onDownload}
      onSaveSticker={sticker && !message.isOwn ? onSaveSticker : undefined}
    />
  );
  const authorColumn = authorSlot && (
    <div className="w-7 shrink-0 self-start">
      {authorSlot === "avatar" && (
        <button type="button" disabled={!onAuthor || !message.authorId} onClick={() => message.authorId && onAuthor?.(message.authorId)}
          aria-label={`${message.author || "Sender"}: contact info`} className="rounded-full focus-visible:outline focus-visible:outline-2 disabled:cursor-default">
          <Avatar className="h-7 w-7">
            <AvatarImage src={message.authorAvatar} alt="" />
            <AvatarFallback className="text-[10px]">{(message.author || "?").split(/\s+/).map(w => Array.from(w)[0]).slice(0, 2).join("").toUpperCase()}</AvatarFallback>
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
      <div tabIndex={-1} className={`flex group outline-none ${message.isOwn ? 'justify-end' : 'justify-start'} w-full`}>
        <div className="flex items-start space-x-2 max-w-[96%] sm:max-w-[80%] min-w-0">
          {authorColumn}
          {message.isOwn && menu}
          <div className={`px-3.5 py-2 rounded-2xl border border-dashed min-w-0 text-muted-foreground ${message.isOwn ? 'border-teal-600/40 bg-teal-50/70 dark:bg-teal-950/30' : 'border-border bg-card/70'}`}>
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
    <div tabIndex={-1} className={`flex group outline-none ${message.isOwn ? 'justify-end' : 'justify-start'} w-full`}>
      <div className="flex items-start space-x-2 max-w-[96%] sm:max-w-[80%] min-w-0">
        {authorColumn}
        {message.isOwn && <>{menu}{react}</>}
        <div className="flex min-w-0 flex-col">
        <div
          data-reply-bubble
          data-reply-swipe-area={!message.attachment || sticker || undefined}
          style={caption && visual && message.attachment ? { maxWidth: "min(100%, " + (tileSize(message.attachment).width + 10) + "px)" } : undefined}
          className={sticker ? 'min-w-0' : `${mediaOverlay ? 'p-1' : compactAttachment ? 'p-1.5' : 'px-3 py-2'} rounded-2xl min-w-0 break-words ${
            message.isOwn
              ? 'bliss-own-bubble ' + (grouped ? '' : 'rounded-br-md')
              : 'bg-card border border-border text-foreground dark:bg-card dark:border-border ' + (grouped ? '' : 'rounded-bl-md')
          }`}
        >
          {!message.isOwn && message.author && authorSlot !== "space" && (onAuthor && message.authorId
            ? <button type="button" onClick={() => onAuthor(message.authorId!)} className="mb-1 block break-all text-left text-xs font-semibold text-emerald-700 hover:underline focus-visible:outline focus-visible:outline-2 dark:text-emerald-300">{message.author}</button>
            : <p className="text-xs font-semibold text-emerald-700 dark:text-emerald-300 break-all mb-1">{message.author}</p>)}
          {message.replyTo && <div className={`mb-2 rounded-lg border-l-[3px] px-2.5 py-1.5 ${message.isOwn ? "border-[var(--bliss-own-border)] bliss-own-inset" : "border-emerald-500 bg-emerald-50 dark:bg-emerald-950/30"}`}><p className={`text-xs font-semibold ${message.isOwn ? "bliss-own-muted" : "text-emerald-600 dark:text-emerald-400"}`}>{message.replyTo.sender}</p><p className="line-clamp-2 text-xs opacity-90"><PackedEmojiText text={message.replyTo.text} /></p></div>}
          {message.attachment ? (
            message.attachment.viewOnce ? <ViewOnceBubble message={message} chatId={chatId} />
            : sticker && chatId ? <StickerImage chatId={chatId} messageId={message.id} attachment={message.attachment} metadata={{ message }} />
            : gif && chatId ? <GifTile chatId={chatId} messageId={message.id} attachment={message.attachment} metadata={{ message }} />
            : visual && chatId ? <MediaTile chatId={chatId} messageId={message.id} attachment={message.attachment} onOpen={id => onPreview?.(id)} metadata={{ message }} />
            : kind === "audio" && chatId ? <AudioPlayer chatId={chatId} messageId={message.id} attachment={message.attachment} isOwn={message.isOwn} message={message} />
            : <DocumentCard attachment={message.attachment} isOwn={message.isOwn} message={message} onDownload={() => onDownload(message.id)} />
          ) : <>
            {message.card && <CardBubble card={message.card} own={message.isOwn} message={message.text ? undefined : message} />}
            {chatId && !message.encrypted && !message.card && hasLink(message.text) && <LinkPreviewCard chatId={chatId} messageId={message.id} isOwn={message.isOwn} />}
            {(!message.card || message.text) && <MessageText message={message} />}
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

