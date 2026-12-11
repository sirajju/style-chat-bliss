
import { useLayoutEffect, useRef, useState } from "react";
import { ArrowDown, MessageCircle } from "lucide-react";
import { Button } from "@/components/ui/button";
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
  onPreviewMessage?: (messageId: string) => void;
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
  onDownloadMessage, onPreviewMessage 
}: MessagesAreaProps) {
  const viewport = useRef<HTMLDivElement>(null);
  const nearBottom = useRef(true);
  const [showLatest, setShowLatest] = useState(false);
  const jump = () => { const v = viewport.current; if (v) v.scrollTop = v.scrollHeight; nearBottom.current = true; setShowLatest(false); };
  const lastId = messages[messages.length - 1]?.id;
  useLayoutEffect(() => { if (nearBottom.current || messages[messages.length - 1]?.isOwn) jump(); }, [lastId]);
  return (
    <div className="relative flex-1 min-h-0 min-w-0"><div ref={viewport} onScroll={() => {const v=viewport.current; if(v){nearBottom.current=v.scrollHeight-v.scrollTop-v.clientHeight<96;setShowLatest(!nearBottom.current);}}} className="h-full overscroll-contain overflow-y-auto px-3 sm:px-6 py-5 bg-gradient-to-br from-background via-muted/5 to-accent/5"><div className="max-w-4xl mx-auto">
      {!messages.length && <div className="text-center py-16 text-muted-foreground"><MessageCircle className="mx-auto mb-3 h-9 w-9 text-emerald-500"/><p className="font-medium">Start a conversation</p><p className="text-sm mt-1">Send your first message below.</p></div>}
      {messages.map((message, index) => (
        <div key={message.id} className={index > 0 && messages[index-1].isOwn === message.isOwn ? "mt-1.5" : "mt-4"}>
        <MessageBubble
          grouped={index > 0 && messages[index-1].isOwn === message.isOwn}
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
          onPreview={onPreviewMessage}
        /></div>
      ))}
      </div></div>{showLatest && <Button size="icon" variant="outline" aria-label="Jump to latest message" onClick={jump} className="absolute bottom-4 right-5 rounded-full shadow-lg bg-background text-emerald-600"><ArrowDown className="h-4 w-4"/></Button>}
    </div>
  );
}
