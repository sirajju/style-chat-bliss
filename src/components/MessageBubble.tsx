
import { DeleteScope, Message } from "@/pages/Index";
import { Ban, Pin, Star } from "lucide-react";
import { CardBubble } from "./CardBubble";
import { canDeleteMessageForEveryone, hasLink, linkify, mediaKind } from "@/lib/media";
import { MediaTile } from "./media/MediaTile";
import { AudioPlayer } from "./media/AudioPlayer";
import { DocumentCard } from "./media/DocumentCard";
import { LinkPreviewCard } from "./media/LinkPreviewCard";
import MessageMenu from "./MessageMenu";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { GifTile, StickerImage } from "./media/GifTile";
import { ViewOnceBubble } from "./media/ViewOnce";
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
  const visual = !!message.attachment && (kind === "image" || kind === "video");
  const sticker = !!chatId && message.attachment?.kind === "sticker";
  const gif = !!chatId && message.attachment?.kind === "gif";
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
        <div className="flex items-start space-x-2 max-w-[90%] sm:max-w-[80%] min-w-0">
          {authorColumn}
          {message.isOwn && menu}
          <div className={`px-3.5 py-2 rounded-2xl border border-dashed min-w-0 text-muted-foreground ${message.isOwn ? 'border-teal-600/40 bg-teal-50/70 dark:bg-teal-950/30' : 'border-border bg-card/70'}`}>
            <p className="flex items-center gap-1.5 text-sm italic"><Ban className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />{label}</p>
            <div className="mt-1 flex items-center justify-end gap-2">
              {until && until > now && onRestore && (
                <button type="button" onClick={() => onRestore(message.id)} className="text-xs font-semibold text-teal-700 dark:text-teal-300 underline-offset-4 hover:underline focus-visible:outline focus-visible:outline-2">
                  Restore · {Math.max(1, Math.ceil((until - now) / 3600))}h left
                </button>
              )}
              <span className="text-xs">{message.timestamp}</span>
            </div>
          </div>
          {!message.isOwn && menu}
        </div>
      </div>
    );
  }
  return (
    <div tabIndex={-1} className={`flex group outline-none ${message.isOwn ? 'justify-end' : 'justify-start'} w-full`}>
      <div className="flex items-start space-x-2 max-w-[90%] sm:max-w-[80%] min-w-0">
        {authorColumn}
        {message.isOwn && <>{menu}{react}</>}
        <div className="flex min-w-0 flex-col">
        <div
          className={sticker ? 'min-w-0' : `${visual ? 'p-1.5' : 'px-3.5 py-2.5'} rounded-2xl min-w-0 break-words ${
            message.isOwn
              ? 'bg-teal-700 text-white dark:bg-teal-800 ' + (grouped ? '' : 'rounded-br-md')
              : 'bg-card border border-border text-foreground dark:bg-card dark:border-border ' + (grouped ? '' : 'rounded-bl-md')
          }`}
        >
          {!message.isOwn && message.author && authorSlot !== "space" && (onAuthor && message.authorId
            ? <button type="button" onClick={() => onAuthor(message.authorId!)} className="mb-1 block break-all text-left text-xs font-semibold text-emerald-700 hover:underline focus-visible:outline focus-visible:outline-2 dark:text-emerald-300">{message.author}</button>
            : <p className="text-xs font-semibold text-emerald-700 dark:text-emerald-300 break-all mb-1">{message.author}</p>)}
          {message.replyTo && <div className={`mb-2 rounded-lg border-l-[3px] px-2.5 py-1.5 ${message.isOwn ? "border-white/70 bg-white/15" : "border-emerald-500 bg-emerald-50 dark:bg-emerald-950/30"}`}><p className={`text-xs font-semibold ${message.isOwn ? "text-white" : "text-emerald-600 dark:text-emerald-400"}`}>{message.replyTo.sender}</p><p className="line-clamp-2 text-xs opacity-90">{message.replyTo.text}</p></div>}
          {message.attachment ? (
            message.attachment.viewOnce ? <ViewOnceBubble message={message} chatId={chatId} />
            : sticker && chatId ? <StickerImage chatId={chatId} messageId={message.id} attachment={message.attachment} />
            : gif && chatId ? <GifTile chatId={chatId} messageId={message.id} attachment={message.attachment} />
            : visual && chatId ? <MediaTile chatId={chatId} messageId={message.id} attachment={message.attachment} onOpen={id => onPreview?.(id)} />
            : kind === "audio" && chatId ? <AudioPlayer chatId={chatId} messageId={message.id} attachment={message.attachment} isOwn={message.isOwn} />
            : <DocumentCard attachment={message.attachment} isOwn={message.isOwn} onDownload={() => onDownload(message.id)} />
          ) : <>
            {message.card && <CardBubble card={message.card} own={message.isOwn} />}
            {chatId && !message.encrypted && !message.card && hasLink(message.text) && <LinkPreviewCard chatId={chatId} messageId={message.id} isOwn={message.isOwn} />}
            {(!message.card || message.text) && <p className={`chat-text whitespace-pre-wrap break-words [overflow-wrap:anywhere] ${message.e2eeError ? "italic opacity-75" : ""}`}>
              {linkify(message.text).map((part, i) => part.href
                ? <a key={i} href={part.href} target="_blank" rel="noopener noreferrer nofollow" className="underline underline-offset-2 break-all">{part.text}</a>
                : <span key={i}>{part.text}</span>)}
            </p>}
          </>}
          <div className={`flex items-center gap-1 mt-1 ${sticker ? 'w-fit rounded-full bg-black/75 px-2 py-0.5 text-white ' + (message.isOwn ? 'ml-auto' : '') : visual ? 'px-1.5 pb-1' : ''} ${
            message.isOwn ? 'justify-end' : 'justify-start'
          }`}>
            <span className={`text-[13px] tabular-nums flex-shrink-0 ${
              sticker ? 'text-white' : message.isOwn ? 'text-emerald-100' : 'text-muted-foreground'
            }`}>
              {message.restored && "restored · "}{message.edited && "edited · "}{message.timestamp}
            </span>
            {message.pinned && <Pin className="h-3 w-3" aria-label="Pinned"/>}{message.bookmarked && <Star className="h-3 w-3 fill-current" aria-label="Starred"/>}
            <MessageStatus message={message} />
          </div>
        </div>
        <ReactionPills reactions={message.reactions} isOwn={message.isOwn} onReact={onReact ? emoji => onReact(message.id, emoji) : undefined} />
        </div>
        {!message.isOwn && <>{react}{menu}</>}
      </div>
    </div>
  );
}

