
import React, { useRef, useState } from 'react';
import { ArrowLeft, Search, UserPlus, Users, Mail, Lock, NotebookPen } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Avatar, AvatarFallback, AvatarImage } from '@/components/ui/avatar';
import { useToast } from "@/hooks/use-toast";
import { Dialog, DialogContent, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { SelfChatBadge } from "./SelfChatBadge";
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
  onOpenSelf?: ()=>Promise<boolean>;
  onCreateDirect?: (email:string,groupName?:string)=>Promise<boolean>;
}

export const NewChatPanel = ({ onContactSelect, onBack, preview=true, busy=false, onOpenSelf, onCreateDirect }: NewChatPanelProps) => {
  const {toast} = useToast();
  const [createType, setCreateType] = useState<"Group" | "Contact" | null>(null);
  const [name, setName] = useState("");
  const createTrigger = useRef<HTMLButtonElement | null>(null);
  const showCreate = (type: "Group" | "Contact", trigger: HTMLButtonElement) => {
    createTrigger.current = trigger;
    setCreateType(type);
  };
  const closeCreate = () => { setCreateType(null); setName(""); };
  const [email, setEmail] = useState("");
  const startByEmail = async (e: React.FormEvent) => {
    e.preventDefault();
    const value = email.trim();
    if (!value || busy) return;
    if (await onCreateDirect?.(value)) setEmail("");
  };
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
    <div className="flex-1 min-h-0 flex flex-col overflow-hidden">
      {/* Header */}
      <div className="shrink-0 px-3 pb-2 pt-4 sm:px-6">
        <div className="flex items-center gap-2">
          <Button variant="ghost" size="icon" className="bliss-island bliss-round" aria-label="Back" onClick={onBack}>
            <ArrowLeft size={20} />
          </Button>
          <h1 className="text-2xl font-bold tracking-tight">New chat</h1>
        </div>
      </div>

      <div className="flex-1 min-h-0 overflow-y-auto overscroll-contain"><div className="mx-auto max-w-2xl space-y-3 px-3 pb-8 pt-2 sm:px-8">
        {!preview && onOpenSelf && <div className="bliss-group p-1.5">
          <button type="button" disabled={busy} onClick={() => void onOpenSelf()} className="flex w-full items-center gap-3 rounded-[18px] p-2.5 text-left hover:bg-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring disabled:opacity-50">
            <span className="grid h-12 w-12 shrink-0 place-items-center rounded-full bg-emerald-100 text-emerald-800 dark:bg-emerald-900/60 dark:text-emerald-200"><NotebookPen className="h-5 w-5" aria-hidden="true" /></span>
            <span className="min-w-0"><span className="flex items-center gap-1.5 font-semibold text-foreground">Message yourself <SelfChatBadge /></span><span className="block text-sm text-muted-foreground">Private notes, links and files</span></span>
          </button>
        </div>}
        {!preview && (
          <form onSubmit={startByEmail} className="bliss-group p-4">
            <label htmlFor="new-chat-email" className="mb-2 block text-sm font-medium text-foreground">Start a chat</label>
            <div className="flex gap-2">
              <div className="relative flex-1">
                <Mail className="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" aria-hidden="true" />
                <Input id="new-chat-email" type="email" inputMode="email" autoComplete="off" placeholder="Their email address" value={email} onChange={e => setEmail(e.target.value)} className="h-11 pl-9" />
              </div>
              <Button type="submit" disabled={busy || !email.trim()} className="h-11 px-6">Chat</Button>
            </div>
            <p className="mt-2 text-xs text-muted-foreground">Use the email they signed up to Bliss with. They'll see your name and photo.</p>
          </form>
        )}
        {/* Search Bar */}
        {preview && <div>
          <div className="relative">
            <Search className="absolute left-3 top-1/2 transform -translate-y-1/2 text-muted-foreground" size={20} />
            <input
              type="text"
              placeholder="Search contacts..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              className="w-full pl-10 pr-4 py-3 bg-muted rounded-full border-none focus:outline-none focus:ring-2 focus:ring-emerald-500"
            />
          </div>
        </div>}

        {/* Quick Actions */}
        <div className="bliss-group p-1.5">
          <div>
            <button onClick={event => showCreate("Group", event.currentTarget)} className="flex items-center gap-3 w-full p-2.5 rounded-[18px] hover:bg-muted transition-colors">
              <div className="grid h-12 w-12 place-items-center rounded-full bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]">
                <Users size={20} />
              </div>
              <span className="font-medium text-foreground">New group</span>
            </button>
            
            <button onClick={event => showCreate("Contact", event.currentTarget)} className="flex items-center gap-3 w-full p-2.5 rounded-[18px] hover:bg-muted transition-colors">
              <div className="grid h-12 w-12 place-items-center rounded-full bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]">
                <UserPlus size={20} />
              </div>
              <span className="font-medium text-foreground">New contact</span>
            </button>
          </div>
        </div>

        {/* Contacts List */}
        {!preview && (
          <p className="flex items-start gap-2 p-4 text-xs leading-5 text-muted-foreground">
            <Lock className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
            Once you're chatting, turn on end-to-end encryption from the chat's menu.
          </p>
        )}
        {preview && <div>
          <h2 className="px-4 pb-2 text-sm font-semibold text-muted-foreground">
            Contacts
          </h2>
          <div className="space-y-1">
            {filteredContacts.map((contact) => (
              <button
                key={contact.id}
                onClick={() => handleContactSelect(contact)}
                className="flex items-center gap-3 w-full p-2.5 rounded-[18px] hover:bg-muted transition-colors text-left"
              >
                <div className="relative">
                  <Avatar className="w-12 h-12">
                    <AvatarImage src={contact.avatar} alt={contact.name} />
                    <AvatarFallback name={contact.name}>
                      {contact.name.split(' ').map(n => n[0]).join('')}
                    </AvatarFallback>
                  </Avatar>
                  {contact.isOnline && (
                    <div className="absolute -bottom-0.5 -right-0.5 w-4 h-4 bg-green-500 rounded-full border-2 border-background"></div>
                  )}
                </div>
                <div className="flex-1">
                  <div className="font-medium text-foreground">{contact.name}</div>
                  <div className="text-sm text-muted-foreground">
                    {contact.isOnline ? 'Online' : `Last seen ${contact.lastSeen}`}
                  </div>
                </div>
              </button>
            ))}
          </div>
        </div>}
      </div></div>
      <Dialog open={!!createType} onOpenChange={open => { if (!open) closeCreate(); }}>
        <DialogContent data-bliss-dialog-purpose="new-conversation" onCloseAutoFocus={event => {
          if (document.querySelector('[data-bliss-dialog-purpose="new-conversation"][data-state="open"]')) { event.preventDefault(); return; }
          const trigger = createTrigger.current;
          createTrigger.current = null;
          if (trigger?.isConnected) { event.preventDefault(); trigger.focus({ preventScroll: true }); }
        }}><DialogHeader><DialogTitle>New {createType}</DialogTitle></DialogHeader><form className="space-y-3" onSubmit={async e => {e.preventDefault(); if(!name.trim()) return; if(!preview){if(await onCreateDirect?.(createType==="Group"?String(new FormData(e.currentTarget).get("emails")):name.trim(),createType==="Group"?name.trim():undefined)){closeCreate();}return;} onContactSelect({id: crypto.randomUUID(), name: name.trim(), avatar: "/placeholder.svg", lastMessage: "Start a conversation...", timestamp: "", unreadCount: 0, isOnline: false}); closeCreate();}}><Input type={preview||createType==="Group"?"text":"email"} placeholder={createType==="Group"?"Group name":preview?"Name":"Registered email"} value={name} onChange={e => setName(e.target.value)} />{!preview&&createType==="Group"&&<Input required multiple type="email" name="emails" placeholder="Registered emails, comma separated"/>}<p className="text-xs text-muted-foreground">{createType==="Group"&&!preview?"Add up to 99 other registered users. You will be the first admin.":preview ? "Creates a local conversation only; no invitations are sent." : "Start a private conversation with a registered account."}</p><Button disabled={busy || !name.trim()}>Create</Button></form></DialogContent>
      </Dialog>
    </div>
  );
};
