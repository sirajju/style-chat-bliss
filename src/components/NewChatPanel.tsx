
import React, { useState } from 'react';
import { ArrowLeft, Search, UserPlus, Users, MessageSquarePlus } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Avatar, AvatarFallback, AvatarImage } from '@/components/ui/avatar';
import { useToast } from "@/hooks/use-toast";
import { Dialog, DialogContent, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Chat } from '@/pages/Index';

interface Contact {
  id: string;
  name: string;
  avatar: string;
  isOnline: boolean;
  lastSeen?: string;
}

interface NewChatPanelProps {
  onContactSelect: (contact: Chat) => void;
  onBack: () => void;
  preview?: boolean;
  busy?: boolean;
  onCreateDirect?: (email:string,groupName?:string)=>Promise<boolean>;
}

export const NewChatPanel = ({ onContactSelect, onBack, preview=true, busy=false, onCreateDirect }: NewChatPanelProps) => {
  const {toast} = useToast();
  const [createType, setCreateType] = useState<string | null>(null);
  const [name, setName] = useState("");
  const [searchQuery, setSearchQuery] = useState('');

  const contacts: Contact[] = [
    {
      id: '1',
      name: 'Sarah Johnson',
      avatar: '/placeholder.svg',
      isOnline: true
    },
    {
      id: '2',
      name: 'Mike Chen',
      avatar: '/placeholder.svg',
      isOnline: false,
      lastSeen: '2 hours ago'
    },
    {
      id: 'contact-3',
      name: 'Emma Davis',
      avatar: '/placeholder.svg',
      isOnline: true
    },
    {
      id: 'contact-4',
      name: 'Alex Rivera',
      avatar: '/placeholder.svg',
      isOnline: false,
      lastSeen: '1 day ago'
    },
    {
      id: 'contact-5',
      name: 'Lisa Wang',
      avatar: '/placeholder.svg',
      isOnline: true
    },
    {
      id: 'contact-6',
      name: 'James Wilson',
      avatar: '/placeholder.svg',
      isOnline: false,
      lastSeen: '3 hours ago'
    },
    {
      id: 'contact-7',
      name: 'Maria Garcia',
      avatar: '/placeholder.svg',
      isOnline: true
    },
    {
      id: 'contact-8',
      name: 'Tom Anderson',
      avatar: '/placeholder.svg',
      isOnline: false,
      lastSeen: '5 minutes ago'
    }
  ];

  const filteredContacts = (preview ? contacts : []).filter(contact =>
    contact.name.toLowerCase().includes(searchQuery.toLowerCase())
  );

  const handleContactSelect = (contact: Contact) => {
    // Convert contact to chat format
    const chatContact: Chat = {
      id: contact.id,
      name: contact.name,
      avatar: contact.avatar,
      lastMessage: 'Start a conversation...',
      timestamp: 'now',
      unreadCount: 0,
      isOnline: contact.isOnline
    };
    onContactSelect(chatContact);
  };

  return (
    <div className="flex-1 min-h-0 flex flex-col overflow-hidden bg-white/70 dark:bg-background/70 backdrop-blur-md">
      {/* Header */}
      <div className="shrink-0 bg-gradient-to-r from-emerald-500 to-teal-500 p-4 text-white">
        <div className="flex items-center space-x-3">
          <Button variant="ghost" size="icon" className="text-white hover:bg-white/20" onClick={onBack}>
            <ArrowLeft size={20} />
          </Button>
          <h1 className="text-xl font-semibold">New Chat</h1>
        </div>
      </div>

      <div className="flex-1 min-h-0 overflow-y-auto overscroll-contain">
        {/* Search Bar */}
        <div className="p-4 border-b border-gray-100 dark:border-border">
          <div className="relative">
            <Search className="absolute left-3 top-1/2 transform -translate-y-1/2 text-gray-400 dark:text-muted-foreground" size={20} />
            <input
              type="text"
              placeholder="Search contacts..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              className="w-full pl-10 pr-4 py-3 bg-gray-50 dark:bg-muted rounded-full border-none focus:outline-none focus:ring-2 focus:ring-emerald-500"
            />
          </div>
        </div>

        {/* Quick Actions */}
        <div className="p-4 border-b border-gray-100 dark:border-border">
          <div className="space-y-3">
            <button onClick={() => setCreateType("Group")} className="flex items-center space-x-3 w-full p-3 rounded-xl hover:bg-gray-50 dark:hover:bg-muted transition-colors">
              <div className="w-12 h-12 bg-emerald-500 rounded-full flex items-center justify-center">
                <Users className="text-white" size={20} />
              </div>
              <span className="font-medium text-gray-700 dark:text-foreground">New Group</span>
            </button>
            
            <button onClick={() => setCreateType("Contact")} className="flex items-center space-x-3 w-full p-3 rounded-xl hover:bg-gray-50 dark:hover:bg-muted transition-colors">
              <div className="w-12 h-12 bg-blue-500 rounded-full flex items-center justify-center">
                <UserPlus className="text-white" size={20} />
              </div>
              <span className="font-medium text-gray-700 dark:text-foreground">New Contact</span>
            </button>

            <button onClick={() => toast({title: "Communities unavailable", description: "Community membership requires a connected backend."})} className="flex items-center space-x-3 w-full p-3 rounded-xl hover:bg-gray-50 dark:hover:bg-muted transition-colors">
              <div className="w-12 h-12 bg-purple-500 rounded-full flex items-center justify-center">
                <MessageSquarePlus className="text-white" size={20} />
              </div>
              <span className="font-medium text-gray-700 dark:text-foreground">New Community</span>
            </button>
          </div>
        </div>

        {/* Contacts List */}
        <div className="p-4">
          <h2 className="text-sm font-medium text-gray-500 dark:text-muted-foreground uppercase tracking-wide mb-3">
            {preview ? "Contacts on Whatsapp" : "Find a registered contact"}
          </h2>
          <div className="space-y-1">
            {!preview && <p className="text-sm text-muted-foreground">Select New Contact and enter their registered email address.</p>}
            {filteredContacts.map((contact) => (
              <button
                key={contact.id}
                onClick={() => handleContactSelect(contact)}
                className="flex items-center space-x-3 w-full p-3 rounded-xl hover:bg-gray-50 dark:hover:bg-muted transition-colors text-left"
              >
                <div className="relative">
                  <Avatar className="w-12 h-12">
                    <AvatarImage src={contact.avatar} alt={contact.name} />
                    <AvatarFallback>
                      {contact.name.split(' ').map(n => n[0]).join('')}
                    </AvatarFallback>
                  </Avatar>
                  {contact.isOnline && (
                    <div className="absolute -bottom-0.5 -right-0.5 w-4 h-4 bg-green-500 rounded-full border-2 border-white"></div>
                  )}
                </div>
                <div className="flex-1">
                  <div className="font-medium text-gray-900 dark:text-foreground">{contact.name}</div>
                  <div className="text-sm text-gray-500 dark:text-muted-foreground">
                    {contact.isOnline ? 'Online' : `Last seen ${contact.lastSeen}`}
                  </div>
                </div>
              </button>
            ))}
          </div>
        </div>
      </div>
      <Dialog open={!!createType} onOpenChange={open => {if (!open) {setCreateType(null); setName("");}}}>
        <DialogContent><DialogHeader><DialogTitle>New {createType}</DialogTitle></DialogHeader><form className="space-y-3" onSubmit={async e => {e.preventDefault(); if(!name.trim()) return; if(!preview){if(await onCreateDirect?.(createType==="Group"?String(new FormData(e.currentTarget).get("emails")):name.trim(),createType==="Group"?name.trim():undefined)){setCreateType(null);setName("");}return;} onContactSelect({id: crypto.randomUUID(), name: name.trim(), avatar: "/placeholder.svg", lastMessage: "Start a conversation...", timestamp: "", unreadCount: 0, isOnline: false}); setCreateType(null); setName("");}}><Input type={preview||createType==="Group"?"text":"email"} placeholder={createType==="Group"?"Group name":preview?"Name":"Registered email"} value={name} onChange={e => setName(e.target.value)} />{!preview&&createType==="Group"&&<Input required multiple type="email" name="emails" placeholder="Registered emails, comma separated"/>}<p className="text-xs text-muted-foreground">{createType==="Group"&&!preview?"Add up to 99 other registered users. You will be the first admin.":preview ? "Creates a local conversation only; no invitations are sent." : "Start a private conversation with a registered account."}</p><Button className="bg-emerald-500 hover:bg-emerald-600" disabled={busy || !name.trim()}>Create</Button></form></DialogContent>
      </Dialog>
    </div>
  );
};
