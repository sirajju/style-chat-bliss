
import { SidebarProvider, SidebarTrigger } from "@/components/ui/sidebar";
import { AppSidebar } from "@/components/AppSidebar";
import { ChatArea } from "@/components/ChatArea";
import { SettingsPanel } from "@/components/SettingsPanel";
import { NewChatPanel } from "@/components/NewChatPanel";
import { ProfilePanel } from "@/components/ProfilePanel";
import { useState } from "react";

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
}

export type ActivePanel = 'chat' | 'settings' | 'new-chat' | 'profile';

const Index = () => {
  const [selectedChat, setSelectedChat] = useState<Chat | null>(null);
  const [activePanel, setActivePanel] = useState<ActivePanel>('chat');
  const [messages, setMessages] = useState<Message[]>([]);

  const addMessage = (text: string) => {
    const newMessage: Message = {
      id: Date.now().toString(),
      text,
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
      isOwn: true,
      status: 'sent'
    };
    setMessages(prev => [...prev, newMessage]);
  };

  const handleContactSelect = (contact: Chat) => {
    setSelectedChat(contact);
    setActivePanel('chat');
    // Initialize messages for the selected chat
    if (messages.length === 0) {
      setMessages([
        {
          id: '1',
          text: 'Hey! How are you doing today?',
          timestamp: '10:30 AM',
          isOwn: false,
          status: 'read'
        },
        {
          id: '2',
          text: "I'm doing great! Just finished my morning workout 💪",
          timestamp: '10:32 AM',
          isOwn: true,
          status: 'read'
        },
        {
          id: '3',
          text: "That's awesome! What kind of workout did you do?",
          timestamp: '10:33 AM',
          isOwn: false,
          status: 'read'
        },
        {
          id: '4',
          text: 'Mostly cardio and some weight training. How about you? Any plans for today?',
          timestamp: '10:35 AM',
          isOwn: true,
          status: 'delivered'
        }
      ]);
    }
  };

  const renderMainContent = () => {
    switch (activePanel) {
      case 'settings':
        return <SettingsPanel onBack={() => setActivePanel('chat')} />;
      case 'profile':
        return <ProfilePanel onBack={() => setActivePanel('chat')} />;
      case 'new-chat':
        return <NewChatPanel onContactSelect={handleContactSelect} onBack={() => setActivePanel('chat')} />;
      default:
        return (
          <ChatArea 
            selectedChat={selectedChat}
            messages={messages}
            onSendMessage={addMessage}
            onPanelChange={setActivePanel}
          />
        );
    }
  };

  return (
    <div className="min-h-screen bg-gradient-to-br from-slate-50 via-blue-50/30 to-indigo-50/40 dark:from-slate-900 dark:via-slate-800/50 dark:to-slate-900">
      <SidebarProvider>
        <div className="flex w-full h-screen">
          <AppSidebar 
            selectedChat={selectedChat} 
            onChatSelect={setSelectedChat}
            activePanel={activePanel}
            onPanelChange={setActivePanel}
          />
          <main className="flex-1 flex flex-col">
            {/* Add sidebar trigger for mobile */}
            <div className="md:hidden p-2 border-b border-border bg-background/70 backdrop-blur-sm">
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
