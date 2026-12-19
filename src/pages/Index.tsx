import { useMessageAlerts } from "@/hooks/use-message-alerts";
import { CHATS_CHANGED, useChatPrefs } from "@/components/ChatPrefsMenu";
import { jumpToMessage } from "@/components/StarredMessages";
import { OPEN_CHAT, type Card } from "@/lib/cards";
import { e2ee } from "@/lib/e2ee-client";
import { beginLoad, createLatestRequests, failLoad, initialLoad, needsPreparation, readyLoad, withPreparationDeadline, type LoadState } from "@/lib/chat-load-state";

import { SidebarProvider } from "@/components/ui/sidebar";
import { AppSidebar } from "@/components/AppSidebar";
import { ChatArea } from "@/components/ChatArea";
import GlobalLoader from "@/components/GlobalLoader";
import { SettingsPanel } from "@/components/SettingsPanel";
import { NewChatPanel } from "@/components/NewChatPanel";
import { ProfilePanel } from "@/components/ProfilePanel";
import { AccountIdContext } from "@/auth/Protected";
import { readDrafts, saveDrafts, type ChatDraft } from "@/lib/chat-drafts";
import { useContext, useState, useEffect, useLayoutEffect, useRef, useCallback, useMemo } from "react";
import { OUTBOX_EVENT } from "@/lib/outbox";
import { useTheme } from "@/contexts/ThemeContext";
import type { Reaction } from "@/lib/reactions";
import type { MessageFx } from "@/lib/message-fx";
import { EffectLayer } from "@/components/effects/SendEffects";
import { mockChats } from "@/components/AppSidebar";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { useNavigate, useLocation } from "react-router-dom";

export interface Chat {
  group?: boolean;
  id: string;
  name: string;
  avatar: string;
  lastMessage: string;
  timestamp: string;
  unreadCount: number;
  isOnline: boolean;
  lastIncomingId?: string;
  pendingDelivery?: string;
  draftPreview?: string;
  /** Disappearing-messages timer in seconds (0 or absent: off). */
  disappearing?: number;
  /** You blocked the other person. */
  blocked?: boolean;
  /** Messages in this chat are end-to-end encrypted. */
  encrypted?: boolean;
  lastE2ee?: unknown;
  /** Your own chat management (not visible to others). */
  pinned?: boolean;
  archived?: boolean;
  /** Unix seconds; -1 is muted always, 0 not muted. */
  mutedUntil?: number;
  markedUnread?: boolean;
}

export interface Message {
  author?: string;
  /** Profile photo of the author in group chats. */
  authorAvatar?: string;
  reactions?: Reaction[];
  /** Decorative text style and send effect. */
  fx?: MessageFx;
  id: string;
  text: string;
  timestamp: string;
  isOwn: boolean;
  /** pending: on its way; failed: not confirmed, can be retried safely. */
  status: 'pending' | 'failed' | 'sent' | 'delivered' | 'read';
  /** The sender's idempotency key, shared by a pending bubble and its confirmed copy. */
  clientId?: string;
  /** A failed send got no answer, so it may have arrived; a retry is still safe. */
  sendUncertain?: boolean;
  replyTo?: { id: string; text: string; sender: string; e2ee?: unknown };
  /** Group messages: the sender's user id. */
  authorId?: string;
  /** Encrypted envelope as sent by the server (text holds the decrypted copy). */
  e2ee?: unknown;
  encrypted?: boolean;
  /** Couldn't be decrypted on this browser; text explains why. */
  e2eeError?: boolean;
  /** A shared location or contact. */
  card?: Card;
  attachment?: {
    name: string;
    size: number;
    mime?: string;
    /** The server will serve it for inline display. */
    inline?: boolean;
    width?: number;
    height?: number;
    /** Milliseconds. */
    duration?: number;
    thumb?: boolean;
    /** data: URL of a tiny blurred preview. */
    placeholder?: string;
    waveform?: string;
    /** Shown as a sticker (no bubble) or a looping GIF. */
    kind?: "sticker" | "gif";
    viewOnce?: boolean;
    /** View once: the viewer has opened it. */
    opened?: boolean;
    /** View once, sender only: how many recipients opened it. */
    openedCount?: number;
    /** End-to-end encrypted; e2ee holds the keys once decrypted here. */
    encrypted?: boolean;
    e2ee?: import("@/lib/e2ee-files").E2EEAttachment["e2ee"];
  };
  /** Unix seconds when a disappearing message goes away. */
  expiresAt?: number;
  /** A chat notice (e.g. "disappearing:604800"), not a normal message. */
  system?: string;
  edited?: boolean;
  pinned?: boolean;
  bookmarked?: boolean;
  /** Send time in Unix seconds; timestamp is the formatted label. */
  sentAt?: number;
  /** Deleted for everyone: shown as a tombstone without content. */
  deleted?: boolean;
  /** Unix seconds until the sender can restore a deleted message. */
  restorableUntil?: number;
  restored?: boolean;
  removedByAdmin?: boolean;
}

export type DeleteScope = 'me' | 'everyone';

export type ActivePanel = 'chat' | 'settings' | 'new-chat' | 'profile';

