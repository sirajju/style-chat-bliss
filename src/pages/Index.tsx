import { useChatViewport } from "@/hooks/use-chat-viewport";
import { useAndroidBack } from "@/hooks/use-android-back";
import { API_BASE } from "@/lib/api-base";
import { withAccount } from "@/lib/accounts";
import { abortOutgoing, settleOutgoing, visibleOutgoing, type BeginOutgoing, type OutgoingMessage } from "@/lib/outgoing";
import { useMessageAlerts } from "@/hooks/use-message-alerts";
import { clearNativePush } from "@/lib/android-push";
import { CHATS_CHANGED, useChatPrefs } from "@/components/ChatPrefsMenu";
import { jumpToMessage } from "@/components/StarredMessages";
import { OPEN_CHAT, SEND_CARD, cardLabel, isN58Card, validateN58Card, type Card, type SendCardRequest } from "@/lib/cards";
import { RESET_NOTICE, RESET_NOTICE_KEY, finishAccountReset } from "@/lib/account-reset";
import { ACCOUNT_NOTICE_KEY } from "@/lib/accounts";
import { indexDecryptedMessages, removeChatFromSearchIndex } from "@/lib/local-search";
import { NativeShareTray, type SharedAttachments } from "@/components/android/NativeShareTray";
import { clearNativeShares, type NativeShareContent } from "@/lib/android-media-picker";
import { getAppLockConfig } from "@/lib/app-lock";
import { AppLockGate } from "@/components/security/AppLockGate";
import { e2ee } from "@/lib/e2ee-client";
import type { Envelope } from "@/lib/e2ee";
import { sendKept } from "@/lib/e2ee-send";
import { beginLoad, createLatestRequests, failLoad, initialLoad, needsPreparation, readyLoad, withPreparationDeadline, type LoadState } from "@/lib/chat-load-state";
import { SYNC_PAGE, applyMessageEvent, applyReceipt, blocksCatchUp, compareIds, eachLimited, groupByChat, mapServerRow, mergeNewestPage, parseReceipt, parseSyncPage, removeRows, syncProgress, timeLabel, upsertRows, type ReceiptEvent } from "@/lib/message-sync";
import { forgetStoredChat, loadMessages, putMessages, removeMessages, type StoredRow } from "@/lib/message-store";
import { Button } from "@/components/ui/button";

import { SidebarProvider } from "@/components/ui/sidebar";
import { AppNav } from "@/components/AppNav";
import { CallsPanel } from "@/components/CallsPanel";
import { AppSidebar } from "@/components/AppSidebar";
import { ChatArea } from "@/components/ChatArea";
import { QuickChatSwitcher } from "@/components/QuickChatSwitcher";
import { useOutbox } from "@/hooks/use-outbox";
import { useMessageReminders } from "@/hooks/use-message-reminders";
import { MessageReminders, type ReminderView } from "@/components/MessageReminders";
import { reminderEligible, type MessageReminder } from "@/lib/reminders";
import { isQuickChatShortcut } from "@/lib/quick-chat-switcher";
import GlobalLoader from "@/components/GlobalLoader";
import { SettingsPanel } from "@/components/SettingsPanel";
import { NewChatPanel } from "@/components/NewChatPanel";
import { ProfilePanel } from "@/components/ProfilePanel";
import { AccountIdContext } from "@/auth/Protected";
import { EmojiHistoryProvider } from "@/contexts/EmojiHistoryContext";
import { clearAccountDrafts, readDrafts, saveDrafts, type ChatDraft } from "@/lib/chat-drafts";
import { clearAllStickerUsage } from "@/lib/sticker-usage";
import { useContext, useState, useEffect, useLayoutEffect, useRef, useCallback } from "react";
import { useTheme } from "@/contexts/ThemeContext";
import type { Reaction } from "@/lib/reactions";
import { isReadOnlyChat, READ_ONLY_CHAT_MESSAGE } from "@/lib/bliss-notes";
import { readQuickReaction, saveQuickReaction, type QuickReactionPreference } from "@/lib/quick-reaction";
import type { MessageFx } from "@/lib/message-fx";
import { EffectLayer } from "@/components/effects/SendEffects";
import { mockChats } from "@/components/AppSidebar";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { useNavigate, useLocation } from "react-router-dom";
import { NotificationAsk } from "@/components/NotificationAsk";
import { detectPlatform } from "@/lib/platform";

