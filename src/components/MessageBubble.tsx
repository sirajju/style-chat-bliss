
import { Message } from "@/pages/Index";
import MessageMenu from "./MessageMenu";

interface MessageBubbleProps {
  message: Message;
  onEdit: (messageId: string, newText: string) => void;
  onDelete: (messageId: string) => void;
  onCopy: (text: string) => void;
  onReply: (messageId: string) => void;
  onForward: (messageId: string) => void;
  onPin: (messageId: string) => void;
  onShare: (messageId: string) => void;
  onBookmark: (messageId: string) => void;
  onReport: (messageId: string) => void;
  onInfo: (messageId: string) => void;
  onDownload: (messageId: string) => void;
}

export function MessageBubble({ 
  message, 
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
  onDownload 
}: MessageBubbleProps) {
  return (
    <div className={`flex group ${message.isOwn ? 'justify-end' : 'justify-start'} w-full`}>
      <div className="flex items-start space-x-2 max-w-[90%] sm:max-w-[80%] min-w-0">
        {message.isOwn && (
          <MessageMenu
            messageId={message.id}
            messageText={message.text}
            isOwn={message.isOwn}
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
        )}
        
        <div
          className={`px-4 py-2 rounded-lg min-w-0 break-words ${
            message.isOwn
              ? 'bg-emerald-500 text-white dark:bg-emerald-600'
              : 'bg-card border border-border text-foreground dark:bg-card dark:border-border'
          }`}
        >
          <p className="text-sm whitespace-pre-wrap break-words [overflow-wrap:anywhere]">
            {message.text}
          </p>
          <div className={`flex items-center gap-1 mt-1 ${
            message.isOwn ? 'justify-end' : 'justify-start'
          }`}>
            <span className={`text-xs flex-shrink-0 ${
              message.isOwn ? 'text-emerald-100' : 'text-muted-foreground'
            }`}>
              {message.timestamp}
            </span>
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
        
        {!message.isOwn && (
          <MessageMenu
            messageId={message.id}
            messageText={message.text}
            isOwn={message.isOwn}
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
        )}
      </div>
    </div>
  );
}