const PAGE_SIZE = 100;

const Index = () => {
  const [selectedChat, setSelectedChat] = useState<Chat | null>(null);
  const location = useLocation();
  const navigate = useNavigate();
  const preview = import.meta.env.DEV && location.pathname === "/preview";
  const accountId = useContext(AccountIdContext);
  const {fetch} = useAxios();
  const {toast} = useToast();
  const [busy, setBusy] = useState(false);
  const mutation = useRef(false);
  const generation = useRef(0);
  const refreshPending = useRef(false);
  const receiptSent = useRef<Record<string,string>>({});
  const visibleChat = useRef<string | null>(null);
  const fmt = (value: number | string) => typeof value === "number" ? value ? new Date(value * 1000).toLocaleTimeString([], {hour:"2-digit",minute:"2-digit"}) : "" : value;
  const eventStream = useRef<EventSource | null>(null);
  useEffect(() => {
    if (preview) return;
    const base = (import.meta.env.VITE_API_BASE_URL || "/api").replace(/\/$/, "");
    const stream = new EventSource(base + "/events?v=2", { withCredentials: true });
    eventStream.current = stream;
    return () => { stream.close(); eventStream.current = null; };
  }, [preview]);
  const [editProfile, setEditProfile] = useState(false);
  const [activePanel, setActivePanel] = useState<ActivePanel>(() => location.pathname === '/settings' ? 'settings' : location.pathname === '/profile' ? 'profile' : location.pathname === '/new-chat' ? 'new-chat' : 'chat');
  useEffect(()=>{
    if(preview)return;
    let stopped=false,busy=false,queued=false;
    const check=async()=>{if(stopped)return;if(busy){queued=true;return;}busy=true;try{const session=await fetch("/auth/get-session");if(stopped||session.status!==200)return;const result=await fetch("/calls");if(stopped||result.status!==200)return;const incoming=result.data.find(c=>c.status==="ringing"&&c.callee===session.data.id);if(incoming)navigate("/call?"+new URLSearchParams({id:incoming.id}));}finally{busy=false;if(queued&&!stopped){queued=false;void check();}}};
    const stream = eventStream.current;
    if (!stream) return;
    stream.addEventListener("change",check);stream.addEventListener("open",check);
    const timer=window.setInterval(()=>{if(stream.readyState!==EventSource.OPEN)void check();},5000);
    void check();return()=>{stopped=true;stream.removeEventListener("change",check);stream.removeEventListener("open",check);window.clearInterval(timer);};
  },[preview,fetch,navigate]);
  useEffect(() => {
    // Protected already confirmed this account. Avoid a redundant session
    // request whose transient failure could leave encrypted preview preparation
    // waiting forever for e2ee.start().
    if (!preview && accountId) void e2ee.start(String(accountId));
  }, [preview, accountId]);
  const [chats, setChats] = useState<Chat[]>(() => preview ? mockChats : []);
  const [chatLoad, setChatLoad] = useState<LoadState>(() => preview ? readyLoad : initialLoad);
  const [historyLoads, setHistoryLoads] = useState<Record<string, LoadState>>({});
  const requests = useRef(createLatestRequests());
  // Protected keys this component by account. Invalidate outstanding work on unmount
  // (also handles StrictMode's effect replay), so no late response can commit.
  useEffect(() => {
    const gate = requests.current;
    return () => { gate.invalidate(); generation.current++; };
  }, []);
  const [histories, setHistories] = useState<Record<string, Message[]>>(() => preview ? Object.fromEntries(mockChats.map(c => [c.id, [{ id: c.id + '-initial', text: c.lastMessage, timestamp: c.timestamp, isOwn: false, status: 'read' }]])) : {});
  visibleChat.current = activePanel === "chat" ? selectedChat?.id || null : null;
  const { refreshAppearance } = useTheme();
  useEffect(() => { if (!preview && accountId) void refreshAppearance(); }, [preview, accountId, refreshAppearance]);
  const [drafts, setDrafts] = useState(() => readDrafts(accountId));
  useEffect(() => {
    saveDrafts(accountId, drafts);
  }, [accountId, drafts]);
  const draft = selectedChat ? drafts.get(selectedChat.id) : undefined;
  const updateDraft = (change: Partial<ChatDraft>) => {
    if (!selectedChat) return;
    const id = selectedChat.id;
    setDrafts(previous => {
      const next = new Map(previous);
      const updated = { text: "", ...previous.get(id), ...change };
      if (updated.text || updated.replyId) next.set(id, updated);
      else next.delete(id);
      return next;
    });
  };

  const [outbox, setOutbox] = useState<Record<string, Message[]>>({});
  const confirmedHistory = selectedChat ? histories[selectedChat.id] : undefined;
  const pendingOutbox = selectedChat ? outbox[selectedChat.id] : undefined;
  const rawMessages = useMemo(() => {
    const confirmed = confirmedHistory || [];
    if (!pendingOutbox?.length) return confirmed;
    const seen = new Set(confirmed.map(m => m.clientId).filter(Boolean));
    const waiting = pendingOutbox.filter(m => !seen.has(m.clientId));
    return waiting.length ? [...confirmed, ...waiting] : confirmed;
  }, [confirmedHistory, pendingOutbox]);
  const historyLoad = preview ? readyLoad : selectedChat ? historyLoads[selectedChat.id] ?? initialLoad : initialLoad;
  const expiring = rawMessages.some(m => m.expiresAt);
  const [clock, setClock] = useState(() => Math.floor(Date.now() / 1000));
  useEffect(() => {
    if (!expiring) return;
    setClock(Math.floor(Date.now() / 1000));
    const timer = window.setInterval(() => setClock(Math.floor(Date.now() / 1000)), 15000);
    return () => window.clearInterval(timer);
  }, [expiring]);
  // Disappearing messages leave the screen on time, before the server's sweep.
  const messages = expiring ? rawMessages.filter(m => !m.expiresAt || m.expiresAt > clock) : rawMessages;
  const updatePrefs = useChatPrefs(preview);
  const refreshChats = useCallback(async () => {
    const gate = requests.current;
    const token = gate.begin("chats");
    const current = () => gate.current("chats", token);
    setChatLoad(beginLoad);
    let next: Chat[];
    try {
      const {status,data} = await fetch("/chats");
      if(status !== 200 || !Array.isArray(data)) throw Error("Chats unavailable");
      next = await withPreparationDeadline(e2ee.decryptPreviews(data.map(c => ({...c,timestamp:fmt(c.timestamp)}))));
    } catch {
      if (current()) setChatLoad(failLoad);
      return null;
    }
    // A caller that just created a chat can use its successful response, but
    // only the latest list request may replace displayed data or send receipts.
    if (!current()) return next;
    setChats(next);
    setChatLoad(readyLoad);
    // Acknowledge receipt of conversation metadata, not reading message bodies.
    const pending = next.filter(c=>c.pendingDelivery);
    if(pending.length && !document.hidden){
      await fetch("/receipts/delivery",{method:"PUT",data:{receipts:pending.map(c=>({chatId:c.id,messageId:c.pendingDelivery}))}});
    }
    return next;
  }, [fetch]);
  useEffect(() => {
    const reload = () => { void refreshChats(); };
    window.addEventListener(CHATS_CHANGED, reload);
    return () => window.removeEventListener(CHATS_CHANGED, reload);
  }, [refreshChats]);
  const [historyStart, setHistoryStart] = useState<Record<string, string>>({});
  const expanded = useRef<{ chatId: string; oldest: string } | null>(null);
  type HistoryPage = { kind: "ok"; messages: Message[] } | { kind: "denied" | "error" };
  const fetchPage = useCallback(async (id: string, before?: string): Promise<HistoryPage> => {
    const path = "/chats/" + encodeURIComponent(id) + "/messages";
    try {
      const { status, data } = await fetch(path, { params: before ? { before } : undefined });
      if (status === 403 || status === 404) return { kind: "denied" };
      if (status !== 200 || !Array.isArray(data)) return { kind: "error" };
      const messages = await e2ee.decryptMessages(id, data.map(message => ({ ...message, sentAt: message.timestamp, timestamp: fmt(message.timestamp) }))) as Message[];
      return { kind: "ok", messages };
    } catch { return { kind: "error" }; }
  }, [fetch]);

  const forgetHistory = useCallback((id: string) => {
    requests.current.cancel("history:" + id);
    setHistories(prev=>{const next={...prev};delete next[id];return next});
    setHistoryLoads(prev=>{const next={...prev};delete next[id];return next});
    setHistoryStart(prev=>{const next={...prev};delete next[id];return next});
    if (expanded.current?.chatId === id) expanded.current = null;
    setSelectedChat(prev => prev?.id === id ? null : prev);
    if (visibleChat.current === id) toast({title:"You no longer have access to this conversation"});
  }, [toast]);

  const loadEarlier = async () => {
    if (!selectedChat || !messages.length) return;
    const id = selectedChat.id;
    const before = messages[0].id;
    const version = generation.current;
    // Keep the boundary message while a simultaneous live refresh adds new rows.
    expanded.current = { chatId: id, oldest: before };
    const result = await fetchPage(id, before);
    if (version !== generation.current || visibleChat.current !== id) return;
    if (result.kind === "denied") { forgetHistory(id); return; }
    if (result.kind !== "ok") {
      toast({ title: "Couldn’t load earlier messages", description: "Try again.", variant: "destructive" });
      return;
    }
    const page = result.messages;
    const oldest = page[0]?.id ?? before;
    expanded.current = { chatId: id, oldest };
    if (page.length < PAGE_SIZE) setHistoryStart(previous => ({ ...previous, [id]: oldest }));
    setHistories(previous => {
      const current = previous[id];
      if (current?.[0]?.id !== before) return previous;
      return { ...previous, [id]: [...page, ...current] };
    });
  };

  const refreshMessages = useCallback(async (id: string) => {
    const version = generation.current;
    const key = "history:" + id;
    const gate = requests.current;
    const token = gate.begin(key);
    const current = () => version === generation.current && gate.current(key, token);
    const updateLoad = (change: (previous: LoadState) => LoadState) =>
      setHistoryLoads(previous => ({ ...previous, [id]: change(previous[id] ?? initialLoad) }));
    updateLoad(beginLoad);
    const applyFailure = (result: HistoryPage) => {
      if (result.kind === "denied") forgetHistory(id);
      else updateLoad(failLoad);
    };
    const result = await fetchPage(id);
    if (!current()) return;
    if (result.kind !== "ok") { applyFailure(result); return; }
    const data = result.messages;
    // Refresh edits, flags and deletions throughout the open history window.
    const pages = [data];
    let page = data;
    while (page.length === PAGE_SIZE && expanded.current?.chatId === id &&
           BigInt(page[0].id) > BigInt(expanded.current.oldest)) {
      const earlier = await fetchPage(id, page[0].id);
      if (!current()) return;
      if (earlier.kind !== "ok") { applyFailure(earlier); return; }
      if (earlier.messages.length && BigInt(earlier.messages[0].id) >= BigInt(page[0].id)) {
        updateLoad(failLoad);
        refreshPending.current = true;
        return;
      }
      pages.push(earlier.messages);
      page = earlier.messages;
    }
    const loaded = pages.reverse().flat();
    if (page.length < PAGE_SIZE && loaded.length) {
      setHistoryStart(previous => ({ ...previous, [id]: loaded[0].id }));
    }
    const oldest = expanded.current?.chatId === id ? expanded.current.oldest : undefined;
    const visible = oldest ? loaded.filter(message => BigInt(message.id) >= BigInt(oldest)) : loaded;
    setHistories(previous => ({ ...previous, [id]: visible }));
    updateLoad(() => readyLoad);
    const incoming = data.filter(m=>!m.isOwn).at(-1);
    if(incoming && !document.hidden && visibleChat.current===id && receiptSent.current[id]!==incoming.id){
      const ack=await fetch("/chats/"+encodeURIComponent(id)+"/receipt",{method:"PUT",data:{messageId:incoming.id,read:true}});
      if(ack.status===200 && current())receiptSent.current[id]=incoming.id;
    }
  }, [fetch, fetchPage, forgetHistory]);
  // A recovery key was entered: older messages can now be decrypted.
  useEffect(() => {
    const again = () => { void refreshChats(); if (visibleChat.current) void refreshMessages(visibleChat.current); };
    window.addEventListener("bliss:e2ee-restored", again);
    return () => window.removeEventListener("bliss:e2ee-restored", again);
  }, [refreshChats, refreshMessages]);
  useEffect(() => {
    if(preview) return;
    let stopped=false, running=false, queued=false;
    const tick=async()=>{
      if(stopped)return;
      if(mutation.current){refreshPending.current=true;return;}
      if(running){queued=true;return;}
      running=true;
      try{do{
        queued=false;
        await Promise.all([
          refreshChats(),
          !document.hidden && selectedChat && !stopped && !mutation.current ? refreshMessages(selectedChat.id) : undefined,
        ]);
      }while(queued&&!stopped&&!mutation.current);}
      finally{running=false;}
    };
    // Typed message events patch the open conversation in place; anything the
    // patch cannot apply safely falls back to a full refresh.
    type MessageEvent2={chat:string;op:"new"|"edit"|"delete"|"restore"|"hide"|"react";id:string;message?:Omit<Message,"timestamp">&{timestamp:number}};
    let chain=Promise.resolve();
    const onMessage=(e:MessageEvent)=>{
      if(stopped)return;
      let parsed:MessageEvent2;
      try{parsed=JSON.parse(e.data);}catch{refreshPending.current=true;return;}
      chain=chain.then(async()=>{
        let d=parsed;
        if(d.message?.system?.startsWith("security:"))e2ee.invalidate(d.chat);
        if(d.message&&(d.message.e2ee||d.message.replyTo?.e2ee))d={...d,message:(await e2ee.decryptMessages(d.chat,[d.message]))[0]};
        applyMessage(d);
      }).catch(()=>{refreshPending.current=true;});
    };
    const applyMessage=(d:MessageEvent2)=>{
      if(stopped)return;
      if(mutation.current||running){refreshPending.current=true;if(running)queued=true;return;}
      const open=selectedChat&&d.chat===selectedChat.id&&!document.hidden?selectedChat.id:null;
      if(open){
        let applied=true;
        setHistories(prev=>{
          const cur=prev[open];
          if(!cur){applied=false;return prev;}
          if(d.op==="hide")return {...prev,[open]:cur.filter(m=>m.id!==d.id)};
          if(!d.message){applied=false;return prev;}
          const m:Message={...d.message,sentAt:d.message.timestamp,timestamp:fmt(d.message.timestamp)};
          const i=cur.findIndex(x=>x.id===m.id);
          if(i>=0){const next=[...cur];next[i]=m;return {...prev,[open]:next};}
          if(d.op==="new"&&(!cur.length||BigInt(m.id)>BigInt(cur[cur.length-1].id)))return {...prev,[open]:[...cur,m]};
          applied=false;return prev;
        });
        if(!applied){void tick();return;}
        if(d.op==="new"&&d.message&&!d.message.isOwn&&visibleChat.current===open&&receiptSent.current[open]!==d.id){
          void fetch("/chats/"+encodeURIComponent(open)+"/receipt",{method:"PUT",data:{messageId:d.id,read:true}}).then(ack=>{if(ack.status===200)receiptSent.current[open]=d.id;});
        }
      }
      void refreshChats();
    };
    const stream = eventStream.current;
    if (!stream) return;
    const keysChanged=()=>e2ee.invalidate();
    stream.addEventListener("change",keysChanged);
    stream.addEventListener("change",tick);
    stream.addEventListener("open",tick);
    stream.addEventListener("message",onMessage as EventListener);
    const visible=()=>{if(!document.hidden)void tick();};
    document.addEventListener("visibilitychange",visible);
    const timer=window.setInterval(()=>{if(stream.readyState!==EventSource.OPEN || refreshPending.current){refreshPending.current=false;void tick();}},5000);
    void tick();
    return()=>{stopped=true;stream.removeEventListener("change",keysChanged);stream.removeEventListener("change",tick);stream.removeEventListener("open",tick);stream.removeEventListener("message",onMessage as EventListener);document.removeEventListener("visibilitychange",visible);window.clearInterval(timer);generation.current++;};
  }, [preview,selectedChat?.id,activePanel,refreshChats,refreshMessages,fetch]);
  const run = async (fn:()=>Promise<boolean>) => {
    if(mutation.current) return false;
    mutation.current=true;generation.current++;setBusy(true);
    try {return await fn();} catch {toast({title:"Request failed",variant:"destructive"});return false;}
    finally {mutation.current=false;refreshPending.current=true;setBusy(false);}
  };
  const requestFailed = () => {toast({title:"Unable to save changes",description:"Check your connection and try again.",variant:"destructive"});return false;};
  const createDirect = async (email:string,groupName?:string) => run(async()=>{
    const {status,data}=await fetch(groupName?"/groups":"/chats",{method:"POST",data:groupName?{name:groupName,emails:email.split(",")}:{email}});
    if(status!==200){toast({title:groupName?"Check the group name and member emails":"Contact unavailable",description:"Check the registered email address.",variant:"destructive"});return false;}
    const rows=await refreshChats();const contact=rows?.find(c=>c.id===data.id);
    if(!contact)return requestFailed();handleContactSelect(contact);return true;
  });
  const updateMessages = async (next: Message[]) => {
    if (!selectedChat) return false;
    const id = selectedChat.id;
    if(!preview) return run(async()=>{
      const removed=messages.find(m=>!next.some(n=>n.id===m.id));
      const edited=next.find(n=>messages.some(m=>m.id===n.id&&m.text!==n.text));
      if(!removed&&!edited){
        const changed=next.find(n=>messages.some(m=>m.id===n.id && (!!m.pinned!==!!n.pinned || !!m.bookmarked!==!!n.bookmarked)));
        if(!changed)return false;
        const old=messages.find(m=>m.id===changed.id)!;
        const data=!!old.pinned!==!!changed.pinned?{pinned:!!changed.pinned}:{bookmarked:!!changed.bookmarked};
        const {status}=await fetch("/chats/"+encodeURIComponent(id)+"/messages/"+encodeURIComponent(changed.id)+"/flags",{method:"PUT",data});
        if(status!==200)return requestFailed();await refreshMessages(id);return true;
      }
      const target=removed||edited!;
      const path="/chats/"+encodeURIComponent(id)+"/messages/"+encodeURIComponent(target.id);
      const patch=async(force:boolean)=>{const info=target.attachment?.e2ee?.info;const env=await e2ee.encrypt(id,{t:target.text,...(info?{f:info}:{}),...(target.fx?{x:target.fx}:{})},force);return fetch(path,{method:"PATCH",data:env?{e2ee:env}:{text:target.text}});};
      let res;
      try{res=removed?await fetch(path,{method:"DELETE"}):await patch(false);if(!removed&&res.status===400&&["E2EE_REQUIRED","INVALID_ENVELOPE"].includes(res.data?.code))res=await patch(true);}
      catch{toast({title:"Edit not saved",description:"Couldn't encrypt it on this browser.",variant:"destructive"});return false;}
      const {status}=res;
      if(status!==200)return requestFailed();await refreshMessages(id);await refreshChats();return true;
    });
    setHistories(prev => ({...prev, [id]: next}));
    const last = next[next.length - 1];
    setChats(prev => prev.map(c => c.id === id ? {...c, lastMessage: last?.text || 'Start a conversation...', timestamp: last?.timestamp || ''} : c));
    return true;
  };

  const deleteSelection = async (scope: DeleteScope | "clear", ids: string[]) => {
    if (!selectedChat || !messages.length) return false;
    const id = selectedChat.id;
    if (preview) {
      const remaining = scope === "clear" ? messages.slice(messages.findIndex(m => m.id === ids[0]) + 1) : messages.flatMap(m => !ids.includes(m.id) ? [m] :
        scope === "me" ? [] : [{ ...m, deleted: true, text: "", attachment: undefined, pinned: false }]);
      setHistories(prev => ({ ...prev, [id]: remaining }));
      setChats(prev => prev.map(c => c.id === id ? { ...c, lastMessage: remaining.at(-1)?.text || "", timestamp: remaining.at(-1)?.timestamp || "" } : c));
      return true;
    }
    return run(async () => {
      const data = scope === "clear" ? { scope, through: ids[0] } : { scope, ids };
      const result = await fetch("/chats/" + encodeURIComponent(id) + "/delete-messages", { method: "POST", data });
      if (result.status !== 200) return requestFailed();
      if (scope === "clear") expanded.current = null;
      await refreshMessages(id);
      await refreshChats();
      return true;
    });
  };

  const deleteMessage = async (messageId: string, scope: DeleteScope) => {
    if (!selectedChat) return false;
    const id = selectedChat.id;
    if (preview) {
      setHistories(prev => ({...prev, [id]: (prev[id] || []).flatMap(m => m.id !== messageId ? [m] : scope === "me" ? [] : [{...m, text: "", deleted: true, attachment: undefined, replyTo: undefined, pinned: false, restorableUntil: Math.floor(Date.now() / 1000) + 86400}])}));
      return true;
    }
    return run(async () => {
      const {status, data} = await fetch("/chats/" + encodeURIComponent(id) + "/messages/" + encodeURIComponent(messageId) + (scope === "me" ? "?scope=me" : ""), {method: "DELETE"});
      if (status === 403 && data?.code === "DELETE_WINDOW_EXPIRED") {
        toast({title: "Too late to delete for everyone", description: "Messages can be deleted for everyone up to 60 hours after sending. You can still delete it for yourself."});
        return false;
      }
      if (status !== 200) return requestFailed();
      await refreshMessages(id); await refreshChats(); return true;
    });
  };

  const restoreMessage = async (messageId: string) => {
    if (!selectedChat) return false;
    const id = selectedChat.id;
    if (preview) {
      setHistories(prev => ({...prev, [id]: (prev[id] || []).map(m => m.id === messageId ? {...m, deleted: false, restored: true, restorableUntil: undefined} : m)}));
      return true;
    }
    return run(async () => {
      const {status} = await fetch("/chats/" + encodeURIComponent(id) + "/messages/" + encodeURIComponent(messageId) + "/restore", {method: "POST"});
      if (status === 404) {
        toast({title: "Can’t restore this message", description: "Messages can be restored for 24 hours after deleting."});
        await refreshMessages(id);
        return false;
      }
      if (status !== 200) return requestFailed();
      await refreshMessages(id); await refreshChats(); return true;
    });
  };

  const addMessage = async (text: string, replyTo?: Message["replyTo"], fx?: MessageFx) => {
    if(!selectedChat)return false;
    if(!preview)return sendTo(selectedChat.id,text,replyTo,undefined,fx);
    const newMessage: Message = {
      id: crypto.randomUUID(),
      text,
      fx,
      replyTo,
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }),
      sentAt: Math.floor(Date.now()/1000),
      isOwn: true,
      status: 'sent'
    };
    return updateMessages([...messages, newMessage]);
  };

  // Sending is optimistic: the message shows at once as a pending bubble (clock),
  // the composer is free for the next one, and the server confirms it, or it
  // shows "Not sent" with a retry. Each message carries a clientId, so a retry
  // after an uncertain send can never post it twice.
  const patchOutbox = useCallback((chat: string, clientId: string, change: Partial<Message> | null) => setOutbox(prev => {
    const list = prev[chat] || [];
    const next = change ? list.map(m => m.clientId === clientId ? { ...m, ...change } : m) : list.filter(m => m.clientId !== clientId);
    return { ...prev, [chat]: next };
  }), []);
  const deliver = async (chat: string, m: Message) => {
    if (!m.clientId) return;
    patchOutbox(chat, m.clientId, { status: 'pending', sendUncertain: undefined });
    const post = async (force: boolean) => {
      const env = await e2ee.encrypt(chat, { t: m.text, ...(m.card ? { c: m.card } : {}), ...(m.fx ? { x: m.fx } : {}) }, force);
      return fetch("/chats/" + encodeURIComponent(chat) + "/messages", { method: "POST", timeout: 30000, data: {
        ...(env ? { e2ee: env } : { text: m.text, ...(m.card ? { card: m.card } : {}), ...(m.fx ? { fx: m.fx } : {}) }),
        ...(m.replyTo ? { replyId: m.replyTo.id } : {}), clientId: m.clientId } });
    };
    let res;
    try { res = await post(false); if (res.status === 400 && ["E2EE_REQUIRED", "INVALID_ENVELOPE"].includes(res.data?.code)) res = await post(true); }
    catch {
      patchOutbox(chat, m.clientId, { status: 'failed' });
      toast({ title: "Message not sent", description: "Couldn't encrypt it on this browser. Reload and try again.", variant: "destructive" });
      return;
    }
    if (res.status !== 201 && res.status !== 200) {
      // Status 0: no answer, so it may have arrived. Retrying is still safe.
      patchOutbox(chat, m.clientId, { status: 'failed', sendUncertain: res.status === 0 || undefined });
      return;
    }
    patchOutbox(chat, m.clientId, { status: 'sent' });
    refreshPending.current = true;
    void refreshMessages(chat);
    void refreshChats();
  };
  const sendTo = (id:string,text:string,replyTo?:Message["replyTo"],card?:Card,fx?:MessageFx) => {
    const clientId = crypto.randomUUID().replace(/-/g, "");
    const now = new Date();
    const local: Message = { id: "local-" + clientId, clientId, text, card, fx, replyTo, isOwn: true, status: 'pending',
      timestamp: now.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }), sentAt: Math.floor(now.getTime() / 1000) };
    setOutbox(prev => ({ ...prev, [id]: [...(prev[id] || []), local] }));
    void deliver(id, local);
    return Promise.resolve(true);
  };
  const outboxRef = useRef(outbox);
  outboxRef.current = outbox;
  useEffect(() => {
    const act = (e: Event) => {
      const { chat, clientId, action } = (e as CustomEvent<{ chat?: string; clientId: string; action: "retry" | "discard" }>).detail;
      const owner = chat || Object.keys(outboxRef.current).find(c => outboxRef.current[c]?.some(m => m.clientId === clientId));
      const m = owner ? outboxRef.current[owner]?.find(x => x.clientId === clientId) : undefined;
      if (!owner || !m || m.status !== 'failed') return;
      if (action === "discard") patchOutbox(owner, clientId, null);
      else void deliver(owner, m);
    };
    window.addEventListener(OUTBOX_EVENT, act);
    return () => window.removeEventListener(OUTBOX_EVENT, act);
  });
  // Once the history holds the confirmed copy, the pending bubble is no longer needed.
  useEffect(() => {
    setOutbox(prev => {
      let changed = false;
      const next: Record<string, Message[]> = {};
      for (const [chat, list] of Object.entries(prev)) {
        const confirmed = new Set((histories[chat] || []).map(m => m.clientId).filter(Boolean));
        next[chat] = list.filter(m => !(m.clientId && confirmed.has(m.clientId)));
        if (next[chat].length !== list.length) changed = true;
      }
      return changed ? next : prev;
    });
  }, [histories]);
  // Opens a chat by id (from Contact info); a just-created chat appears after a refresh.
  const pendingOpen = useRef<string | null>(null);
  // A completed call carries only a server-confirmed chat ID in local router
  // state. Resolve it against the authenticated list (never fetch arbitrary
  // history), and consume the handoff so reload/back cannot reopen it later.
  const returnState = location.state as { callReturnChatId?: unknown; callReturnAccountId?: unknown } | null;
  const callReturn = useRef<string | null>(!preview && accountId && returnState?.callReturnAccountId === accountId &&
    typeof returnState.callReturnChatId === "string" ? returnState.callReturnChatId : null);
  useEffect(() => {
    if (returnState?.callReturnChatId !== undefined)
      navigate(location.pathname + location.search, { replace: true, state: null });
  }, [returnState, location.pathname, location.search, navigate]);
  useLayoutEffect(() => {
    const id = callReturn.current;
    if (!id) return;
    if (activePanel !== "chat" || selectedChat) { callReturn.current = null; return; }
    if (!chatLoad.hasSnapshot || chatLoad.pending || chatLoad.failed) return;
    callReturn.current = null;
    const contact = chats.find(c => c.id === id);
    if (contact) selectConversation(contact);
    // Only consume an authenticated, settled list; selectConversation works
    // with the current render and explicitly clears a pending handoff.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [activePanel, chatLoad, chats, selectedChat]);
  useEffect(() => {
    const id = pendingOpen.current;
    const c = id ? chats.find(x => x.id === id) : undefined;
    if (c) { pendingOpen.current = null; selectConversation(c); }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [chats]);
  useEffect(() => {
    const open = (e: Event) => { const id = (e as CustomEvent<{ id: string }>).detail?.id; if (id) { setActivePanel('chat'); openChatById(id); } };
    window.addEventListener(OPEN_CHAT, open);
    return () => window.removeEventListener(OPEN_CHAT, open);
  });
  const openChatById = (id: string) => {
    callReturn.current = null;
    const c = chats.find(x => x.id === id);
    if (c) selectConversation(c); else { pendingOpen.current = id; void refreshChats(); }
  };
  const selectConversation = (contact: Chat | null) => {
    callReturn.current = null;
    const previousId = expanded.current?.chatId;
    if (previousId && previousId !== contact?.id) {
      expanded.current = null;
      setHistories(previous => ({
        ...previous,
        [previousId]: previous[previousId].slice(-PAGE_SIZE),
      }));
    }
    if (selectedChat?.id !== contact?.id) generation.current++;
    setSelectedChat(contact);
  };

  const handleContactSelect = (contact: Chat) => {
    if (!preview && contact.markedUnread) void updatePrefs(contact, { unread: false }, true);
    selectConversation(contact);
    setActivePanel('chat');
    if(!preview)return;
    setChats(prev => prev.some(c => c.id === contact.id)
      ? prev.map(c => c.id === contact.id ? {...c, unreadCount: 0} : c)
      : [{...contact, unreadCount: 0}, ...prev]);
  };

  const alerts = useMessageAlerts(accountId, chats, visibleChat.current, handleContactSelect);
  const renderMainContent = () => {
    switch (activePanel) {
      case 'settings':
        return <SettingsPanel alerts={alerts} onBack={() => setActivePanel('chat')} onPanelChange={panel => {
          setEditProfile(panel === 'profile');
          setActivePanel(panel);
        }} />;
      case 'profile':
        return <ProfilePanel startEditing={editProfile} onBack={() => setActivePanel(editProfile ? 'settings' : 'chat')} />;
      case 'new-chat':
        return <NewChatPanel preview={preview} onCreateDirect={createDirect} busy={busy} onContactSelect={handleContactSelect} onBack={() => setActivePanel('chat')} />;
      default:
        return (
          <ChatArea onBack={() => selectConversation(null)} key={selectedChat?.id || "empty"} onOpenChat={openChatById} onSendCard={preview ? undefined : card => selectedChat ? sendTo(selectedChat.id, "", undefined, card) : false}
            selectedChat={chats.find(chat => chat.id === selectedChat?.id) ?? selectedChat}
            messages={messages}
            chatLoad={chatLoad}
            historyLoad={historyLoad}
            onRetryChats={() => { if (!preview && !mutation.current) void refreshChats(); }}
            onRetryHistory={() => { if (!preview && selectedChat && !mutation.current) void refreshMessages(selectedChat.id); }}
            onLoadEarlier={!preview && selectedChat && messages.length >= PAGE_SIZE &&
              historyStart[selectedChat.id] !== messages[0].id ? loadEarlier : undefined}
            draft={draft}
            onDraftChange={updateDraft}
            onPatchMessage={(messageId, patch) => { const open = selectedChat?.id; if (open) setHistories(prev => ({...prev, [open]: (prev[open] || []).map(m => m.id === messageId ? {...m, ...patch} : m)})); }}
            onSendMessage={async (text, reply, fx) => {
              const sent = await addMessage(text, reply, fx);
              if (sent && selectedChat) {
                setDrafts(previous => {
                  if (previous.get(selectedChat.id) !== draft) return previous;
                  const next = new Map(previous);
                  next.delete(selectedChat.id);
                  return next;
                });
              }
              return sent;
            }}
            onMessagesChange={updateMessages}
            onDeleteSelection={deleteSelection} onDeleteMessage={deleteMessage}
            onRestoreMessage={restoreMessage}
            chats={chats}
            busy={busy}
            preview={preview}
            onForward={async (id, text, card) => {
              if(!preview)return sendTo(id,text,undefined,card);
              const message: Message = {id: crypto.randomUUID(), text, card, timestamp: new Date().toLocaleTimeString([], {hour: "2-digit", minute: "2-digit"}), sentAt: Math.floor(Date.now()/1000), isOwn: true, status: "sent"};
              setHistories(prev => ({...prev, [id]: [...(prev[id] || []), message]}));
              setChats(prev => prev.map(c => c.id === id ? {...c, lastMessage: text, timestamp: message.timestamp} : c));
              return true;
            }}
            onPanelChange={panel => { setEditProfile(false); setActivePanel(panel); }}
          />
        );
    }
  };

  // Continue the same screen that covered the initial auth/JS preparation,
  // until the first chat list is decrypted or a failure needs user attention.
  if (!preview && activePanel === "chat" && needsPreparation(chatLoad)) return <GlobalLoader />;

  return (
    <div className="h-[100dvh] overflow-hidden bg-background">
      <EffectLayer />
      <SidebarProvider className="!min-h-0 h-full overflow-hidden">
        <div className="flex w-full h-full min-h-0 overflow-hidden">
          <AppSidebar 
            selectedChat={selectedChat}
            chatLoad={chatLoad}
            onRetryChats={() => { if (!preview && !mutation.current) void refreshChats(); }}
            onChatSelect={handleContactSelect}
            onChatPrefs={preview ? undefined : updatePrefs}
            onOpenStarred={preview ? undefined : (chatId, messageId) => {
              setEditProfile(false); setActivePanel('chat'); openChatById(chatId);
              jumpToMessage(messageId, () => toast({ title: "Scroll up to find this message", description: "It's older than the messages loaded in the chat." }));
            }}
            chats={chats.map(chat => {
              const saved = drafts.get(chat.id);
              const draftPreview = saved?.text.trim() || (saved?.replyId ? "Reply" : "");
              return draftPreview ? { ...chat, draftPreview } : chat;
            })}
            activePanel={activePanel}
            onPanelChange={panel => { setEditProfile(false); setActivePanel(panel); }}
          />
          <main className={`flex-1 min-w-0 min-h-0 overflow-hidden flex-col md:flex ${!selectedChat && activePanel === 'chat' ? 'hidden' : 'flex'}`}>
            {renderMainContent()}
          </main>
        </div>
      </SidebarProvider>
    </div>
  );
};

export default Index;
