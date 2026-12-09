
import { SidebarProvider, SidebarTrigger } from "@/components/ui/sidebar";
import { AppSidebar } from "@/components/AppSidebar";
import { ChatArea } from "@/components/ChatArea";
import { SettingsPanel } from "@/components/SettingsPanel";
import { NewChatPanel } from "@/components/NewChatPanel";
import { ProfilePanel } from "@/components/ProfilePanel";
import { useState } from "react";
import { mockChats } from "@/components/AppSidebar";
import { useLocation } from "react-router-dom";

export interface Chat {
  id: string;
  name: string;
  avatar: string;
  lastMessage: string;
  timestamp: string;
  unreadCount: number;
  isOnline: boolean;
}

export interface Message {
  id: string;
  text: string;
  timestamp: string;
  isOwn: boolean;
  status: 'sent' | 'delivered' | 'read';
  replyTo?: { id: string; text: string; sender: string };
  edited?: boolean;
  pinned?: boolean;
  bookmarked?: boolean;
}

export type ActivePanel = 'chat' | 'settings' | 'new-chat' | 'profile';

const Index = () => {
  const [selectedChat, setSelectedChat] = useState<Chat | null>(null);
  const location = useLocation();
  const [activePanel, setActivePanel] = useState<ActivePanel>(() => location.pathname === '/settings' ? 'settings' : location.pathname === '/profile' ? 'profile' : location.pathname === '/new-chat' ? 'new-chat' : 'chat');
  const [chats, setChats] = useState<Chat[]>(mockChats);
  const [histories, setHistories] = useState<Record<string, Message[]>>(() => Object.fromEntries(mockChats.map(c => [c.id, [{ id: c.id + '-initial', text: c.lastMessage, timestamp: c.timestamp, isOwn: false, status: 'read' }]])));
  const messages = selectedChat ? histories[selectedChat.id] || [] : [];
  const updateMessages = (next: Message[]) => {
    if (!selectedChat) return;
    const id = selectedChat.id;
    setHistories(prev => ({...prev, [id]: next}));
    const last = next[next.length - 1];
    setChats(prev => prev.map(c => c.id === id ? {...c, lastMessage: last?.text || 'Start a conversation...', timestamp: last?.timestamp || ''} : c));
  };

  const addMessage = (text: string, replyTo?: Message["replyTo"]) => {
    const newMessage: Message = {
      id: crypto.randomUUID(),
      text,
      replyTo,
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
      isOwn: true,
      status: 'sent'
    };
    updateMessages([...messages, newMessage]);
  };

  const handleContactSelect = (contact: Chat) => {
    setSelectedChat(contact);
    setActivePanel('chat');
    setChats(prev => prev.some(c => c.id === contact.id)
      ? prev.map(c => c.id === contact.id ? {...c, unreadCount: 0} : c)
      : [{...contact, unreadCount: 0}, ...prev]);
  };

  const renderMainContent = () => {
    switch (activePanel) {
      case 'settings':
        return <SettingsPanel onBack={() => setActivePanel('chat')} onPanelChange={setActivePanel} />;
      case 'profile':
        return <ProfilePanel onBack={() => setActivePanel('chat')} />;
      case 'new-chat':
        return <NewChatPanel onContactSelect={handleContactSelect} onBack={() => setActivePanel('chat')} />;
      default:
        return (
          <ChatArea key={selectedChat?.id || "empty"}
            selectedChat={selectedChat}
            messages={messages}
            onSendMessage={addMessage}
            onMessagesChange={updateMessages}
            chats={chats}
            onForward={(id, text) => {
              const message: Message = {id: crypto.randomUUID(), text, timestamp: new Date().toLocaleTimeString([], {hour: "2-digit", minute: "2-digit"}), isOwn: true, status: "sent"};
              setHistories(prev => ({...prev, [id]: [...(prev[id] || []), message]}));
              setChats(prev => prev.map(c => c.id === id ? {...c, lastMessage: text, timestamp: message.timestamp} : c));
            }}
            onPanelChange={setActivePanel}
          />
        );
    }
  };

  return (
    <div className="h-[100dvh] overflow-hidden bg-gradient-to-br from-slate-50 via-blue-50/30 to-indigo-50/40 dark:from-slate-900 dark:via-slate-800/50 dark:to-slate-900">
      <SidebarProvider className="!min-h-0 h-full overflow-hidden">
        <div className="flex w-full h-full min-h-0 overflow-hidden">
          <AppSidebar 
            selectedChat={selectedChat} 
            onChatSelect={handleContactSelect}
            chats={chats}
            activePanel={activePanel}
            onPanelChange={setActivePanel}
          />
          <main className="flex-1 min-w-0 min-h-0 overflow-hidden flex flex-col">
            {/* Add sidebar trigger for mobile */}
            <div className="md:hidden shrink-0 p-2 border-b border-border bg-background/70 backdrop-blur-sm">
              <SidebarTrigger />
            </div>
            {renderMainContent()}
          </main>
        </div>
      </SidebarProvider>
    </div>
  );
};

export default Index;