export interface Chat {
  group?: boolean;
  self?: boolean;
  id: string;
  name: string;
  avatar: string;
  lastMessage: string;
  lastSenderName?: string;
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
  /** The Bliss system chat: only Bliss posts here. */
  official?: boolean;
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
  /** Sent as a forward (encrypted payload key "fw"). */
  forwarded?: boolean;
  id: string;
  text: string;
  timestamp: string;
  isOwn: boolean;
  status: 'sent' | 'delivered' | 'read';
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
    /** Photo sent in HD (encrypted media info `hd`). */
    hd?: boolean;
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

export type ActivePanel = 'chat' | 'calls' | 'settings' | 'new-chat' | 'profile';

const PAGE_SIZE = 100;

const Index = () => {
  const [selectedChat, setSelectedChat] = useState<Chat | null>(null);
  const location = useLocation();
  const navigate = useNavigate();
  const preview = import.meta.env.DEV && location.pathname === "/preview";
  const accountId = useContext(AccountIdContext);
  const [appLocked, setAppLocked] = useState(() => !!getAppLockConfig(accountId));
  const [incomingShare, setIncomingShare] = useState<(SharedAttachments & { chatId: string }) | null>(null);
  const reminders = useMessageReminders(preview ? null : accountId);
  const [reminderView, setReminderView] = useState<ReminderView | null>(null);
  const reminderOrigin = useRef<HTMLElement | null>(null);
  const reminderNavigation = useRef(false);
  const reminderSequence = useRef(0);
  const [reminderJump, setReminderJump] = useState<{chatId: string; messageId: string; request: number} | null>(null);

  const [quickReaction, setQuickReaction] = useState(() => readQuickReaction(accountId));
  const updateQuickReaction = (value: QuickReactionPreference) => { setQuickReaction(value); saveQuickReaction(accountId, value); };
  const {fetch} = useAxios();
  const {toast} = useToast();
  const [busy, setBusy] = useState(false);
  const mutation = useRef(false);
  const generation = useRef(0);
  const refreshPending = useRef(false);
  const reconcile = useRef<() => void>(() => {});
  const alive = useRef(true);
  useEffect(() => { alive.current = true; return () => { alive.current = false; }; }, []);
  const sendQueues = useRef(new Map<string, Promise<boolean>>());
  const [outgoing, setOutgoing] = useState<OutgoingMessage[]>([]);
  const outgoingAborts = useRef(new Map<string, AbortController>());
  const beginOutgoing: BeginOutgoing = useCallback((chatId, text, options) => {
    const id = crypto.randomUUID();
    const abort = options?.abort;
    if (abort) outgoingAborts.current.set(id, abort);
    setOutgoing(prev => [...prev, { id, chatId, text, timestamp: new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" }), state: "sending", media: options?.media, abortable: !!abort }]);
    let settled = false;
    return result => {
      outgoingAborts.current.delete(id);
      // A cancelled send already removed its row; never resurrect it.
      if (settled || !alive.current || abort?.signal.aborted) return;
      settled = true;
      setOutgoing(prev => prev.map(m => m.id === id ? settleOutgoing(m, result) : m));
      refreshPending.current = true;
      reconcile.current();
    };
  }, []);
  const receiptSent = useRef<Record<string,string>>({});
  const visibleChat = useRef<string | null>(null);
  const eventStream = useRef<EventSource | null>(null);
  // The newest receipt of each chat, numbered: a history answer asked for before it must not take its ticks back.
  const receipts = useRef({ count: 0, chats: {} as Record<string, ReceiptEvent & { number: number }> });
  useEffect(() => {
    if (preview) return;
    const base = API_BASE;
    const stream = new EventSource(withAccount(base + "/events?v=2&ticks=1"), { withCredentials: true });
    eventStream.current = stream;
    return () => { stream.close(); eventStream.current = null; };
  }, [preview]);
  const [editProfile, setEditProfile] = useState(false);
  const [resetNotice, setResetNotice] = useState(false);
  const [quickOpen, setQuickOpen] = useState(false);
  const quickOpenRef = useRef(false);
  const quickOrigin = useRef<HTMLElement | null>(null);
  const quickDestination = useRef(false);
  const setQuickSwitcherOpen = (open: boolean) => {
    quickOpenRef.current = open;
    setQuickOpen(open);
  };
  const [activePanel, setActivePanel] = useState<ActivePanel>(() => location.pathname === '/settings' ? 'settings' : location.pathname === '/profile' ? 'profile' : location.pathname === '/new-chat' ? 'new-chat' : 'chat');
  useEffect(()=>{
    if(preview)return;
    let stopped=false,busy=false,queued=false;
    const check=async()=>{if(stopped)return;if(busy){queued=true;return;}busy=true;try{const session=await fetch("/auth/get-session");if(stopped||session.status!==200)return;const result=await fetch("/calls");if(stopped||result.status!==200)return;const incoming=result.data.find(c=>c.status==="ringing"&&c.callee===session.data.id);if(incoming)navigate("/call?"+new URLSearchParams({id:incoming.id}));}finally{busy=false;if(queued&&!stopped){queued=false;void check();}}};
    const stream = eventStream.current;
    if (!stream) return;
    stream.addEventListener("change",check);stream.addEventListener("open",check);window.addEventListener("bliss:android-resume",check);
    const timer=window.setInterval(()=>{if(stream.readyState!==EventSource.OPEN)void check();},5000);
    void check();return()=>{stopped=true;window.removeEventListener("bliss:android-resume",check);stream.removeEventListener("change",check);stream.removeEventListener("open",check);window.clearInterval(timer);};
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
  const historiesRef = useRef(histories);
  historiesRef.current = histories;
  // Every message of every chat is kept on this browser (message-store). Once a full
  // download has completed, any conversation opens from local data without a skeleton.
  const owner = !preview && accountId ? String(accountId) : null;
  const [fullHistory, setFullHistory] = useState(false);
  const fullHistoryRef = useRef(false);
  fullHistoryRef.current = fullHistory;
  type SyncView = { blocking: boolean; failed: boolean; measured: boolean; downloaded: number; remaining: number };
  const [syncView, setSyncView] = useState<SyncView>(() => ({ blocking: !!owner, failed: false, measured: false, downloaded: 0, remaining: 0 }));
  const syncCursor = useRef<string | null>(null);
  // Live triggers wait until the stored cursor has been read.
  const storeLoaded = useRef(false);
  const syncUnsupported = useRef(false);
  const syncBusy = useRef(false);
  const syncAgain = useRef(false);
  const catchUpRef = useRef<(initial?: boolean) => Promise<void>>(async () => {});
  // Server rows that couldn't be decrypted yet (chat + "\n" + id), kept to retry after a recovery key.
  const rawErrors = useRef(new Map<string, Message>());
  const storeQueue = useRef<Promise<unknown>>(Promise.resolve());
  const indexQueue = useRef<Promise<unknown>>(Promise.resolve());
  const decryptFor = useCallback(async (chat: string, rows: Message[]) => {
    const out = await e2ee.decryptMessages(chat, rows) as Message[];
    out.forEach((m, i) => {
      const key = chat + "\n" + m.id;
      if (m.e2eeError) rawErrors.current.set(key, rows[i]); else rawErrors.current.delete(key);
    });
    return out;
  }, []);
  /** Serialized writes: rows to keep (per chat), ids to drop, and the sync cursor. */
  const persist = useCallback((put: [string, Message[]][], drop: [string, string[]][] = [], cursor?: string) => {
    if (!owner || syncUnsupported.current) return Promise.resolve();
    const rows: StoredRow<Message>[] = put.flatMap(([chat, list]) => list.map(m => {
      const raw = m.e2eeError ? rawErrors.current.get(chat + "\n" + m.id) : undefined;
      return raw ? { chat, message: raw, raw: true } : { chat, message: m };
    }));
    const next = storeQueue.current.then(async () => {
      if (rows.length || cursor !== undefined) await putMessages(owner, rows, cursor);
      for (const [chat, ids] of drop) await removeMessages(owner, chat, ids);
    }).catch(() => undefined);
    storeQueue.current = next;
    return next;
  }, [owner]);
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

  const outbox=useOutbox({
    owner:preview?null:accountId,
    api:fetch,
    paused:()=>mutation.current,
    notify:(title,description)=>toast({title,description}),
    sent:message=>{
      setOutgoing(prev=>[...prev.filter(row=>row.id!==message.id),message]);
      refreshPending.current=true;reconcile.current();
    },
  });
  const rawMessages = selectedChat ? histories[selectedChat.id] || [] : [];
  const pendingRows = selectedChat ? visibleOutgoing([...outgoing,...outbox.rows.filter(row=>!outgoing.some(sent=>sent.id===row.id))], selectedChat.id, new Set(rawMessages.map(m => m.id))) : [];
  useEffect(() => {
    setOutgoing(prev => {
      const next = prev.filter(m => !m.serverId || !histories[m.chatId]?.some(row => row.id === m.serverId));
      return next.length === prev.length ? prev : next;
    });
  }, [histories, outgoing]);
  // Held locally (all chats after a full sync, or rows already here): never a skeleton.
  const historyLoad = preview ? readyLoad : !selectedChat ? initialLoad
    : fullHistory || histories[selectedChat.id]?.length ? { ...(historyLoads[selectedChat.id] ?? readyLoad), hasSnapshot: true }
    : historyLoads[selectedChat.id] ?? initialLoad;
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
      next = await withPreparationDeadline(e2ee.decryptPreviews(data.map(c => ({...c,timestamp:timeLabel(c.timestamp)}))));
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
      const messages = await decryptFor(id, data.map(message => mapServerRow(message) as Message));
      if (!preview && accountId) void indexDecryptedMessages(String(accountId), id, messages);
      void persist([[id, messages]]);
      return { kind: "ok", messages };
    } catch { return { kind: "error" }; }
  }, [fetch, preview, accountId, decryptFor, persist]);

  const forgetHistory = useCallback((id: string) => {
    requests.current.cancel("history:" + id);
    if (!preview && accountId) void removeChatFromSearchIndex(String(accountId), id);
    if (owner) { const o = owner; storeQueue.current = storeQueue.current.then(() => forgetStoredChat(o, id)); }
    for (const key of rawErrors.current.keys()) if (key.startsWith(id + "\n")) rawErrors.current.delete(key);
    setHistories(prev=>{const next={...prev};delete next[id];return next});
    setHistoryLoads(prev=>{const next={...prev};delete next[id];return next});
    setHistoryStart(prev=>{const next={...prev};delete next[id];return next});
    if (expanded.current?.chatId === id) expanded.current = null;
    setSelectedChat(prev => prev?.id === id ? null : prev);
    if (visibleChat.current === id) toast({title:"You no longer have access to this conversation"});
  }, [toast, preview, accountId, owner]);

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
      return { ...previous, [id]: upsertRows(current, page) };
    });
  };

