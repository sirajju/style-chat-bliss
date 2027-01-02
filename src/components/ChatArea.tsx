import { saveLocalBlob, IncompleteSaveError } from "@/lib/native-file-save";
import { preparePhoto } from "@/lib/photo-quality";
import type { BeginOutgoing, OutgoingMessage } from "@/lib/outgoing";
import { jumpToMessage } from "./StarredMessages";
import { PackedEmojiText } from "@/components/emoji/PackedEmoji";
import { ChatWallpaper } from "@/components/appearance/ChatWallpaper";
import {ReportDialog} from "./MessageReports";

import type { ChatDraft } from "@/lib/chat-drafts";
import { Chat, Message, ActivePanel, DeleteScope } from "@/pages/Index";
import type { SharedAttachments } from "./android/NativeShareTray";
import { EnhancedMessageInput } from "./EnhancedMessageInput";
import { useAndroidBack } from "@/hooks/use-android-back";
import { isAndroidOverlayEscape } from "@/lib/android-back";
import { WelcomePane } from "./WelcomePane";
import { ChatLoadFeedback } from "./ChatLoadFeedback";
import { canShowEmpty, readyLoad, type LoadState } from "@/lib/chat-load-state";
import { ChatHeader } from "./ChatHeader";
import { MessagesArea } from "./MessagesArea";
import { getChatAccent, type ChatAccent } from "@/lib/chat-appearance";
import { MediaViewer } from "./media/MediaViewer";
import MessageMenu from "./MessageMenu";
import { reminderEligible } from "@/lib/reminders";
import { attachmentCaption, canDeleteMessageForEveryone, isVisual } from "@/lib/media";
import { attachmentOutcome, plainCaptionHeaders, validCaption } from "@/lib/attachment-drafts";
import { describeMedia, metaParams } from "@/lib/media-meta";
import { decryptedMedia } from "@/lib/e2ee-files";
import { initialTransfer, type TransferProgress } from "@/lib/media-transfer";
import { DownloadProgressRow, type ActiveDownload } from "./media/MediaTransferIndicator";
import { sendFile } from "@/lib/e2ee-send";
import { Pin, X, Trash2, Search, Forward } from "lucide-react";
import { useState, useRef, useEffect } from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { useChatTyping } from "@/hooks/use-chat-typing";
import { applyReaction } from "@/lib/reactions";
import { DEFAULT_QUICK_REACTION, quickReactEligible, quickReactionValue, type QuickReactionPreference } from "@/lib/quick-reaction";
import type { MessageFx } from "@/lib/message-fx";
import { isLocalMessage } from "@/lib/outbox";
import { StickerPanel } from "./stickers/StickerPanel";
import { EncryptionDialog } from "./EncryptionDialog";
import { SelfChatBadge } from "./SelfChatBadge";
import { ContactInfo } from "./ContactInfo";
import { MessageInfo } from "./MessageInfo";
import { ShareContactDialog, ShareEventDialog, ShareLocationDialog } from "./ShareCards";
import { CalendarDays, MapPin, UserRound } from "lucide-react";
import { isReadOnlyChat, READ_ONLY_CHAT_MESSAGE } from "@/lib/bliss-notes";
import { useRecoverySetup } from "./RecoveryReminder";

/** Shown instead of the message box in the Bliss system chat, like WhatsApp's official accounts. */
export const OFFICIAL_CHAT_NOTE = READ_ONLY_CHAT_MESSAGE;
import type { Card } from "@/lib/cards";

interface ChatAreaProps {
  quickReaction?: QuickReactionPreference;
  onLoadEarlier?: () => Promise<void>;
  onFindOlderReply?: (id: string) => Promise<boolean>;
  draft?: ChatDraft;
  appLocked?: boolean;
  sharedAttachments?: SharedAttachments;
  onSharedAttachmentsConsumed?: (id: string) => void;
  onDraftChange: (change: Partial<ChatDraft>) => void;
  selectedChat: Chat | null;
  messages: Message[];
  outgoing?: OutgoingMessage[];
  beginOutgoing?: BeginOutgoing;
  onDismissOutgoing?: (id: string) => void;
  onRetryOutgoing?: (id: string) => void;
  onCancelOutgoing?: (id: string) => void;
  chatLoad?: LoadState;
  historyLoad?: LoadState;
  onRetryChats?: () => void;
  onRetryHistory?: () => void;
  onSendMessage: (text: string, replyTo?: Message["replyTo"], fx?: MessageFx) => boolean | Promise<boolean>;
  onMessagesChange: (messages: Message[]) => boolean | Promise<boolean>;
  onDeleteSelection: (scope: DeleteScope | "clear", ids: string[]) => Promise<boolean>;
  onDeleteMessage: (messageId: string, scope: DeleteScope) => boolean | Promise<boolean>;
  onRestoreMessage: (messageId: string) => boolean | Promise<boolean>;
  chats: Chat[];
  onForward: (chatId: string, text: string, card?: Card) => boolean | Promise<boolean>;
  busy?: boolean;
  preview?: boolean;
  onBack: () => void;
  onPanelChange: (panel: ActivePanel) => void;
  /** Update one message locally (optimistic changes). */
  onPatchMessage?: (messageId: string, patch: Partial<Message>) => void;
  onOpenChat?: (chatId: string) => void;
  onQuickSwitch?: (origin: HTMLElement) => void;
  onRemind?: (messageId: string, origin: HTMLElement | null) => void;
  reminderJump?: {messageId: string; request: number};
  onReminderJumpHandled?: (request: number) => void;
  onSendCard?: (card: Card) => boolean | Promise<boolean>;
}

