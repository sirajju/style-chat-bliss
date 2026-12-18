
import { useLayoutEffect, useRef, useState } from "react";
import { ArrowDown, MessageCircle } from "lucide-react";
import { Button } from "@/components/ui/button";
import { DeleteScope, Message } from "@/pages/Index";
import { MessageBubble } from "./MessageBubble";

interface MessagesAreaProps {
  onLoadEarlier?: () => Promise<void>;
  messages: Message[];
  onEditMessage: (messageId: string, newText: string) => void;
  onDeleteMessage: (messageId: string, scope: DeleteScope) => void;
  onRestoreMessage: (messageId: string) => void;
  contactName?: string;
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
  onLoadEarlier,
  onEditMessage, 
  onDeleteMessage, onRestoreMessage, contactName,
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
  const [loadingEarlier, setLoadingEarlier] = useState(false);
  const anchor = useRef<{ element: HTMLElement; offset: number } | null>(null);
  const jump = () => {
    const view = viewport.current;
    if (view) view.scrollTop = view.scrollHeight;
    nearBottom.current = true;
    setShowLatest(false);
  };
  const updatePosition = () => {
    const view = viewport.current;
    if (!view) return;
    nearBottom.current = view.scrollHeight - view.scrollTop - view.clientHeight < 96;
    setShowLatest(!nearBottom.current);
  };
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

  const lastId = messages.at(-1)?.id;
  useLayoutEffect(() => {
    if (nearBottom.current || messages.at(-1)?.isOwn) jump();
  }, [lastId]);

  useLayoutEffect(() => {
    if (loadingEarlier || !anchor.current) return;
    const { element, offset } = anchor.current;
    anchor.current = null;
    if (element.isConnected && viewport.current && !nearBottom.current) {
      viewport.current.scrollTop += element.offsetTop - offset;
      updatePosition();
    }
  }, [loadingEarlier, messages]);

  return (
    <div className="relative flex-1 min-h-0 min-w-0">
      <div ref={viewport} onScroll={updatePosition}
        className="h-full [overflow-anchor:none] overscroll-contain overflow-y-auto px-3 sm:px-6 py-5 bg-gradient-to-br from-background via-muted/5 to-accent/5">
        <div className="max-w-4xl mx-auto">
      {onLoadEarlier && (
        <div className="flex justify-center">
          <Button variant="outline" size="sm" className="rounded-full" disabled={loadingEarlier} onClick={loadEarlier}>
            {loadingEarlier ? "Loading…" : "Load earlier messages"}
          </Button>
        </div>
      )}
      {!messages.length && <div className="text-center py-16 text-muted-foreground"><MessageCircle className="mx-auto mb-3 h-9 w-9 text-emerald-500"/><p className="font-medium">Start a conversation</p><p className="text-sm mt-1">Send your first message below.</p></div>}
      {messages.map((message, index) => (
        <div data-message={message.id} key={message.id} className={index > 0 && messages[index-1].isOwn === message.isOwn ? "mt-1.5" : "mt-4"}>
        <MessageBubble
          grouped={index > 0 && messages[index-1].isOwn === message.isOwn}
          message={message}
          onEdit={onEditMessage}
          onDelete={onDeleteMessage}
          onRestore={onRestoreMessage}
          contactName={contactName}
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