  // Search only the authorized conversation's existing paginated history.
  // Bound the work per click; never request an arbitrary message by ID.
  const findOlderReply = async (target: string) => {
    if (!selectedChat || !messages.length || !/^\d+$/.test(target) || mutation.current) return false;
    const id = selectedChat.id, version = generation.current;
    let before = messages[0].id;
    if (!/^\d+$/.test(before) || BigInt(target) >= BigInt(before) || historyStart[id] === before) return false;
    const pages: Message[][] = [];
    let found = false, exhausted = false;
    for (let i = 0; i < 5; i++) {
      const result = await fetchPage(id, before);
      if (version !== generation.current || visibleChat.current !== id) return false;
      if (result.kind === "denied") { forgetHistory(id); return false; }
      if (result.kind !== "ok") break;
      if (!result.messages.length) { exhausted = true; break; }
      const oldest = result.messages[0].id;
      if (BigInt(oldest) >= BigInt(before)) break;
      pages.push(result.messages);
      before = oldest;
      found = result.messages.some(m => m.id === target);
      exhausted = result.messages.length < PAGE_SIZE;
      if (found || exhausted || BigInt(oldest) <= BigInt(target)) break;
    }
    if (pages.length) {
      const previousOldest = expanded.current?.chatId === id ? expanded.current.oldest : before;
      const oldest = BigInt(previousOldest) < BigInt(before) ? previousOldest : before;
      expanded.current = { chatId: id, oldest };
      if (exhausted) setHistoryStart(prev => ({ ...prev, [id]: before }));
      setHistories(prev => {
        const current = prev[id];
        if (!current) return prev;
        // Held rows may carry newer live changes than the fetched pages.
        return { ...prev, [id]: upsertRows(upsertRows([], pages.flat()), current) };
      });
    }
    return found;
  };

