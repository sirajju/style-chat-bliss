
import { Button } from "@/components/ui/button";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Phone, Video, MoreVertical } from "lucide-react";
import { Chat, Message, ActivePanel } from "@/pages/Index";
import { EnhancedMessageInput } from "./EnhancedMessageInput";
import MessageMenu from "./MessageMenu";
import { OnboardingScreen } from "./OnboardingScreen";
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
    return (
      <div className="flex-1 flex items-center justify-center bg-gradient-to-br from-background via-muted/20 to-accent/20">
        <div className="text-center">
          <div className="w-24 h-24 bg-gradient-to-br from-emerald-100 to-teal-100 dark:from-emerald-900/50 dark:to-teal-900/50 rounded-full flex items-center justify-center mx-auto mb-4">
            <svg className="w-12 h-12 text-emerald-600 dark:text-emerald-400" fill="currentColor" viewBox="0 0 24 24">
              <path d="M20 2H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h4l4 4 4-4h4c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2z"/>
            </svg>
          </div>
          <h3 className="text-xl font-semibold text-foreground mb-2">Welcome to StyleChat</h3>
          <p className="text-muted-foreground">Select a chat to start messaging</p>
        </div>
      </div>
    );
  }

  return (
    <div className="flex-1 flex flex-col h-full">
      {/* Chat Header */}
      <div className="border-b border-border bg-background/70 backdrop-blur-sm p-4">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-3">
            <div className="relative">
              <Avatar className="h-10 w-10">
                <AvatarImage src={selectedChat.avatar} alt={selectedChat.name} />
                <AvatarFallback className="bg-gradient-to-br from-emerald-400 to-teal-500 text-white font-medium">
                  {selectedChat.name.split(' ').map(n => n[0]).join('')}
                </AvatarFallback>
              </Avatar>
              {selectedChat.isOnline && (
                <div className="absolute -bottom-1 -right-1 w-3 h-3 bg-green-500 border-2 border-background rounded-full"></div>
              )}
            </div>
            <div>
              <h3 className="font-semibold text-foreground">{selectedChat.name}</h3>
              <p className="text-sm text-muted-foreground">
                {selectedChat.isOnline ? 'Online' : 'Last seen recently'}
              </p>
            </div>
          </div>
          <div className="flex items-center gap-2">
            <Button variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
              <Phone className="h-4 w-4" />
            </Button>
            <Button variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
              <Video className="h-4 w-4" />
            </Button>
            <Button variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
              <MoreVertical className="h-4 w-4" />
            </Button>
          </div>
        </div>
      </div>

      {/* Messages Area */}
      <div className="flex-1 overflow-y-auto p-4 space-y-4 bg-gradient-to-br from-background via-muted/5 to-accent/5">
        {messages.map((message) => (
          <div
            key={message.id}
            className={`flex group ${message.isOwn ? 'justify-end' : 'justify-start'}`}
          >
            <div className="flex items-start space-x-2 max-w-[70%]">
              {message.isOwn && (
                <MessageMenu
                  messageId={message.id}
                  messageText={message.text}
                  isOwn={message.isOwn}
                  onEdit={handleEditMessage}
                  onDelete={handleDeleteMessage}
                  onCopy={handleCopyMessage}
                  onReply={handleReplyMessage}
                  onForward={handleForwardMessage}
                  onPin={handlePinMessage}
                  onShare={handleShareMessage}
                  onBookmark={handleBookmarkMessage}
                  onReport={handleReportMessage}
                  onInfo={handleMessageInfo}
                  onDownload={handleDownloadMessage}
                />
              )}
              
              <div
                className={`px-4 py-2 rounded-lg ${
                  message.isOwn
                    ? 'bg-emerald-500 text-white dark:bg-emerald-600'
                    : 'bg-card border border-border text-foreground dark:bg-card dark:border-border'
                }`}
              >
                <p className="text-sm">{message.text}</p>
                <div className={`flex items-center gap-1 mt-1 ${
                  message.isOwn ? 'justify-end' : 'justify-start'
                }`}>
                  <span className={`text-xs ${
                    message.isOwn ? 'text-emerald-100' : 'text-muted-foreground'
                  }`}>
                    {message.timestamp}
                  </span>
                  {message.isOwn && (
                    <div className="flex">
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
                  onEdit={handleEditMessage}
                  onDelete={handleDeleteMessage}
                  onCopy={handleCopyMessage}
                  onReply={handleReplyMessage}
                  onForward={handleForwardMessage}
                  onPin={handlePinMessage}
                  onShare={handleShareMessage}
                  onBookmark={handleBookmarkMessage}
                  onReport={handleReportMessage}
                  onInfo={handleMessageInfo}
                  onDownload={handleDownloadMessage}
                />
              )}
            </div>
          </div>
        ))}
      </div>

      {/* Enhanced Message Input */}
      <EnhancedMessageInput onSendMessage={onSendMessage} />
    </div>
  );
}
