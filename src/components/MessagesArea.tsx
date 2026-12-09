
import { useEffect, useRef } from "react";
import { Message } from "@/pages/Index";
import { MessageBubble } from "./MessageBubble";

interface MessagesAreaProps {
  messages: Message[];
  onEditMessage: (messageId: string, newText: string) => void;
  onDeleteMessage: (messageId: string) => void;
  onCopyMessage: (text: string) => void;
  onReplyMessage: (messageId: string) => void;
  onForwardMessage: (messageId: string) => void;
  onPinMessage: (messageId: string) => void;
  onShareMessage: (messageId: string) => void;
  onBookmarkMessage: (messageId: string) => void;
  onReportMessage: (messageId: string) => void;
  onMessageInfo: (messageId: string) => void;
  onDownloadMessage: (messageId: string) => void;
}

export function MessagesArea({ 
  messages, 
  onEditMessage, 
  onDeleteMessage, 
  onCopyMessage, 
  onReplyMessage, 
  onForwardMessage, 
  onPinMessage, 
  onShareMessage, 
  onBookmarkMessage, 
  onReportMessage, 
  onMessageInfo, 
  onDownloadMessage 
}: MessagesAreaProps) {
  const end = useRef<HTMLDivElement>(null);
  useEffect(() => { const viewport = end.current?.parentElement; if (viewport) viewport.scrollTop = viewport.scrollHeight; }, [messages.length]);
  return (
    <div className="flex-1 min-h-0 overscroll-contain overflow-y-auto p-4 space-y-4 bg-gradient-to-br from-background via-muted/5 to-accent/5 min-w-0">
      {messages.map((message) => (
        <MessageBubble
          key={message.id}
          message={message}
          onEdit={onEditMessage}
          onDelete={onDeleteMessage}
          onCopy={onCopyMessage}
          onReply={onReplyMessage}
          onForward={onForwardMessage}
          onPin={onPinMessage}
          onShare={onShareMessage}
          onBookmark={onBookmarkMessage}
          onReport={onReportMessage}
          onInfo={onMessageInfo}
          onDownload={onDownloadMessage}
        />
      ))}
      <div ref={end}/>
    </div>
  );
}