/** Sent / delivered / read ticks for the sender's own messages. */
export function MessageStatus({ message }: { message: Message }) {
  if (!message.isOwn) return null;
  return (
              <div className="flex flex-shrink-0">
                {message.status === 'sent' && (
                  <svg className="w-3 h-3 text-emerald-200" fill="currentColor" viewBox="0 0 24 24">
                    <path d="M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"/>
                  </svg>
                )}
                {message.status === 'delivered' && (
                  <svg className="w-3 h-3 text-emerald-200" fill="currentColor" viewBox="0 0 24 24">
                    <path d="M18 7l-1.41-1.41-6.34 6.34 1.41 1.41L18 7zm4.24-1.41L11.66 16.17 7.48 12l-1.41 1.41L11.66 19l12-12-1.42-1.41zM.41 13.41L6 19l1.41-1.41L1.83 12 .41 13.41z"/>
                  </svg>
                )}
                {message.status === 'read' && (
                  <svg className="w-3 h-3 text-blue-300" fill="currentColor" viewBox="0 0 24 24">
                    <path d="M18 7l-1.41-1.41-6.34 6.34 1.41 1.41L18 7zm4.24-1.41L11.66 16.17 7.48 12l-1.41 1.41L11.66 19l12-12-1.42-1.41zM.41 13.41L6 19l1.41-1.41L1.83 12 .41 13.41z"/>
                  </svg>
                )}
              </div>
  );
}
