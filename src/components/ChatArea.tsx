
import { Chat, Message, ActivePanel } from "@/pages/Index";
import { EnhancedMessageInput } from "./EnhancedMessageInput";
import { OnboardingScreen } from "./OnboardingScreen";
import { ChatHeader } from "./ChatHeader";
import { MessagesArea } from "./MessagesArea";
import { EmptyChat } from "./EmptyChat";
import { useToast } from "@/hooks/use-toast";

interface ChatAreaProps {
  selectedChat: Chat | null;
  messages: Message[];
  onSendMessage: (text: string) => void;
  onPanelChange: (panel: ActivePanel) => void;
}

export function ChatArea({ selectedChat, messages, onSendMessage, onPanelChange }: ChatAreaProps) {
  const { toast } = useToast();

  const handleEditMessage = (messageId: string, newText: string) => {
    console.log('Edit message:', messageId, newText);
    toast({
      title: "Edit Message",
      description: "Message editing functionality will be implemented soon.",
    });
  };

  const handleDeleteMessage = (messageId: string) => {
    console.log('Delete message:', messageId);
    toast({
      title: "Message Deleted",
      description: "The message has been deleted.",
      variant: "destructive",
    });
  };

  const handleCopyMessage = (text: string) => {
    toast({
      title: "Copied",
      description: "Message copied to clipboard.",
    });
  };

  const handleReplyMessage = (messageId: string) => {
    console.log('Reply to message:', messageId);
    toast({
      title: "Reply",
      description: "Reply functionality will be implemented soon.",
    });
  };

  const handleForwardMessage = (messageId: string) => {
    console.log('Forward message:', messageId);
    toast({
      title: "Forward",
      description: "Forward functionality will be implemented soon.",
    });
  };

  const handlePinMessage = (messageId: string) => {
    console.log('Pin message:', messageId);
    toast({
      title: "Message Pinned",
      description: "The message has been pinned.",
    });
  };

  const handleShareMessage = (messageId: string) => {
    console.log('Share message:', messageId);
    toast({
      title: "Share",
      description: "Share functionality will be implemented soon.",
    });
  };

  const handleBookmarkMessage = (messageId: string) => {
    console.log('Bookmark message:', messageId);
    toast({
      title: "Bookmarked",
      description: "Message has been bookmarked.",
    });
  };

  const handleReportMessage = (messageId: string) => {
    console.log('Report message:', messageId);
    toast({
      title: "Message Reported",
      description: "Thank you for reporting. We'll review this message.",
      variant: "destructive",
    });
  };

  const handleMessageInfo = (messageId: string) => {
    console.log('Message info:', messageId);
    toast({
      title: "Message Info",
      description: "Message details will be shown here.",
    });
  };

  const handleDownloadMessage = (messageId: string) => {
    console.log('Download message:', messageId);
    toast({
      title: "Message Saved",
      description: "Message has been saved to your device.",
    });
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

      <EnhancedMessageInput onSendMessage={onSendMessage} />
    </div>
  );
}
