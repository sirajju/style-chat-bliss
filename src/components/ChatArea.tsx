
import { Chat, Message, ActivePanel } from "@/pages/Index";
import { EnhancedMessageInput } from "./EnhancedMessageInput";
import { OnboardingScreen } from "./OnboardingScreen";
import { ChatHeader } from "./ChatHeader";
import { MessagesArea } from "./MessagesArea";
import { EmptyChat } from "./EmptyChat";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { useToast } from "@/hooks/use-toast";

interface ChatAreaProps {
  selectedChat: Chat | null;
  messages: Message[];
  onSendMessage: (text: string) => void;
  onMessagesChange: (messages: Message[]) => void;
  chats: Chat[];
  onForward: (chatId: string, text: string) => void;
  onPanelChange: (panel: ActivePanel) => void;
}

export function ChatArea({ selectedChat, messages, onSendMessage, onPanelChange, onMessagesChange, chats, onForward }: ChatAreaProps) {
  const { toast } = useToast();

  const [reply, setReply] = useState<Message | null>(null);
  const [edit, setEdit] = useState<{id: string; text: string} | null>(null);
  const [forward, setForward] = useState<Message | null>(null);
  const [pinned, setPinned] = useState<string[]>([]);
  const [bookmarked, setBookmarked] = useState<string[]>([]);
  const find = (id: string) => messages.find(m => m.id === id);
  const handleEditMessage = (id: string, text: string) => { if (find(id)?.isOwn) setEdit({id, text}); };
  const handleDeleteMessage = (id: string) => { if (find(id)?.isOwn) onMessagesChange(messages.filter(m => m.id !== id)); };
  const handleCopyMessage = async (text: string) => {
    try { await navigator.clipboard.writeText(text); toast({title: "Copied"}); }
    catch { toast({title: "Clipboard unavailable", variant: "destructive"}); }
  };
  const handleReplyMessage = (id: string) => setReply(find(id) || null);
  const handleForwardMessage = (id: string) => setForward(find(id) || null);
  const handlePinMessage = (id: string) => setPinned(prev => prev.includes(id) ? prev.filter(x => x !== id) : [...prev, id]);
  const handleBookmarkMessage = (id: string) => {
    setBookmarked(prev => prev.includes(id) ? prev.filter(x => x !== id) : [...prev, id]);
    toast({title: bookmarked.includes(id) ? "Bookmark removed" : "Bookmarked locally"});
  };
  const handleShareMessage = async (id: string) => {
    const m = find(id); if (!m) return;
    if (navigator.share) { try { await navigator.share({text: m.text}); } catch { /* cancelled or unavailable */ } }
    else await handleCopyMessage(m.text);
  };
  const handleReportMessage = () => toast({title: "Reporting unavailable", description: "A reporting service is not connected."});
  const handleMessageInfo = (id: string) => { const m = find(id); if (m) toast({title: "Message info", description: m.timestamp + " · " + m.status}); };
  const handleDownloadMessage = (id: string) => {
    const m = find(id); if (!m) return;
    const url = URL.createObjectURL(new Blob([m.text], {type: "text/plain"}));
    const a = document.createElement("a"); a.href = url; a.download = "message.txt"; a.click(); setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  const handleStartChat = () => {
    onPanelChange('new-chat');
  };

  // Show onboarding if no chat is selected and no messages
  if (!selectedChat && messages.length === 0) {
    return (
      <OnboardingScreen 
        onStartChat={handleStartChat}
        onPanelChange={onPanelChange}
      />
    );
  }

  if (!selectedChat) {
    return <EmptyChat />;
  }

  return (
    <div className="flex-1 flex flex-col h-full">
      <ChatHeader selectedChat={selectedChat} />
      {messages.filter(m => pinned.includes(m.id)).map(m => <div key={m.id} className="border-b border-border bg-background p-2 text-sm">Pinned: {m.text} <Button variant="ghost" size="sm" onClick={() => handlePinMessage(m.id)}>Unpin</Button></div>)}
      
      <MessagesArea
        messages={messages}
        onEditMessage={handleEditMessage}
        onDeleteMessage={handleDeleteMessage}
        onCopyMessage={handleCopyMessage}
        onReplyMessage={handleReplyMessage}
        onForwardMessage={handleForwardMessage}
        onPinMessage={handlePinMessage}
        onShareMessage={handleShareMessage}
        onBookmarkMessage={handleBookmarkMessage}
        onReportMessage={handleReportMessage}
        onMessageInfo={handleMessageInfo}
        onDownloadMessage={handleDownloadMessage}
      />

      {reply && <div className="border-t border-border bg-background p-2 text-sm">Replying to: {reply.text} <Button size="sm" variant="ghost" onClick={() => setReply(null)}>Cancel</Button></div>}
      <EnhancedMessageInput onSendMessage={text => {onSendMessage(reply ? "↪ " + reply.text + "\n" + text : text); setReply(null);}} />
      <Dialog open={!!edit} onOpenChange={open => !open && setEdit(null)}><DialogContent><DialogHeader><DialogTitle>Edit message</DialogTitle></DialogHeader><Input value={edit?.text || ""} onChange={e => setEdit(prev => prev ? {...prev, text: e.target.value} : null)}/><Button disabled={!edit?.text.trim()} onClick={() => {if(edit) onMessagesChange(messages.map(m => m.id === edit.id ? {...m, text: edit.text.trim()} : m)); setEdit(null);}}>Save</Button></DialogContent></Dialog>
      <Dialog open={!!forward} onOpenChange={open => !open && setForward(null)}><DialogContent><DialogHeader><DialogTitle>Forward message</DialogTitle></DialogHeader>{chats.filter(c => c.id !== selectedChat.id).map(c => <Button key={c.id} variant="outline" onClick={() => {if(forward) onForward(c.id, forward.text); setForward(null);}}>{c.name}</Button>)}</DialogContent></Dialog>
    </div>
  );
}