export function ChatArea({ quickReaction = DEFAULT_QUICK_REACTION, onLoadEarlier, onFindOlderReply, draft, appLocked, sharedAttachments, onSharedAttachmentsConsumed, onDraftChange, onBack, selectedChat, messages, outgoing = [], beginOutgoing, onDismissOutgoing, onRetryOutgoing, onCancelOutgoing, chatLoad = readyLoad, historyLoad = readyLoad, onRetryChats = () => {}, onRetryHistory = () => {}, onSendMessage, onPanelChange, onMessagesChange, onDeleteSelection, onDeleteMessage, onRestoreMessage, chats, onForward, busy=false, preview=true, onPatchMessage, onOpenChat, onSendCard, onQuickSwitch, onRemind, reminderJump, onReminderJumpHandled }: ChatAreaProps) {
  const [share, setShare] = useState<"location" | "contact" | "event" | null>(null);
  const [contact, setContact] = useState<{ userId?: string } | null>(null);
  const [infoId, setInfoId] = useState<string | null>(null);
  const { toast } = useToast();
  const { fetch } = useAxios();
  const [download, setDownload] = useState<ActiveDownload | null>(null);
  const downloadController = useRef<AbortController | null>(null);
  useEffect(() => () => { downloadController.current?.abort(); downloadController.current = null; }, []);
  const cancelDownload = () => downloadController.current?.abort();
  const { peerTyping, peerActivity, onTyping } = useChatTyping(selectedChat?.id, !preview && !selectedChat?.group && !selectedChat?.self);

  const [previewId, setPreviewId] = useState<string | null>(null);
  const previewFocus = useRef<HTMLElement | null>(null);
  const visualMessages = messages.filter(isVisual);
  const reply = messages.find(message => message.id === draft?.replyId);
  const [edit, setEdit] = useState<{id: string; text: string} | null>(null);
  const [selection, setSelection] = useState<Set<string> | null>(null);
  const clearThrough = useRef("");
  const root = useRef<HTMLDivElement>(null);
  const [chatAccent, setChatAccent] = useState<ChatAccent | null>(() => getChatAccent(selectedChat?.id));

  useEffect(() => {
    setChatAccent(getChatAccent(selectedChat?.id));
  }, [selectedChat?.id]);

  useEffect(() => {
    const onAccent = (e: Event) => {
      const detail = (e as CustomEvent<{ chatId?: string; accent?: ChatAccent | null }>).detail;
      if (detail?.chatId && detail.chatId === selectedChat?.id) setChatAccent(detail.accent ?? null);
    };
    window.addEventListener("bliss:chat-accent", onAccent);
    return () => window.removeEventListener("bliss:chat-accent", onAccent);
  }, [selectedChat?.id]);
  const confirmTrigger = useRef<HTMLButtonElement | null>(null);
  const [confirm, setConfirm] = useState<"clear" | "delete" | null>(null);
  const [forward, setForward] = useState<string[] | null>(null);
  const selected = messages.filter(m => selection?.has(m.id));
  const toggle = (id: string) => {
    if (selection && selection.size >= 500 && !selection.has(id)) {
      toast({ title: "Select up to 500 messages at once" });
      return;
    }
    setSelection(prev => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next.size ? next : null;
    });
  };
  useEffect(() => {
    if (!selectedChat) return;
    const escape = (e: KeyboardEvent) => {
      if (e.key !== "Escape" || e.defaultPrevented || e.repeat || e.isComposing || isAndroidOverlayEscape(e)) return;
      // Radix handles the topmost overlay; never also dismiss its chat.
      if (document.querySelector('[role="dialog"][data-state="open"],[role="menu"][data-state="open"],[role="alertdialog"][data-state="open"],[data-bliss-escape-layer]')) return;
      if (e.target instanceof HTMLSelectElement || confirm || forward) return;
      e.preventDefault();
      if (selection) setSelection(null);
      else {
        const active = document.querySelector<HTMLElement>('[aria-current="true"][data-sidebar="menu-button"]');
        onBack();
        requestAnimationFrame(() => active?.isConnected && active.focus({ preventScroll: true }));
      }
    };
    window.addEventListener("keydown", escape);
    return () => window.removeEventListener("keydown", escape);
  }, [selectedChat, selection, confirm, forward, onBack]);
  useAndroidBack(50, () => {
    if (!selectedChat) return false;
    if (busy || confirm || forward || edit || download || document.querySelector("[data-chat-composer][data-bliss-switch-blocked]")) return true;
    if (!selection && document.querySelector("[data-bliss-switch-blocked]")) return true;
    if (selection) setSelection(null);
    else onBack();
    return true;
  });
  const remove = async (scope: DeleteScope | "clear") => {
    const ids = scope === "clear" ? [clearThrough.current] : selected.map(m => m.id).filter(id => !isLocalMessage(id));
    if (await onDeleteSelection(scope, ids)) {
      if (scope === "clear" || ids.includes(draft?.replyId ?? "")) onDraftChange({ replyId: undefined });
      setConfirm(null);
      setSelection(null);
    }
  };
  const [securityOpen, setSecurityOpen] = useState(false);
  const forwarding = useRef(false);
  const [forwardBusy, setForwardBusy] = useState(false);
  const [forwardSearch, setForwardSearch] = useState("");
  const find = (id: string) => messages.find(m => m.id === id);
  const handleEditMessage = (id: string, text: string) => { if (find(id)?.isOwn) setEdit({id, text}); };
  const handleDeleteMessage = (id: string, scope: DeleteScope) => { const m = find(id); if (m && (scope === 'me' || m.isOwn)) void onDeleteMessage(id, scope); };
  const handleCopyMessage = async (text: string) => {
    try { await navigator.clipboard.writeText(text); toast({title: "Copied"}); }
    catch { toast({title: "Clipboard unavailable", variant: "destructive"}); }
  };
  const findingReply = useRef(false);
  const jumpToReply = async (id: string) => {
    const scope = root.current;
    if (!scope || findingReply.current) return;
    if (scope.querySelector(`[data-message="${CSS.escape(id)}"]`) || find(id)) {
      jumpToMessage(id, undefined, scope);
      return;
    }
    findingReply.current = true;
    try {
      const found = await onFindOlderReply?.(id);
      if (!scope.isConnected) return;
      if (found) jumpToMessage(id, () => toast({ title: "Original message unavailable" }), scope);
      else toast({ title: "Original message not found", description: onLoadEarlier ? "Load earlier messages and try again, or it may have been deleted." : "It may have been deleted or expired." });
    } finally { findingReply.current = false; }
  };
  const handledReminder = useRef<number>();
  useEffect(() => {
    if (!reminderJump || handledReminder.current === reminderJump.request || historyLoad.pending) return;
    handledReminder.current = reminderJump.request;
    onReminderJumpHandled?.(reminderJump.request);
    if (historyLoad.failed || !historyLoad.hasSnapshot) {
      toast({title:"Could not open reminder",description:"Retry the conversation, then open the reminder again."});
      return;
    }
    const m = find(reminderJump.messageId);
    if (m && !reminderEligible(m)) {
      toast({title:"Original message unavailable"});
      return;
    }
    void jumpToReply(reminderJump.messageId);
  // The request ID makes this one-shot; the current render supplies the
  // authorized history, bounded older-message lookup and scoped DOM root.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [reminderJump, historyLoad.pending, historyLoad.failed, historyLoad.hasSnapshot]);
  const handleReplyMessage = (id: string) => {
    if (selectedChat?.official) { toast({ title: READ_ONLY_CHAT_MESSAGE }); return; }
    onDraftChange({ replyId: id });
  };
  const openRecoverySetup = useRecoverySetup(onPanelChange);
  // The owner's Approve / Decline on an account request in the Bliss chat.
  const decideRequest = async (userId: string, approve: boolean) => {
    const r = await fetch("/platform/requests/" + encodeURIComponent(userId), { method: "POST", data: { approve } });
    if (r.status === 200) toast({ title: approve ? "Account approved" : "Account declined" });
    else toast({
      title: r.status === 404 ? "This request was already decided" : "Couldn't save your decision",
      description: r.status === 404 ? undefined : r.status === 403 ? "Only the owner of this Bliss server can approve accounts." : "Please try again.",
      variant: r.status === 404 ? undefined : "destructive",
    });
    // The server rewrites the note with the verdict; show it.
    if (r.status === 200 || r.status === 404) onRetryHistory();
    return r.status === 200;
  };
  const handleSwipeReply = (id: string) => {
    const target = find(id);
    if (!target || target.deleted || target.system || target.e2eeError || target.attachment?.viewOnce ||
      selection || busy || selectedChat?.blocked) return;
    handleReplyMessage(id);
    // Synchronous focus on the touch release lets mobile browsers open the keyboard.
    root.current?.querySelector<HTMLInputElement>("[data-bliss-composer]")?.focus({preventScroll:true});
  };
  const canForward = (m: Message) => !m.deleted && !m.system && !m.e2eeError && !m.attachment?.viewOnce;
  const beginForward = (items: Message[]) => {
    if (!items.length || !items.every(canForward)) {
      toast({title: "Remove call events, deleted, unavailable or view-once messages before forwarding."});
      return;
    }
    setForwardSearch("");
    setForward(items.map(m => m.id));
  };
  const handleForwardMessage = (id: string) => beginForward(messages.filter(m => m.id === id));
  const unblock = async () => {
    if (!selectedChat) return;
    const r = await fetch("/chats/" + encodeURIComponent(selectedChat.id) + "/block", { method: "DELETE" });
    if (r.status !== 200) toast({ title: "Could not unblock", variant: "destructive" });
  };
  const handlePinMessage = (id: string) => onMessagesChange(messages.map(m => m.id === id ? {...m, pinned: !m.pinned} : m));
  const handleBookmarkMessage = (id: string) => {
    onMessagesChange(messages.map(m => m.id === id ? {...m, bookmarked: !m.bookmarked} : m));
  };
  const handleShareMessage = async (id: string) => {
    const m = find(id); if (!m) return;
    if (navigator.share) { try { await navigator.share({text: m.text}); } catch { /* cancelled or unavailable */ } }
    else await handleCopyMessage(m.text);
  };
  const reacting = useRef<Record<string, number>>({});
  const pendingReactions = useRef(new Map<string, number>());
  const handleReact = async (id: string, emoji: string) => {
    const m = find(id); if (!m || m.deleted) return;
    const before = m.reactions;
    onPatchMessage?.(id, { reactions: applyReaction(before, emoji) });
    if (preview || !selectedChat) return;
    const attempt = (reacting.current[id] || 0) + 1;
    reacting.current[id] = attempt;
    pendingReactions.current.set(id, (pendingReactions.current.get(id) ?? 0) + 1);
    try {
      const r = await fetch("/chats/" + encodeURIComponent(selectedChat.id) + "/messages/" + encodeURIComponent(id) + "/reaction", { method: "PUT", data: { emoji } });
      if (r.status !== 200 && reacting.current[id] === attempt) {
        onPatchMessage?.(id, { reactions: before });
        toast({ title: isReadOnlyChat(r.status, r.data) ? READ_ONLY_CHAT_MESSAGE : "Reaction not sent", variant: "destructive" });
      } else if (r.status === 200 && reacting.current[id] === attempt && typeof r.data?.emoji === "string" && r.data.emoji !== emoji) {
        // Sticker reactions come back under their shared key.
        onPatchMessage?.(id, { reactions: applyReaction(before, r.data.emoji) });
      }
    } finally {
      const count = (pendingReactions.current.get(id) ?? 1) - 1;
      if(count > 0) pendingReactions.current.set(id,count); else pendingReactions.current.delete(id);
    }
  };
  const handleQuickReact = (id: string) => {
    const m = find(id);
    if (!quickReaction.enabled || !selectedChat || selectedChat.group || selectedChat.blocked ||
      busy || selection || !m || !quickReactEligible(m) || pendingReactions.current.has(id)) return;
    void handleReact(id, quickReactionValue(m.reactions, quickReaction.emoji));
  };
  const handleSaveSticker = async (id: string) => {
    if (preview || !selectedChat) return;
    const m = find(id);
    let r: { status: number };
    if (m?.attachment?.encrypted) {
      const png = await decryptedMedia(selectedChat.id, id, m.attachment).catch(() => null);
      r = png ? await fetch("/stickers", { method: "POST", data: png, headers: { "Content-Type": "image/png" }, timeout: 60000 }) : { status: 0 };
    } else r = await fetch("/chats/" + encodeURIComponent(selectedChat.id) + "/messages/" + encodeURIComponent(id) + "/sticker", { method: "POST" });
    toast(r.status === 201 ? { title: "Saved to your stickers" } : r.status === 200 ? { title: "Already in your stickers" }
      : { title: "Sticker not saved", description: r.status === 409 ? "You can keep up to 120 stickers." : undefined, variant: "destructive" });
  };
  const [reported, setReported] = useState<Message | null>(null);
  const handleReportMessage = (id: string) => {
    if (preview) return toast({title: "Sign in to report messages"});
    setReported(messages.find(m => m.id === id && !m.isOwn) ?? null);
  };
  const handleMessageInfo = (id: string) => {
    const m = find(id);
    if (!m) return;
    if (!preview && m.isOwn && !m.deleted && !m.system) setInfoId(id);
    else toast({title: "Message info", description: m.isOwn ? m.timestamp + " · " + m.status : "Received " + m.timestamp});
  };
  const handleDownloadMessage = async (id: string) => {
    const m = find(id); if (!m) return;
    if (m.attachment?.viewOnce) { toast({title: "View once media can't be saved"}); return; }
    if (downloadController.current || m.deleted || m.e2eeError) return;
    const controller = new AbortController();
    downloadController.current = controller;
    const attachment = m.attachment && selectedChat && !preview ? m.attachment : undefined;
    const name = attachment?.name ?? "message.txt";
    const active = () => downloadController.current === controller && !controller.signal.aborted;
    const progress = (snapshot: TransferProgress) => { if (active()) setDownload({ id, name, progress: snapshot }); };
    let saved = false;
    let cancelled = false;
    let failed = false;
    progress(initialTransfer);
    try {
      let blob: Blob | null = null;
      if (attachment && selectedChat) {
        if (attachment.encrypted) {
          blob = await decryptedMedia(selectedChat.id, id, attachment, false, { signal: controller.signal, progress });
        } else {
          const result = await fetch("/chats/"+encodeURIComponent(selectedChat.id)+"/messages/"+encodeURIComponent(id)+"/attachment", {
            timeout:180000,responseType:"blob",signal:controller.signal,
            onDownloadProgress: event => progress({ phase:"downloading", loaded:event.loaded, total:event.total }),
          });
          if (result.status === 200 && result.data instanceof Blob) blob = result.data;
        }
      } else blob = new Blob([m.text], { type: "text/plain" });
      if (!active()) return;
      if (!blob) throw Error("Download failed");
      progress({ phase:"preparing", loaded:blob.size });
      if (attachment?.mime && blob.type !== attachment.mime) blob = new Blob([blob], { type: attachment.mime });
      const result = await saveLocalBlob(blob, name, { signal: controller.signal, progress });
      cancelled = result === "cancelled";
      saved = !cancelled;
      if (saved) toast({ title: result === "saved" ? "File saved" : "File ready to save" });
    } catch (error) {
      failed = error instanceof IncompleteSaveError || active();
      if (failed) toast({title:"Save failed",description:error instanceof Error ? error.message : "Try downloading this file again.",variant:"destructive"});
    } finally {
      if (downloadController.current === controller) {
        downloadController.current = null;
        setDownload(null);
        if (!saved && !failed && (cancelled || controller.signal.aborted)) toast({title:"Save cancelled"});
      }
    }
  };

  const forwardOne = async (chatId: string, forward: Message) => {
      if (!selectedChat || !canForward(forward)) return false;
      if (!forward.attachment) return onForward(chatId, forward.text, forward.card);
      if (preview) { toast({title: "Attachment forwarding unavailable in preview"}); return false; }
      const att = forward.attachment;
      const finish = beginOutgoing?.(chatId, attachmentCaption(forward) || (att.kind === "sticker" ? "Sticker" : att.kind === "gif" ? "GIF" : "Forwarded " + att.name));
      let data: Blob | null = null;
      if (att.encrypted) data = await decryptedMedia(selectedChat.id, forward.id, att).catch(() => null);
      else {
        const source = await fetch("/chats/" + encodeURIComponent(selectedChat.id) + "/messages/" + encodeURIComponent(forward.id) + "/attachment", {timeout:180000,responseType: "blob"});
        if (source.status === 200 && source.data instanceof Blob) data = source.data;
      }
      if (!data || data.size !== att.size || data.size > 25 * 1024 * 1024) {
        finish?.({status:0,data:{code:"FILE_UNAVAILABLE"}});
        toast({title: "Could not retrieve attachment", variant: "destructive"}); return false;
      }
      const source = data;
      const caption = attachmentCaption(forward);
      if (!validCaption(caption)) { finish?.({status:400}); toast({title: "Caption is too long to forward", variant: "destructive"}); return false; }
      const result = await sendFile(fetch, chatId, async () => {
        const file = new File([source], att.name, {type: att.mime || "application/octet-stream"});
        return {data: file, name: att.name, mime: att.mime, kind: att.kind, caption, forwarded: true, meta: att.kind ? {width: att.width, height: att.height} : await describeMedia(file)};
      }, { requireEncrypted: chats.find(c => c.id === chatId)?.encrypted }, () => fetch("/chats/" + encodeURIComponent(chatId) + "/attachments?" + new URLSearchParams({name: att.name}), {method: "POST", data: source,timeout:180000, headers: {"Content-Type": "application/octet-stream", ...plainCaptionHeaders(caption)}}));
      finish?.(result);
      if (result.status !== 201) { toast({title: isReadOnlyChat(result.status, result.data) ? READ_ONLY_CHAT_MESSAGE : "Attachment forwarding failed", variant: "destructive"}); return false; }
      return true;
  };
  const forwardTo = async (chatId: string) => {
    if (!forward || !selectedChat || forwarding.current || busy) return;
    forwarding.current = true;
    setForwardBusy(true);
    try {
      for (const [index, id] of forward.entries()) {
        const item = find(id);
        if (!item || !await forwardOne(chatId, item)) {
          toast({title: `Forwarded ${index} of ${forward.length}. Check the remaining messages.`});
          return;
        }
        // Retrying a partial transfer must not duplicate successful sends.
        setForward(forward.slice(index + 1));
        setSelection(prev => {
          if (!prev) return null;
          const next = new Set(prev);
          next.delete(id);
          return next.size ? next : null;
        });
      }
      setForward(null);
      toast({title: forward.length === 1 ? "Message forwarded" : `${forward.length} messages forwarded`});
    } catch {
      toast({title: "Forwarding failed", variant: "destructive"});
    } finally {
      forwarding.current = false;
      setForwardBusy(false);
    }
  };

  if (!selectedChat) {
    if (!chatLoad.hasSnapshot || (!chats.length && !canShowEmpty(chatLoad))) return (
      <section className="flex min-h-0 flex-1 items-center justify-center overflow-y-auto bg-background p-5" aria-label="Conversation loading">
        <div className="w-full max-w-sm"><ChatLoadFeedback state={chatLoad} kind="chats" onRetry={onRetryChats} announce={false} /></div>
      </section>
    );
    return <WelcomePane chatCount={chats.length} onPanelChange={onPanelChange} preview={preview} />;
  }

  return (
    <div ref={root} data-chat-accent={chatAccent || undefined} data-bliss-switch-blocked={selection || edit || download ? true : undefined} className="relative flex-1 flex flex-col min-h-0 min-w-0 overflow-hidden">
      <ChatWallpaper chatId={preview ? undefined : selectedChat.id} />
      {reported && <ReportDialog chat={selectedChat} message={reported} close={() => setReported(null)} />}
      {!preview && <EncryptionDialog chat={selectedChat} open={securityOpen} onOpenChange={setSecurityOpen} />}
      {onSendCard && <ShareLocationDialog open={share === "location"} onOpenChange={o => { if (!o) setShare(null); }} onSend={onSendCard} />}
      {onSendCard && <ShareContactDialog open={share === "contact"} onOpenChange={o => { if (!o) setShare(null); }} chats={chats} onSend={onSendCard} />}
      {onSendCard && !selectedChat.group && <ShareEventDialog open={share === "event"} onOpenChange={o => { if (!o) setShare(null); }} onSend={onSendCard} />}
      {!preview && <MessageInfo chat={selectedChat} message={messages.find(m => m.id === infoId) ?? null} onOpenChange={open => { if (!open) setInfoId(null); }} />}
      {!preview && !selectedChat.self && <ContactInfo chat={selectedChat} userId={contact?.userId} open={!!contact} onOpenChange={open => { if (!open) setContact(null); }}
        messages={messages} onOpenMedia={id => { previewFocus.current = root.current?.querySelector<HTMLElement>('[title="Contact info"]') ?? null; setPreviewId(id); }} onOpenChat={id => onOpenChat?.(id)} onVerify={() => setSecurityOpen(true)} />}
      {selection ? (
        <div className="bliss-island relative z-[1] mx-2 mt-2 flex h-14 shrink-0 items-center gap-2 rounded-full px-2 sm:mx-4 sm:mt-4">
          <Button variant="ghost" size="icon" aria-label="Cancel selection" onClick={() => setSelection(null)}><X size={20}/></Button>
          <span className="flex-1 text-sm font-semibold" aria-live="polite">{selected.length} selected</span>
          <Button variant="ghost" size="icon" aria-label="Forward selected" title="Forward" disabled={busy || !selected.length} onClick={() => beginForward(selected)}><Forward size={20}/></Button>
          <Button variant="ghost" size="icon" aria-label="Delete selected" title="Delete" disabled={busy || !selected.length} onClick={event => { confirmTrigger.current = event.currentTarget; setConfirm("delete"); }}><Trash2 size={20}/></Button>
        </div>
      ) : <ChatHeader onQuickSwitch={!download && !edit ? onQuickSwitch : undefined} historyAvailable={historyLoad.hasSnapshot && (messages.length > 0 || canShowEmpty(historyLoad))} onSelectMessages={() => setSelection(new Set())} onClear={() => {
        if (!historyLoad.hasSnapshot || (!messages.length && !canShowEmpty(historyLoad))) return;
        if (!messages.length) return toast({ title: "Chat already empty" });
        const lastConfirmed = [...messages].reverse().find(m => !isLocalMessage(m.id));
        if (!lastConfirmed) return toast({ title: "Chat already empty" });
        clearThrough.current = lastConfirmed.id;
        confirmTrigger.current = root.current?.querySelector<HTMLButtonElement>("[data-chat-options-trigger]") ?? null;
        setConfirm("clear");
      }} previewMessages={preview || selectedChat.encrypted ? messages : undefined} onBack={onBack} selectedChat={selectedChat} typing={peerTyping} typingLabel={peerActivity === "recording" ? "Recording audio…" : "Typing…"} onVerify={preview ? undefined : () => setSecurityOpen(true)} onContactInfo={preview || selectedChat.self ? undefined : () => setContact({})} onViewMember={preview ? undefined : userId => setContact({ userId })} />}
      {messages.filter(m => m.pinned).slice(-1).map(m => <div key={m.id} className="bliss-island relative z-[1] mx-2 mt-1 flex shrink-0 items-center gap-2 rounded-full py-1 pl-4 pr-1.5 text-sm sm:mx-4"><Pin className="h-4 w-4 shrink-0 text-emerald-600 dark:text-emerald-400"/><span className="flex-1 min-w-0 truncate"><span className="font-semibold text-emerald-600 dark:text-emerald-400">Pinned · </span><PackedEmojiText text={m.text} /></span> <Button variant="ghost" size="sm" onClick={() => handlePinMessage(m.id)}>Unpin</Button></div>)}
      
      <Dialog open={!!confirm} onOpenChange={open => { if (!open && !busy) setConfirm(null); }}>
        <DialogContent data-bliss-dialog-purpose="chat-confirm" className="max-w-sm w-[calc(100%-1.5rem)] rounded-[28px]" onCloseAutoFocus={event => {
          // A delayed focus callback from a previous close must not steal focus
          // from a rapidly reopened confirmation.
          if (document.querySelector('[data-bliss-dialog-purpose="chat-confirm"][data-state="open"]')) { event.preventDefault(); return; }
          const trigger = confirmTrigger.current;
          confirmTrigger.current = null;
          if (trigger?.isConnected) { event.preventDefault(); trigger.focus({ preventScroll: true }); }
        }}>
          <DialogHeader className="text-left pr-6"><DialogTitle>{confirm === "clear" ? "Clear chat?" : `Delete ${selected.length} selected?`}</DialogTitle></DialogHeader>
          <DialogDescription className="leading-relaxed">
            {confirm === "clear" ? selectedChat.self ? "This removes your saved messages from this private chat across your devices." : "This removes all messages and call events in this chat for you across your devices. Other participants keep their history. Your separate call log stays." : "Delete for me removes these messages only from your account."}
          </DialogDescription>
          <Button variant="outline" disabled={busy} onClick={() => setConfirm(null)}>Cancel</Button>
          {confirm === "clear" ? <Button variant="destructive" className="bliss-danger-button" disabled={busy || !messages.length} onClick={() => remove("clear")}>Clear for me</Button> :
            <>
              <Button variant="destructive" disabled={busy || !selected.length} onClick={() => remove("me")}>Delete for me</Button>
              {selected.length > 0 && selected.every(m => !m.system && canDeleteMessageForEveryone(m)) &&
                <Button variant="destructive" disabled={busy} onClick={() => remove("everyone")}>Delete for everyone</Button>}
            </>}
        </DialogContent>
      </Dialog>
      {download && !previewId && <DownloadProgressRow download={download} onCancel={cancelDownload} />}
      <MessagesArea selection={selection} toggle={toggle}
        encrypted={!!selectedChat.encrypted} self={selectedChat.self}
        official={!!selectedChat.official}
        onDecideRequest={preview ? undefined : decideRequest}
        onRecoverySetup={preview ? undefined : () => void openRecoverySetup()}
        onSecurityNotice={preview ? undefined : () => setSecurityOpen(true)}
        onAuthor={preview || selectedChat.self ? undefined : userId => setContact({ userId })}
        onLoadEarlier={onLoadEarlier}
        messages={messages} outgoing={outgoing} onDismissOutgoing={onDismissOutgoing} onRetryOutgoing={onRetryOutgoing} onCancelOutgoing={onCancelOutgoing} onJumpToReply={jumpToReply}
        loadState={historyLoad}
        onRetry={onRetryHistory}
        onEditMessage={handleEditMessage}
        onDeleteMessage={handleDeleteMessage}
        onRestoreMessage={id => void onRestoreMessage(id)}
        contactName={selectedChat?.group ? undefined : selectedChat?.name}
        chatId={preview ? undefined : selectedChat?.id}
        onCopyMessage={handleCopyMessage}
        onReplyMessage={handleReplyMessage}
        onSwipeReply={busy || selectedChat.blocked || selectedChat.official ? undefined : handleSwipeReply}
        onForwardMessage={handleForwardMessage}
        onPinMessage={handlePinMessage}
        onShareMessage={handleShareMessage}
        onBookmarkMessage={handleBookmarkMessage}
        onRemindMessage={!preview && !selectedChat.group && !selection && !busy ? onRemind : undefined}
        onReportMessage={handleReportMessage}
        onMessageInfo={handleMessageInfo}
        onDownloadMessage={handleDownloadMessage}
        onReactMessage={selectedChat.official ? undefined : (id, emoji) => void handleReact(id, emoji)}
        favouriteReaction={selectedChat.group ? undefined : quickReaction.emoji}
        onQuickReact={quickReaction.enabled && !selectedChat.group && !selectedChat.blocked && !selectedChat.official && !busy && !selection ? handleQuickReact : undefined}
        onSaveSticker={preview ? undefined : id => void handleSaveSticker(id)}
        onPreviewMessage={preview ? undefined : id => {previewFocus.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;setPreviewId(id);}}
      />

      {draft?.replyId && (
        <div data-reply-preview className="bliss-island relative z-[1] mx-2 flex shrink-0 items-center gap-2 rounded-3xl p-1.5 sm:mx-4">
          <div className="min-w-0 flex-1 rounded-[18px] bg-muted px-4 py-2">
            <p className="text-xs font-semibold text-emerald-700 dark:text-emerald-400">
              {reply ? (reply.isOwn ? "You" : reply.author || selectedChat.name) : historyLoad.pending && !historyLoad.hasSnapshot ? "Loading original message…" : !historyLoad.hasSnapshot || historyLoad.failed ? "Couldn’t load original message" : "Original message unavailable"}
            </p>
            <p className="truncate text-sm text-muted-foreground">
              <PackedEmojiText text={reply ? reply.text || reply.attachment?.name || "" : historyLoad.pending && !historyLoad.hasSnapshot ? "Your reply draft is saved." : "Cancel reply to send as a new message."} />
            </p>
          </div>
          <Button size="icon" variant="ghost" aria-label="Cancel reply" onClick={() => onDraftChange({ replyId: undefined })}>
            <X className="h-4 w-4" />
          </Button>
        </div>
      )}
      {selectedChat.official ? (
        <div className="bliss-island relative mx-2 mb-[max(.75rem,env(safe-area-inset-bottom))] shrink-0 rounded-3xl px-4 py-4 text-center text-sm text-muted-foreground sm:mx-4 sm:mb-4" data-testid="official-chat-footer">
          {OFFICIAL_CHAT_NOTE}
        </div>
      ) : selectedChat.blocked ? (
        <div className="bliss-island relative mx-2 mb-[max(.75rem,env(safe-area-inset-bottom))] shrink-0 rounded-3xl px-4 py-4 text-center text-sm sm:mx-4 sm:mb-4">
          <p className="text-muted-foreground">You blocked {selectedChat.name}.</p>
          <Button variant="link" className="h-auto p-0 font-semibold text-emerald-700 dark:text-emerald-400" onClick={() => void unblock()}>Unblock to send messages</Button>
        </div>
      ) : <EnhancedMessageInput
        appLocked={appLocked} sharedAttachments={sharedAttachments} onSharedAttachmentsConsumed={onSharedAttachmentsConsumed}
        message={draft?.text ?? ""} attachmentRecipient={selectedChat.name} allowViewOnce={!selectedChat.self}
        setMessage={text => onDraftChange({ text })}
        onTyping={onTyping} disabled={busy || (!!draft?.replyId && !reply)} extraAttachments={onSendCard ? [{ label: "Location", icon: MapPin, color: "bg-red-500", onSelect: () => setShare("location") }, { label: "Contact", icon: UserRound, color: "bg-sky-600", onSelect: () => setShare("contact") }, ...(!selectedChat.group && selectedChat.encrypted ? [{ label: "Event", icon: CalendarDays, color: "bg-rose-500", onSelect: () => setShare("event") }] : [])] : []} extraAction={<StickerPanel chatId={preview ? undefined : selectedChat.id} disabled={busy} beginOutgoing={beginOutgoing} />} onAttachment={preview ? undefined : async (picked, signal, progress, options) => {
        // N58: photos from the send preview are recompressed for the chosen quality
        // (EXIF stripped, orientation kept). Documents and direct uploads stay as they are.
        const { file, hd } = options?.hd === undefined ? { file: picked, hd: false } : await preparePhoto(picked, options.hd ? "hd" : "standard");
        const chat = encodeURIComponent(selectedChat.id);
        const caption = options?.viewOnce ? "" : options?.caption?.trim() || "";
        if (signal.aborted || !validCaption(caption) || (selectedChat.self && options?.viewOnce)) return "failed";
        if (options?.viewOnce) { // no thumbnail or preview metadata
          if (!/^(image|video)\//.test(file.type)) { toast({title:'Upload failed',description:'View once works with photos and videos.',variant:'destructive'}); return 'failed'; }
          const finish = beginOutgoing?.(selectedChat.id, file.type.startsWith("video/") ? "View once video" : "View once photo");
          const once = await sendFile(fetch, selectedChat.id, {data: file, name: file.name, mime: file.type, viewOnce: true, hd}, {signal, progress, requireEncrypted: selectedChat.encrypted},
            () => fetch('/chats/'+chat+'/attachments?'+new URLSearchParams({name: file.name, viewOnce: '1'}),{method:'POST',data:file,timeout:180000,headers:{'Content-Type':'application/octet-stream'},signal,onUploadProgress:e=>progress(Math.round(e.loaded/file.size*100))}));
          finish?.(once);
          const outcome = attachmentOutcome(once.status, once.data?.code);
          if (outcome !== 'sent' && !signal.aborted) toast({title:outcome==='uncertain'?'Delivery not confirmed':'Upload failed',description:outcome==='uncertain'?'Check the chat before sending this file again.':once.data?.code==='VIEW_ONCE_MEDIA'?'View once works with photos and videos.':once.data?.code==='BLOCKED'?"You can't send messages in this chat.":(once.data?.code==='E2EE_UNAVAILABLE'||once.data?.code==='E2EE_PREPARATION_FAILED')?"Couldn't encrypt it on this browser. Reload and try again.":'Please try again.',variant:'destructive'});
          return outcome;
        }
        const label = file.type.startsWith("image/") ? "Photo" : file.type.startsWith("video/") ? "Video" : file.type.startsWith("audio/") ? "Audio message" : file.name;
        const finish = beginOutgoing?.(selectedChat.id, caption ? label + " · " + caption : label);
        const meta = await describeMedia(file).catch(() => ({} as Awaited<ReturnType<typeof describeMedia>>));
        if (signal.aborted) { finish?.({ status: 0, data: { code: "ABORTED_BEFORE_SEND" } }); return "failed"; }
        const result = await sendFile(fetch, selectedChat.id, {data: file, name: file.name, mime: file.type, meta, caption, hd}, {signal, progress, requireEncrypted: selectedChat.encrypted}, async () => {
        if (signal.aborted) return {status:0,data:{code:'ABORTED_BEFORE_SEND'}};
        let params: Record<string, string> = {name: file.name, ...metaParams(meta)};
        if (meta.thumb) {
          const thumb = await fetch('/chats/'+chat+'/thumbnails', {method:'POST', data: meta.thumb, headers:{'Content-Type':'image/jpeg'}, signal});
          if (thumb.status === 201 && thumb.data?.id) params.thumb = thumb.data.id;
        }
        const send = () => signal.aborted ? Promise.resolve({status:0,data:{code:'ABORTED_BEFORE_SEND'}}) : fetch('/chats/'+chat+'/attachments?'+new URLSearchParams(params),{method:'POST',data:file,timeout:180000,headers:{'Content-Type':'application/octet-stream',...plainCaptionHeaders(caption)},signal,onUploadProgress:e=>progress(Math.round(e.loaded/file.size*100))});
        let result = await send();
        if (result.status === 400 && result.data?.code === 'INVALID_MEDIA_META' && !signal.aborted) { params = {name: file.name}; result = await send(); }
        return result;
        });
        finish?.(result);
        const outcome = attachmentOutcome(result.status, result.data?.code);
        if(outcome!=='sent' && !signal.aborted) toast({title:outcome==='uncertain'?'Delivery not confirmed':'Upload failed',description:outcome==='uncertain'?'Check the chat before sending this file again.':result.data?.code==='ATTACHMENT_QUOTA'?'512 MiB storage limit reached. Delete older files.':['E2EE_UNAVAILABLE','E2EE_PREPARATION_FAILED'].includes(result.data?.code)?"Couldn't prepare encrypted media on this browser. Reload and try again.":'Choose a file up to 25 MiB or retry later.',variant:'destructive'});
        return outcome;
      }} onSendMessage={(text, fx) => onSendMessage(text, reply ? {
        id: reply.id,
        text: reply.text,
        sender: reply.isOwn ? "You" : reply.author || selectedChat.name,
      } : undefined, fx)} />}
      {!preview && previewId && <MediaViewer chatId={selectedChat.id} items={visualMessages} startId={previewId}
        onClose={() => { setPreviewId(null); requestAnimationFrame(() => { if (previewFocus.current?.isConnected) previewFocus.current.focus({ preventScroll: true }); }); }}
        onDownload={id => void handleDownloadMessage(id)} download={download} onCancelDownload={cancelDownload}
        senderName={m => m.isOwn ? "You" : m.author || selectedChat.name}
        renderActions={m => <MessageMenu messageId={m.id} messageText={m.text} isOwn={m.isOwn} canDeleteForEveryone={canDeleteMessageForEveryone(m)}
          onDelete={(id, scope) => handleDeleteMessage(id, scope)} onReply={id => { setPreviewId(null); handleReplyMessage(id); }}
          onForward={id => { setPreviewId(null); handleForwardMessage(id); }} onPin={handlePinMessage} onBookmark={handleBookmarkMessage}
          onRemind={!selectedChat.group && !busy && onRemind && reminderEligible(m) ? id => { setPreviewId(null); onRemind(id, previewFocus.current); } : undefined}
          onReport={id => { setPreviewId(null); handleReportMessage(id); }} onInfo={handleMessageInfo} onDownload={id => void handleDownloadMessage(id)}
          onCopy={handleCopyMessage} onShare={handleShareMessage} />} />}
      <Dialog open={!!edit} onOpenChange={open => !open && setEdit(null)}><DialogContent><DialogHeader><DialogTitle>Edit message</DialogTitle></DialogHeader><Input value={edit?.text || ""} onChange={e => setEdit(prev => prev ? {...prev, text: e.target.value} : null)}/><Button disabled={busy || !edit?.text.trim()} onClick={async () => {if(edit && await onMessagesChange(messages.map(m => m.id === edit.id ? {...m, text: edit.text.trim(), edited: true} : m))) setEdit(null);}}>Save</Button></DialogContent></Dialog>
      <Dialog open={!!forward} onOpenChange={open => !open && !forwardBusy && setForward(null)}><DialogContent className="rounded-2xl max-h-[90dvh] overflow-y-auto"><DialogHeader><DialogTitle>{forwardBusy ? "Forwarding…" : "Forward message"}</DialogTitle></DialogHeader><div className="rounded-xl border-l-4 border-emerald-500 bg-emerald-50 dark:bg-emerald-950/40 p-3 text-sm line-clamp-3">{forward?.length === 1 ? find(forward[0])?.text || find(forward[0])?.attachment?.name : forward?.length + " messages"}</div><div className="relative"><Search className="absolute left-3 top-3 h-4 w-4 text-muted-foreground"/><Input className="pl-9 rounded-xl" placeholder="Search conversations" value={forwardSearch} onChange={e => setForwardSearch(e.target.value)}/></div><div className="max-h-64 overflow-y-auto space-y-1">{chats.filter(c => !c.blocked && !c.official && c.id !== selectedChat.id && (c.name.toLowerCase().includes(forwardSearch.toLowerCase()) || (c.self && "message yourself you".includes(forwardSearch.toLowerCase())))).map(c => <button key={c.id} className="flex w-full items-center gap-3 rounded-xl p-3 text-left hover:bg-emerald-50 dark:hover:bg-emerald-950/40" disabled={busy || forwardBusy} onClick={() => void forwardTo(c.id)}><span className="grid h-10 w-10 shrink-0 place-items-center rounded-full bg-gradient-to-br from-emerald-400 to-teal-500 text-white font-semibold">{c.name.split(" ").map(n=>n[0]).slice(0,2).join("")}</span><span className="flex min-w-0 flex-1 items-center gap-1.5 text-sm font-medium"><span className="truncate">{c.name}</span>{c.self && <SelfChatBadge />}</span><Forward className="h-4 w-4 text-emerald-600"/></button>)}</div></DialogContent></Dialog>
    </div>
  );
}