  /** Refreshes the newest page(s) of a chat and merges them over the held history.
   * `reach`: also refresh back to this id (a change to an older message). */
  const refreshMessages = useCallback(async (id: string, reach?: string) => {
    const version = generation.current;
    const heldNewest = historiesRef.current[id]?.at(-1)?.id;
    const askedAt = receipts.current.count;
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
    const floor = () => {
      const open = expanded.current?.chatId === id ? expanded.current.oldest : undefined;
      return open && reach ? (compareIds(open, reach) < 0 ? open : reach) : open ?? reach;
    };
    while (page.length === PAGE_SIZE && floor() && compareIds(page[0].id, floor()!) > 0) {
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
    const ticks = receipts.current.chats[id];
    const answer = pages.reverse().flat();
    const loaded = ticks && ticks.number > askedAt ? applyReceipt(answer, ticks).list : answer;
    if (page.length < PAGE_SIZE && loaded.length) {
      setHistoryStart(previous => ({ ...previous, [id]: loaded[0].id }));
    }
    const merge = { complete: page.length < PAGE_SIZE, heldNewest };
    const { dropped } = mergeNewestPage(historiesRef.current[id] ?? [], loaded, merge);
    setHistories(previous => ({ ...previous, [id]: mergeNewestPage(previous[id] ?? [], loaded, merge).list }));
    if (dropped.length) void persist([], [[id, dropped]]);
    updateLoad(() => readyLoad);
    const incoming = data.filter(m=>!m.isOwn && !m.deleted).at(-1);
    if(incoming && !document.hidden && visibleChat.current===id && BigInt(receiptSent.current[id] || "0") < BigInt(incoming.id)){
      const ack=await fetch("/chats/"+encodeURIComponent(id)+"/receipt",{method:"PUT",data:{messageId:incoming.id,read:true}});
      if(ack.status===200 && current() && BigInt(incoming.id)>BigInt(receiptSent.current[id] || "0"))receiptSent.current[id]=incoming.id;
    }
  }, [fetch, fetchPage, forgetHistory, persist]);

  /** Decrypts held server rows (by chat) and merges them into the histories and the store. */
  const ingest = useCallback(async (groups: [string, Message[]][], cursor?: string, invalidate = false) => {
    const now = Math.floor(Date.now() / 1000);
    const ready: [string, Message[]][] = [];
    await eachLimited(groups, 4, async ([chat, rows]) => {
      const live = rows.filter(m => !m.expiresAt || m.expiresAt > now);
      if (invalidate && live.some(m => m.system?.startsWith("security:"))) e2ee.invalidate(chat);
      ready.push([chat, live.length ? await decryptFor(chat, live) : []]);
    });
    await persist(ready.filter(([, list]) => list.length), [], cursor);
    setHistories(previous => {
      const next = { ...previous };
      for (const [chat, list] of ready) if (list.length) next[chat] = upsertRows(previous[chat] ?? [], list);
      return next;
    });
    if (owner) {
      const o = owner;
      // Search indexing is best effort and must not hold up the download.
      for (const [chat, list] of ready) if (list.length) indexQueue.current = indexQueue.current.then(() => indexDecryptedMessages(o, chat, list)).catch(() => undefined);
    }
  }, [decryptFor, persist, owner]);

  // Downloads every message after the cursor (all of them the first time), page by page.
  // The first download covers the app with a progress screen; a reload's catch-up does so
  // only when it is large, and otherwise runs in the background.
  const catchUp = useCallback(async (initial = false) => {
    if (!owner || syncUnsupported.current || (!initial && !storeLoaded.current)) return;
    if (syncBusy.current) { syncAgain.current = true; return; }
    syncBusy.current = true;
    const pass = async (initial: boolean) => {
      const first = !syncCursor.current;
      let downloaded = 0, decided = !initial || first, blocking = initial && first;
      let timer: number | undefined;
      if (initial) {
        setSyncView({ blocking: true, failed: false, measured: first, downloaded: 0, remaining: 0 });
        // Stored messages are ready: don't hold the screen for a slow network.
        if (!first) timer = window.setTimeout(() => { if (!decided) { decided = true; setSyncView(v => ({ ...v, blocking: false })); } }, 3000);
      }
      try {
        for (;;) {
          const after = syncCursor.current ?? "0";
          const res = await fetch("/sync/messages", { params: { after, limit: SYNC_PAGE } });
          if (!alive.current) return;
          if (res.status === 404 || res.status === 405) { syncUnsupported.current = true; throw Error("Sync unavailable"); }
          const page = res.status === 200 ? parseSyncPage<Omit<Message, "timestamp"> & { timestamp: number; chat: string }>(res.data) : null;
          if (!page) throw Error("Sync failed");
          const groups = [...groupByChat(page.messages)].map(([chat, rows]) => [chat, rows.map(row => mapServerRow(row) as Message)] as [string, Message[]]);
          await withPreparationDeadline(ingest(groups, page.next, !first));
          if (!alive.current) return;
          syncCursor.current = page.next;
          downloaded += page.messages.length;
          if (!decided) {
            decided = true;
            blocking = !page.done && blocksCatchUp(page.messages.length, page.remaining);
            if (!blocking) setSyncView(v => ({ ...v, blocking: false }));
          }
          if (blocking) setSyncView({ blocking: true, failed: false, measured: true, downloaded, remaining: page.remaining });
          if (page.done || compareIds(page.next, after) <= 0) break;
        }
        setFullHistory(true);
        setSyncView({ blocking: false, failed: false, measured: false, downloaded, remaining: 0 });
      } catch {
        if (!alive.current) return;
        decided = true;
        // An older server: carry on with per-chat loading. Otherwise only a blocking
        // download asks the user; background catch-up retries on the next event.
        setSyncView(v => ({ ...v, blocking: blocking && !syncUnsupported.current, failed: true }));
      } finally { window.clearTimeout(timer); }
    };
    try {
      do { syncAgain.current = false; await pass(initial); initial = false; }
      while (syncAgain.current && alive.current && !syncUnsupported.current);
    } finally { syncBusy.current = false; }
  }, [owner, fetch, ingest]);
  catchUpRef.current = catchUp;

  // Startup: show the stored messages, then catch up.
  useEffect(() => {
    if (!owner) return;
    let cancelled = false;
    void (async () => {
      const stored = await loadMessages<Message>(owner);
      if (cancelled) return;
      const now = Math.floor(Date.now() / 1000);
      const held = new Map<string, Message[]>(), raw = new Map<string, Message[]>();
      const drop = new Map<string, string[]>();
      for (const d of stored.dropped) drop.set(d.chat, [...(drop.get(d.chat) ?? []), d.id]);
      for (const row of stored.rows) {
        const m = row.message;
        if (m.expiresAt && m.expiresAt <= now) { drop.set(row.chat, [...(drop.get(row.chat) ?? []), m.id]); continue; }
        const target = row.raw ? raw : held;
        const list = target.get(row.chat);
        const relabeled = typeof m.sentAt === "number" ? { ...m, timestamp: timeLabel(m.sentAt) } : m;
        if (list) list.push(relabeled); else target.set(row.chat, [relabeled]);
      }
      // Rows that couldn't be decrypted before may open now (a new device list, a recovery key).
      const opened: [string, Message[]][] = [];
      // Bounded: a stalled key preparation must not hold the startup screen.
      await withPreparationDeadline(eachLimited([...raw], 4, async ([chat, rows]) => { opened.push([chat, await decryptFor(chat, rows)]); }), 10000).catch(() => undefined);
      if (cancelled) return;
      for (const [chat, rows] of opened) held.set(chat, [...(held.get(chat) ?? []), ...rows]);
      const fixed = opened.map(([chat, rows]) => [chat, rows.filter(m => !m.e2eeError)] as [string, Message[]]).filter(([, rows]) => rows.length);
      if (fixed.length || drop.size) void persist(fixed, [...drop]);
      setHistories(previous => {
        const next = { ...previous };
        // Anything already here arrived live and is fresher.
        for (const [chat, rows] of held) next[chat] = upsertRows(upsertRows([], rows), previous[chat] ?? []);
        return next;
      });
      syncCursor.current = stored.cursor;
      storeLoaded.current = true;
      if (stored.cursor) setFullHistory(true);
      await catchUpRef.current(true);
    })();
    return () => { cancelled = true; };
  }, [owner, decryptFor, persist]);

  /** Rows a recovery key (or a new device list) may now open. */
  const retryUndecrypted = useCallback(async () => {
    const groups = new Map<string, Message[]>();
    for (const [key, row] of rawErrors.current) {
      const chat = key.slice(0, key.indexOf("\n"));
      if (historiesRef.current[chat]) groups.set(chat, [...(groups.get(chat) ?? []), row]);
    }
    if (groups.size) await ingest([...groups]);
  }, [ingest]);

  // A recovery key was entered: older messages can now be decrypted.
  useEffect(() => {
    const again = () => { void refreshChats(); void retryUndecrypted(); if (visibleChat.current) void refreshMessages(visibleChat.current); };
    window.addEventListener("bliss:e2ee-restored", again);
    return () => window.removeEventListener("bliss:e2ee-restored", again);
  }, [refreshChats, refreshMessages, retryUndecrypted]);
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
          !document.hidden && visibleChat.current && !stopped && !mutation.current ? refreshMessages(visibleChat.current) : undefined,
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
        const d=parsed;
        if(d.message?.system?.startsWith("security:"))e2ee.invalidate(d.chat);
        let message=d.message?mapServerRow(d.message) as Message:undefined;
        if(message&&(message.e2ee||message.replyTo?.e2ee))message=(await decryptFor(d.chat,[message]))[0];
        applyMessage(d,message);
      }).catch(()=>{refreshPending.current=true;});
    };
    // Applied to any chat held locally (every chat after a full sync) and stored, so a
    // conversation opened later already has it. The cursor only moves with /sync/messages:
    // a live event after a gap must not skip the messages missed in between.
    const applyMessage=(d:MessageEvent2,message?:Message)=>{
      if(stopped)return;
      const open=visibleChat.current===d.chat&&!document.hidden?d.chat:null;
      const held=historiesRef.current[d.chat];
      const event={op:d.op,id:d.id,message};
      const change=held||fullHistoryRef.current?applyMessageEvent(held??[],event):null;
      if(change){
        setHistories(prev=>({...prev,[d.chat]:applyMessageEvent(prev[d.chat]??[],event)!.list}));
        void persist(change.put?[[d.chat,[change.put]]]:[],change.drop?[[d.chat,[change.drop]]]:[]);
      }
      if(open&&(mutation.current||running)){refreshPending.current=true;if(running)queued=true;}
      if(open){
        if(!change){void tick();return;}
        if(d.op==="new"&&d.message&&!d.message.isOwn&&!d.message.deleted&&visibleChat.current===open&&BigInt(receiptSent.current[open] || "0")<BigInt(d.id)){
          void fetch("/chats/"+encodeURIComponent(open)+"/receipt",{method:"PUT",data:{messageId:d.id,read:true}}).then(ack=>{if(ack.status===200&&BigInt(d.id)>BigInt(receiptSent.current[open] || "0"))receiptSent.current[open]=d.id;});
        }
      }
      void refreshChats();
    };
    // Ticks alone need nothing from the server. In line with the messages, as they can be about the one before.
    const onReceipt=(e:MessageEvent)=>{
      if(stopped)return;
      let receipt:ReceiptEvent|null=null;
      try{receipt=parseReceipt(JSON.parse(e.data));}catch{/* unreadable: look at everything, below */}
      if(!receipt){void tick();return;}
      const d=receipt;
      receipts.current.chats[d.chat]={...d,number:++receipts.current.count};
      chain=chain.then(()=>{
        if(stopped)return;
        const {put}=applyReceipt(historiesRef.current[d.chat]??[],d);
        // A message that came just before isn't in `put` yet, but it is in `prev`.
        setHistories(prev=>{
          const list=prev[d.chat]&&applyReceipt(prev[d.chat],d).list;
          return !list||list===prev[d.chat]?prev:{...prev,[d.chat]:list};
        });
        if(put.length)void persist([[d.chat,put]]);
      });
    };
    const stream = eventStream.current;
    if (!stream) return;
    const keysChanged=()=>e2ee.invalidate();
    stream.addEventListener("change",keysChanged);
    stream.addEventListener("change",tick);
    stream.addEventListener("open",tick);
    stream.addEventListener("message",onMessage as EventListener);
    stream.addEventListener("receipt",onReceipt as EventListener);
    // Catch up on messages missed while the stream was down or the tab was hidden.
    const syncNow=()=>{void catchUpRef.current();};
    stream.addEventListener("change",syncNow);
    stream.addEventListener("open",syncNow);
    const visible=()=>{if(!document.hidden){void tick();syncNow();}};
    document.addEventListener("visibilitychange",visible);
    // An OPEN SSE stream is not proof that a port-forward/proxy is flushing events.
    // Keep a bounded foreground reconciliation path for receipts and system notices.
    reconcile.current = () => { refreshPending.current=false; void tick(); };
    const timer=window.setInterval(()=>{if(!running && !document.hidden && (visibleChat.current || stream.readyState!==EventSource.OPEN || refreshPending.current)){reconcile.current();}if(!document.hidden&&stream.readyState!==EventSource.OPEN)syncNow();},5000);
    void tick();
    return()=>{stopped=true;reconcile.current=()=>{};stream.removeEventListener("change",keysChanged);stream.removeEventListener("change",tick);stream.removeEventListener("open",tick);stream.removeEventListener("message",onMessage as EventListener);stream.removeEventListener("receipt",onReceipt as EventListener);stream.removeEventListener("change",syncNow);stream.removeEventListener("open",syncNow);document.removeEventListener("visibilitychange",visible);window.clearInterval(timer);generation.current++;};
  }, [preview,selectedChat?.id,activePanel,refreshChats,refreshMessages,fetch,decryptFor,persist]);
  const run = async (fn:()=>Promise<boolean>) => {
    if(mutation.current) return false;
    mutation.current=true;generation.current++;setBusy(true);
    try {return await fn();} catch {toast({title:"Request failed",variant:"destructive"});return false;}
    finally {mutation.current=false;refreshPending.current=true;setBusy(false);reconcile.current();}
  };
  const requestFailed = () => {toast({title:"Unable to save changes",description:"Check your connection and try again.",variant:"destructive"});return false;};
  const createDirect = async (email:string,groupName?:string) => run(async()=>{
    const {status,data}=await fetch(groupName?"/groups":"/chats",{method:"POST",data:groupName?{name:groupName,emails:email.split(",")}:{email}});
    if(status!==200){toast({title:groupName?"Check the group name and member emails":"Contact unavailable",description:"Check the registered email address.",variant:"destructive"});return false;}
    const rows=await refreshChats();const contact=rows?.find(c=>c.id===data.id);
    if(!contact)return requestFailed();handleContactSelect(contact);return true;
  });
  const openSelfChat = async () => run(async()=>{
    const {status,data}=await fetch("/chats/self",{method:"POST"});
    if(status!==200 || typeof data?.id!=="string")return requestFailed();
    const rows=await refreshChats();
    const chat=rows?.find(c=>c.id===data.id && c.self && c.encrypted && !c.group);
    if(!chat)return requestFailed();
    handleContactSelect(chat);return true;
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
        if(status!==200)return requestFailed();await refreshMessages(id,changed.id);return true;
      }
      const target=removed||edited!;
      const path="/chats/"+encodeURIComponent(id)+"/messages/"+encodeURIComponent(target.id);
      const patch=async(force:boolean)=>{const info=target.attachment?.e2ee?.info;const env=await e2ee.encrypt(id,{t:target.text,...(info?{f:info}:{}),...(target.fx?{x:target.fx}:{}),...(target.forwarded?{fw:true}:{})},force);return fetch(path,{method:"PATCH",data:env?{e2ee:env}:{text:target.text}});};
      let res;
      try{res=removed?await fetch(path,{method:"DELETE"}):await patch(false);if(!removed&&res.status===400&&["E2EE_REQUIRED","INVALID_ENVELOPE"].includes(res.data?.code))res=await patch(true);}
      catch{toast({title:"Edit not saved",description:"Couldn't encrypt it on this browser.",variant:"destructive"});return false;}
      const {status}=res;
      if(status!==200)return requestFailed();await refreshMessages(id,target.id);await refreshChats();return true;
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
      // Rows gone for this viewer may be older than any refreshed page: drop them here.
      const gone = (historiesRef.current[id] ?? []).filter(m => scope === "clear" ? compareIds(m.id, ids[0]) <= 0 : scope === "me" && ids.includes(m.id)).map(m => m.id);
      if (gone.length) {
        setHistories(prev => ({ ...prev, [id]: removeRows(prev[id] ?? [], gone) }));
        void persist([], [[id, gone]]);
      }
      const oldest = ids.reduce<string | undefined>((low, x) => !low || compareIds(x, low) < 0 ? x : low, undefined);
      await refreshMessages(id, scope === "everyone" ? oldest : undefined);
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
      await refreshMessages(id,messageId); await refreshChats(); return true;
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
        await refreshMessages(id,messageId);
        return false;
      }
      if (status !== 200) return requestFailed();
      await refreshMessages(id,messageId); await refreshChats(); return true;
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

  const sendTo = (id:string,text:string,replyTo?:Message["replyTo"],card?:Card,fx?:MessageFx,forwarded?:boolean) => {
    // N58 cards are end-to-end only and strictly validated before sending.
    if (isN58Card(card) && !validateN58Card(card)) { toast({title:"Message not sent",description:"Check the details and try again.",variant:"destructive"}); return Promise.resolve(false); }
    const plainCard = card && !isN58Card(card) ? card : undefined;
    const plainText = text || (isN58Card(card) ? cardLabel(card) : "");
    const finish = beginOutgoing(id, text || (card ? (card.type === "location" ? "Shared location" : card.type === "contact" ? "Shared contact" : cardLabel(card)) : ""));
    // Serialize sends per conversation, without making the composer read-only.
    const send = async () => {
      if (!alive.current) { finish({ status: 0, data: { code: "ABORTED_BEFORE_SEND" } }); return false; }
      const content={t:text,...(card?{c:card}:{}),...(fx?{x:fx}:{}),...(forwarded?{fw:true}:{})};
      const post=async(force:boolean,kept?:Envelope)=>{
        const env=kept??await e2ee.encrypt(id,content,force);
        if (!alive.current) return {status:0,data:{code:"ABORTED_BEFORE_SEND"}};
        return fetch("/chats/"+encodeURIComponent(id)+"/messages",{method:"POST",data:{...(env?{e2ee:env,...(kept?{allDevices:true}:{})}:{text:plainText,...(plainCard?{card:plainCard}:{}),...(fx?{fx}:{})}),...(replyTo?{replyId:replyTo.id}:{})}});
      };
      let res;
      try{res=await sendKept(id,content,env=>post(false,env))??await post(false);if(res.status===400&&["E2EE_REQUIRED","INVALID_ENVELOPE"].includes(res.data?.code))res=await post(true);}
      catch{finish({status:400,data:{code:"E2EE_PREPARATION_FAILED"}});toast({title:"Message not sent",description:"Couldn't encrypt it on this browser. Reload and try again.",variant:"destructive"});return false;}
      finish(res);
      if(res.status!==201&&isReadOnlyChat(res.status,res.data)){toast({title:READ_ONLY_CHAT_MESSAGE,variant:"destructive"});return false;}
      if(res.status!==201){toast({title:res.status===0||res.status>=500?"Delivery not confirmed":"Message not sent", description:res.status===0||res.status>=500?"Check the chat before sending again.":undefined,variant:"destructive"});return false;}
      return true;
    };
    const task = (sendQueues.current.get(id) ?? Promise.resolve(true)).then(send, send);
    sendQueues.current.set(id, task);
    const clean = () => { if (sendQueues.current.get(id) === task) sendQueues.current.delete(id); };
    void task.then(clean, clean);
    return task;
  };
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
  // Event RSVPs and status replies/reactions ask to send a card into a chat.
  useEffect(() => {
    const send = (e: Event) => {
      const detail = (e as CustomEvent<SendCardRequest>).detail;
      if (!detail || preview || detail.handled) return;
      detail.handled = true;
      if (chats.some(c => c.id === detail.chatId && c.blocked)) { detail.resolve(false); return; }
      void Promise.resolve(sendTo(detail.chatId, detail.text, undefined, detail.card)).then(detail.resolve, () => detail.resolve(false));
    };
    window.addEventListener(SEND_CARD, send);
    return () => window.removeEventListener(SEND_CARD, send);
  });
  // One-time notices after a reload: account reset, or an account switch.
  useEffect(() => {
    if (preview) return;
    try {
      if (sessionStorage.getItem(RESET_NOTICE_KEY)) { sessionStorage.removeItem(RESET_NOTICE_KEY); toast({ title: RESET_NOTICE }); setResetNotice(true); }
      const note = sessionStorage.getItem(ACCOUNT_NOTICE_KEY);
      if (note) { sessionStorage.removeItem(ACCOUNT_NOTICE_KEY); toast({ title: note }); }
    } catch { /* storage unavailable */ }
  }, [preview, toast]);
  // Another session reset this account: forget local data and reload.
  useEffect(() => {
    const stream = eventStream.current;
    if (preview || !stream) return;
    const reset = () => { void finishAccountReset(accountId ? String(accountId) : null); };
    stream.addEventListener("reset", reset);
    return () => stream.removeEventListener("reset", reset);
  }, [preview, accountId]);
  const openChatById = (id: string) => {
    callReturn.current = null;
    const c = chats.find(x => x.id === id);
    if (c) selectConversation(c); else { pendingOpen.current = id; void refreshChats(); }
  };
  const selectConversation = (contact: Chat | null) => {
    setReminderJump(null);
    callReturn.current = null;
    // The left chat keeps its whole history (it is held locally); only stop refreshing older pages.
    if (expanded.current && expanded.current.chatId !== contact?.id) expanded.current = null;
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

  const acceptNativeShare = (contact: Chat, content: NativeShareContent): string | undefined => {
    const target = chats.find(c => c.id === contact.id && !c.blocked);
    if (!target || preview || !accountId || appLocked || document.querySelector("[data-bliss-app-locked]")) return "This conversation is unavailable.";
    if (mutation.current || document.querySelector("[data-bliss-switch-blocked]")) return "Finish the current action first.";
    const existing = drafts.get(target.id);
    const text = content.text.trim();
    const combined = text ? [existing?.text, text].filter(Boolean).join("\n") : existing?.text ?? "";
    if (text && new TextEncoder().encode(combined).length > 16000) return "This would exceed the message limit. Shorten the existing draft or choose another conversation.";
    if (text) setDrafts(previous => {
      const next = new Map(previous);
      next.set(target.id, { ...previous.get(target.id), text: combined });
      return next;
    });
    if (content.files.length) setIncomingShare({ chatId: target.id, id: crypto.randomUUID(), files: content.files });
    handleContactSelect(target);
  };
  useEffect(() => {
    if (incomingShare && (appLocked || activePanel !== "chat" || selectedChat?.id !== incomingShare.chatId)) setIncomingShare(null);
  }, [incomingShare, appLocked, activePanel, selectedChat?.id]);

  // Do not replace a modal, selection, recording, upload, download or pending
  // destructive operation. The normal chat selection path still owns read receipts.
  const openQuickSwitcher = (origin: HTMLElement | null) => {
    if (activePanel !== "chat" || quickOpenRef.current || needsPreparation(chatLoad)) return false;
    if (mutation.current || document.querySelector('[role="dialog"][data-state="open"],[role="menu"][data-state="open"],[role="alertdialog"][data-state="open"],[data-bliss-escape-layer],[data-bliss-switch-blocked]')) {
      return false;
    }
    quickOrigin.current = origin;
    quickDestination.current = false;
    setQuickSwitcherOpen(true);
    return true;
  };
  const openQuickFromButton = (origin: HTMLElement) => {
    if (!openQuickSwitcher(origin)) {
      origin.focus({ preventScroll: true });
      toast({ title: "Finish or close the current action first" });
    }
  };
  useEffect(() => {
    const shortcut = (event: KeyboardEvent) => {
      if (!isQuickChatShortcut(event)) return;
      if (openQuickSwitcher(document.activeElement instanceof HTMLElement ? document.activeElement : null)) {
        event.preventDefault();
      }
    };
    window.addEventListener("keydown", shortcut);
    return () => window.removeEventListener("keydown", shortcut);
  });
  const selectQuickChat = (id: string) => {
    const chat = chats.find(item => item.id === id);
    if (!chat || !quickOpenRef.current || mutation.current) return;
    quickDestination.current = selectedChat?.id !== id;
    handleContactSelect(chat);
    setQuickSwitcherOpen(false);
  };
  const restoreQuickFocus = () => {
    if (quickOpenRef.current || !alive.current) return;
    const origin = quickOrigin.current;
    const destination = quickDestination.current;
    quickOrigin.current = null;
    quickDestination.current = false;
    // Do not focus a hidden sidebar (mobile) or an unmounted old composer.
    // Focusing the new header does not bring up the phone keyboard.
    if (!destination && origin?.isConnected && origin.getClientRects().length) {
      origin.focus({ preventScroll: true });
      return;
    }
    const header = document.querySelector<HTMLElement>("[data-bliss-chat-focus]");
    const trigger = document.querySelector<HTMLElement>("[data-quick-chat-trigger]");
    (header ?? trigger)?.focus({ preventScroll: true });
  };

  const showReminders = (origin: HTMLElement) => {
    reminderOrigin.current = origin;
    reminderNavigation.current = false;
    setReminderView({kind:"list"});
  };
  const remindMessage = (messageId: string, origin: HTMLElement | null) => {
    if (preview || !selectedChat || selectedChat.group || mutation.current) return;
    const message = messages.find(m=>m.id===messageId);
    if (!message || !reminderEligible(message)) return;
    reminderOrigin.current = origin;
    reminderNavigation.current = false;
    setReminderView({kind:"edit",target:{chatId:selectedChat.id,messageId}});
  };
  const openReminderMessage = async (item: MessageReminder) => {
    if (mutation.current || document.querySelector("[data-bliss-switch-blocked]")) return false;
    const version = generation.current;
    let chat = chats.find(c=>c.id===item.chatId);
    if (!chat) chat = (await refreshChats())?.find(c=>c.id===item.chatId);
    if (!alive.current || version!==generation.current || !chat || chat.group || mutation.current) return false;
    reminderNavigation.current=true;
    setEditProfile(false);
    handleContactSelect(chat);
    setReminderJump({chatId:chat.id,messageId:item.messageId,request:++reminderSequence.current});
    return true;
  };
  const restoreReminderFocus = () => {
    const origin = reminderOrigin.current;
    const navigation = reminderNavigation.current;
    reminderOrigin.current = null;
    reminderNavigation.current = false;
    requestAnimationFrame(()=>{
      if (!alive.current) return;
      if (!navigation && origin?.isConnected && origin.getClientRects().length) origin.focus({preventScroll:true});
      else if (!navigation && document.querySelector<HTMLElement>("[data-reminder-trigger]")?.getClientRects().length) document.querySelector<HTMLElement>("[data-reminder-trigger]")?.focus({preventScroll:true});
      else document.querySelector<HTMLElement>("[data-bliss-chat-focus]")?.focus({preventScroll:true});
    });
  };
  const alerts = useMessageAlerts(accountId, chats, visibleChat.current, handleContactSelect);
  const renderMainContent = () => {
    switch (activePanel) {
      case 'settings':
        return <SettingsPanel quickReaction={quickReaction} onQuickReactionChange={updateQuickReaction} alerts={alerts} onBack={() => setActivePanel('chat')} onPanelChange={panel => {
          setEditProfile(panel === 'profile');
          setActivePanel(panel);
        }} />;
      case 'calls':
        return <CallsPanel preview={preview} />;
      case 'profile':
        return <ProfilePanel startEditing={editProfile} onBack={() => setActivePanel(editProfile ? 'settings' : 'chat')} />;
      case 'new-chat':
        return <NewChatPanel preview={preview} onCreateDirect={createDirect} onOpenSelf={openSelfChat} busy={busy} onContactSelect={handleContactSelect} onBack={() => setActivePanel('chat')} />;
      default:
        return (
          <ChatArea onQuickSwitch={openQuickFromButton} quickReaction={quickReaction} onBack={() => selectConversation(null)} key={selectedChat?.id || "empty"} onOpenChat={openChatById} onSendCard={preview ? undefined : card => selectedChat ? sendTo(selectedChat.id, "", undefined, card) : false}
            selectedChat={chats.find(chat => chat.id === selectedChat?.id) ?? selectedChat}
            appLocked={appLocked}
            sharedAttachments={incomingShare?.chatId === selectedChat?.id ? incomingShare ?? undefined : undefined}
            onSharedAttachmentsConsumed={id => setIncomingShare(previous => previous?.id === id ? null : previous)}
            onRemind={preview ? undefined : remindMessage}
            reminderJump={reminderJump?.chatId===selectedChat?.id ? reminderJump ?? undefined : undefined}
            onReminderJumpHandled={request => setReminderJump(previous=>previous?.request===request?null:previous)}
            messages={messages}
            outgoing={pendingRows} beginOutgoing={preview ? undefined : beginOutgoing} onDismissOutgoing={id => setOutgoing(prev => prev.filter(m => m.id !== id))}
            onRetryOutgoing={id => void outbox.retry(id)} onCancelOutgoing={id => {
              const abort = outgoingAborts.current.get(id);
              if (abort) { outgoingAborts.current.delete(id); abort.abort(); setOutgoing(prev => abortOutgoing(prev, id)); return; }
              void outbox.cancel(id);
            }}
            chatLoad={chatLoad}
            historyLoad={historyLoad}
            onRetryChats={() => { if (!preview && !mutation.current) void refreshChats(); }}
            onRetryHistory={() => { if (!preview && selectedChat && !mutation.current) void refreshMessages(selectedChat.id); }}
            onFindOlderReply={preview ? undefined : findOlderReply}
            onLoadEarlier={!preview && !fullHistory && selectedChat && messages.length >= PAGE_SIZE &&
              historyStart[selectedChat.id] !== messages[0].id ? loadEarlier : undefined}
            draft={draft}
            onDraftChange={updateDraft}
            onPatchMessage={(messageId, patch) => { const open = selectedChat?.id; if (open) setHistories(prev => ({...prev, [open]: (prev[open] || []).map(m => m.id === messageId ? {...m, ...patch} : m)})); }}
            onSendMessage={async (text, reply, fx) => {
              if (!selectedChat || mutation.current) return false;
              // The local row owns the text immediately. Do not wait for an ACK
              // or history refresh before clearing the exact submitted draft.
              const current = chats.find(chat=>chat.id===selectedChat.id) ?? selectedChat;
              const durable = !preview && outbox.enabled && current.encrypted && !current.group && !current.self && !current.blocked;
              let accepted:boolean;
              if(durable){
                accepted=await outbox.submit(current.id,text,reply?.id,fx);
                if(!accepted)toast({title:"Could not queue message",description:"Secure storage or device keys are unavailable. Your draft has been kept.",variant:"destructive"});
              }else if(!preview && (!navigator.onLine || outbox.rows.some(row=>row.chatId===current.id))){
                toast({title:"Offline delivery unavailable",description:"Reconnect or resolve the existing queue. Your draft has been kept."});
                return false;
              }else{
                const result = addMessage(text, reply, fx);
                accepted = preview ? await result : true;
              }
              if (accepted) {
                setDrafts(previous => {
                  if (previous.get(selectedChat.id) !== draft) return previous;
                  const next = new Map(previous);
                  next.delete(selectedChat.id);
                  return next;
                });
              }
              return accepted;
            }}
            onMessagesChange={updateMessages}
            onDeleteSelection={deleteSelection} onDeleteMessage={deleteMessage}
            onRestoreMessage={restoreMessage}
            chats={chats}
            busy={busy}
            preview={preview}
            onForward={async (id, text, card) => {
              if(!preview)return sendTo(id,text,undefined,card,undefined,true);
              const message: Message = {id: crypto.randomUUID(), text, card, forwarded: true, timestamp: new Date().toLocaleTimeString([], {hour: "2-digit", minute: "2-digit"}), sentAt: Math.floor(Date.now()/1000), isOwn: true, status: "sent"};
              setHistories(prev => ({...prev, [id]: [...(prev[id] || []), message]}));
              setChats(prev => prev.map(c => c.id === id ? {...c, lastMessage: text, timestamp: message.timestamp} : c));
              return true;
            }}
            onPanelChange={panel => { setEditProfile(false); setActivePanel(panel); }}
          />
        );
    }
  };

  useAndroidBack(10, () => {
    // Do not abandon a mutation or an unresolved media action.
    if (mutation.current || document.querySelector("[data-bliss-switch-blocked]")) return true;
    if (activePanel !== "chat") {
      if (activePanel === "profile" && editProfile) setActivePanel("settings");
      else {
        setActivePanel("chat");
        if (location.pathname !== "/chat") navigate("/chat", { replace: true });
      }
      setEditProfile(false);
      return true;
    }
    if (selectedChat) {
      selectConversation(null);
      return true;
    }
    return false; // top-level chat list: Android backgrounds the application
  });

  const keyboardViewport = useChatViewport();

  // Continue the same screen that covered the initial auth/JS preparation,
  // until the first chat list is decrypted or a failure needs user attention.
  if (!preview && activePanel === "chat" && syncView.blocking) {
    if (syncView.failed) return <GlobalLoader loadingText="Couldn’t load your chats">
      <div className="flex flex-col items-center gap-3">
        <p className="bliss-startup-label">Check your connection and try again.</p>
        <div className="flex gap-2">
          <Button size="sm" onClick={() => void catchUp(true)}>Retry</Button>
          <Button size="sm" variant="outline" onClick={() => setSyncView(v => ({ ...v, blocking: false }))}>Continue</Button>
        </div>
      </div>
    </GlobalLoader>;
    return syncView.measured ? <GlobalLoader loadingText="Loading your chats" progress={syncProgress(syncView.downloaded, syncView.remaining)} /> : <GlobalLoader />;
  }
  if (!preview && activePanel === "chat" && needsPreparation(chatLoad)) return <GlobalLoader />;

  return (
    <EmojiHistoryProvider account={accountId}>
    <div data-bliss-chat-shell data-keyboard-open={keyboardViewport?.keyboardOpen ? true : undefined}
      style={keyboardViewport ? { position: "fixed", top: keyboardViewport.top, left: 0, right: 0, height: keyboardViewport.height } : undefined}
      className="flex h-[100dvh] min-h-0 flex-col overflow-hidden bg-background">
      <EffectLayer />
      {!preview && detectPlatform() !== "android" && <NotificationAsk account={accountId} onEnabled={mode => alerts.change(mode)} />}
      {!preview && <NativeShareTray chats={chats} locked={appLocked} canReview={activePanel === "chat"} onAccept={acceptNativeShare} />}
      {resetNotice && <div role="status" className="flex shrink-0 items-center justify-center gap-3 border-b border-border bg-[var(--bliss-selected)] px-4 py-2 text-sm text-[var(--bliss-selected-text)]">
        <span>{RESET_NOTICE}. Your chats, status and saved items were cleared; you're still signed in.</span>
        <button type="button" onClick={() => setResetNotice(false)} className="rounded-md px-2 py-0.5 text-xs font-semibold hover:bg-background/40">Dismiss</button>
      </div>}
      <SidebarProvider className="!min-h-0 flex-1 overflow-hidden">
        <div className="flex w-full h-full min-h-0 overflow-hidden">
          <AppNav activePanel={activePanel} chats={chats} covered={activePanel === "new-chat" || activePanel === "profile" || (activePanel === "chat" && !!selectedChat)}
            onPanelChange={panel => { setEditProfile(false); setActivePanel(panel); }} />
          <AppSidebar 
            selectedChat={selectedChat}
            chatLoad={chatLoad}
            onRetryChats={() => { if (!preview && !mutation.current) void refreshChats(); }}
            onChatSelect={handleContactSelect}
            onQuickSwitch={openQuickFromButton}
            onOpenReminders={preview ? undefined : showReminders}
            remindersDue={reminders.dueCount}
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
          <main data-bliss-conversation={selectedChat && activePanel === "chat" ? true : undefined} className={`flex-1 min-w-0 min-h-0 overflow-hidden flex-col md:my-3 md:mr-3 md:flex md:rounded-[28px] md:border md:border-border ${!selectedChat && activePanel === 'chat' ? 'hidden' : 'flex'}`}>
            {renderMainContent()}
          </main>
        </div>
      </SidebarProvider>
      {!preview && <MessageReminders view={reminderView} onViewChange={setReminderView} controller={reminders}
        chats={chats} onOpenMessage={openReminderMessage} onRestoreFocus={restoreReminderFocus}/>}
      <QuickChatSwitcher open={quickOpen} onOpenChange={setQuickSwitcherOpen} chats={chatLoad.hasSnapshot ? chats : []}
        load={chatLoad} selectedId={selectedChat?.id} onSelect={selectQuickChat} restoreFocus={restoreQuickFocus} />
      {!preview && <AppLockGate accountId={accountId ? String(accountId) : null} onLockChange={setAppLocked} onSignOut={async () => { const result = await fetch("/auth/logout", { method: "POST" }); if (result.status !== 200 && result.status !== 401) return false; await Promise.all([clearNativePush(), clearNativeShares()]); clearAccountDrafts(); clearAllStickerUsage(); return true; }} />}
    </div>
    </EmojiHistoryProvider>
  );
};

export default Index;
