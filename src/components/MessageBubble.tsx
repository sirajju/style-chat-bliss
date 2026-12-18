
import { DeleteScope, Message } from "@/pages/Index";
import { Ban, Bookmark, Pin, FileText, Download } from "lucide-react";
import MessageMenu from "./MessageMenu";

interface MessageBubbleProps {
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
}

export function MessageBubble({ 
  message, grouped,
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
  onDownload, onPreview, onRestore, contactName
}: MessageBubbleProps) {
  const now = Date.now() / 1000;
  const canDeleteForEveryone = message.isOwn && !message.deleted && (message.sentAt === undefined || now - message.sentAt < 60 * 3600);
  const menu = (
    <MessageMenu
      messageId={message.id}
      messageText={message.text}
      isOwn={message.isOwn}
      deleted={message.deleted}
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
    />
  );
  if (message.deleted) {
    const label = message.isOwn ? "You deleted this message"
      : message.removedByAdmin ? "This message was removed by an admin"
      : `${message.author || contactName || "The sender"} deleted this message`;
    const until = message.isOwn && !message.removedByAdmin ? message.restorableUntil : undefined;
    return (
      <div className={`flex group ${message.isOwn ? 'justify-end' : 'justify-start'} w-full`}>
        <div className="flex items-start space-x-2 max-w-[90%] sm:max-w-[80%] min-w-0">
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
    <div className={`flex group ${message.isOwn ? 'justify-end' : 'justify-start'} w-full`}>
      <div className="flex items-start space-x-2 max-w-[90%] sm:max-w-[80%] min-w-0">
        {message.isOwn && menu}
        
        <div
          className={`px-3.5 py-2.5 rounded-2xl shadow-sm min-w-0 break-words ${
            message.isOwn
              ? 'bg-teal-700 text-white dark:bg-teal-800 ' + (grouped ? '' : 'rounded-br-md')
              : 'bg-card border border-border text-foreground dark:bg-card dark:border-border ' + (grouped ? '' : 'rounded-bl-md')
          }`}
        >
          {!message.isOwn && message.author && <p className="text-xs font-semibold text-emerald-700 dark:text-emerald-300 break-all mb-1">{message.author}</p>}
          {message.replyTo && <div className={`mb-2 rounded-lg border-l-[3px] px-2.5 py-1.5 ${message.isOwn ? "border-white/70 bg-white/15" : "border-emerald-500 bg-emerald-50 dark:bg-emerald-950/30"}`}><p className={`text-xs font-semibold ${message.isOwn ? "text-white" : "text-emerald-600 dark:text-emerald-400"}`}>{message.replyTo.sender}</p><p className="line-clamp-2 text-xs opacity-90">{message.replyTo.text}</p></div>}
          {message.attachment ? <div className="space-y-2"><button type="button" onClick={()=>onDownload(message.id)} className="flex w-full min-w-0 items-center gap-3 rounded-xl border border-current/20 p-2 text-left focus-visible:outline focus-visible:outline-2"><FileText className="h-6 w-6 shrink-0"/><span className="min-w-0 flex-1"><span className="block break-all text-sm font-medium">{message.attachment.name}</span><span className="block text-xs opacity-80">{message.attachment.size>=1048576?(message.attachment.size/1048576).toFixed(1)+" MiB":Math.ceil(message.attachment.size/1024)+" KiB"}</span></span><Download className="h-4 w-4 shrink-0" aria-label="Download"/></button>{onPreview && message.attachment.size <= 2 * 1024 * 1024 && /\.(png|jpe?g|ogg|opus|m4a|webm|mp4)$/i.test(message.attachment.name) && <button type="button" onClick={()=>onPreview(message.id)} className="text-xs font-medium underline underline-offset-4 focus-visible:outline focus-visible:outline-2">{/\.(png|jpe?g)$/i.test(message.attachment.name) ? "Preview image" : "Play media"}</button>}</div> : <p className="text-sm whitespace-pre-wrap break-words [overflow-wrap:anywhere]">
            {message.text}
          </p>}
          <div className={`flex items-center gap-1 mt-1 ${
            message.isOwn ? 'justify-end' : 'justify-start'
          }`}>
            <span className={`text-xs flex-shrink-0 ${
              message.isOwn ? 'text-emerald-100' : 'text-muted-foreground'
            }`}>
              {message.restored && "restored · "}{message.edited && "edited · "}{message.timestamp}
            </span>
            {message.pinned && <Pin className="h-3 w-3" aria-label="Pinned"/>}{message.bookmarked && <Bookmark className="h-3 w-3" aria-label="Bookmarked"/>}
            {message.isOwn && (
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
            )}
          </div>
        </div>
        
        {!message.isOwn && menu}
      </div>
    </div>
  );
}
