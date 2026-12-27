import type { SharedAttachments } from './android/NativeShareTray';
import { isAndroidDialogEscape } from "@/lib/android-back";

import React, { useState, useRef, useEffect, useLayoutEffect } from 'react';
import { Send, Paperclip, Mic, Image, Camera, FileText, Eye, Bold, Italic, Strikethrough, Code, X, type LucideIcon } from 'lucide-react';
import { MessageFxPicker } from './MessageFxPicker';
import { effectInfo, styleLabel, type MessageFx } from '@/lib/message-fx';
import { Button } from '@/components/ui/button';
import { useToast } from '@/hooks/use-toast';
import { EmojiPicker } from './EmojiPicker';
import { EmojiGlyph } from './emoji/PackedEmoji';
import { colonQuery, emojiSuggestions } from '@/lib/emoji-history';
import { AttachmentPreviewDialog, type AttachmentSender } from './AttachmentPreviewDialog';
import { isVisualFile, MAX_ATTACHMENT_BATCH, validAttachment } from '@/lib/attachment-drafts';
import { nativeFileSaveAvailable } from '@/lib/native-file-save';
import { nativeMediaAvailable, pickNativeMedia } from '@/lib/android-media-picker';
import { useVoiceRecording } from '@/hooks/use-voice-recording';

interface EnhancedMessageInputProps {
  message: string;
  appLocked?: boolean;
  sharedAttachments?: SharedAttachments;
  onSharedAttachmentsConsumed?: (id: string) => void;
  setMessage: (text: string) => void;
  onSendMessage: (text: string, fx?: MessageFx) => boolean | Promise<boolean> | void;
  disabled?: boolean;
  onTyping?: (active: boolean, kind?: "typing" | "recording") => void;
  onAttachment?: AttachmentSender;
  attachmentRecipient?: string;
  allowViewOnce?: boolean;
  /** Another composer button, e.g. stickers and GIFs. */
  extraAction?: React.ReactNode;
  /** More attach-menu buttons (location, contact). */
  extraAttachments?: { label: string; icon: LucideIcon; color: string; onSelect: () => void }[];
}

export const EnhancedMessageInput = ({ message, appLocked, sharedAttachments, onSharedAttachmentsConsumed, setMessage, onSendMessage, disabled, onAttachment, attachmentRecipient, allowViewOnce = true, onTyping, extraAction, extraAttachments = [] }: EnhancedMessageInputProps) => {
  const { toast } = useToast();
  const [showAttachments, setShowAttachments] = useState(false);
  const [fx, setFx] = useState<MessageFx | undefined>();
  const [selected, setSelected] = useState(false);
  // WhatsApp's ":" emoji search: type ":smi" and pick from the strip above the box.
  const [colonCaret, setColonCaret] = useState(0);
  const [colonPick, setColonPick] = useState(0);
  const [colonDismissed, setColonDismissed] = useState<string | null>(null);
  const colon = colonQuery(message, colonCaret);
  const colonKey = colon ? `${colon.start}:${colon.term}` : null;
  const colonItems = colon && colonDismissed !== colonKey ? emojiSuggestions(colon.term) : [];
  const insertColon = (emoji: string) => {
    if (!colon) return;
    const next = message.slice(0, colon.start) + emoji + message.slice(colon.start + colon.term.length + 1);
    const at = colon.start + emoji.length;
    setMessage(next); setColonPick(0); setColonCaret(at);
    requestAnimationFrame(() => { const t = inputRef.current; if (t) { t.focus(); t.setSelectionRange(at, at); } });
  };
  const attachBox = useRef<HTMLDivElement>(null);
  const voice = useVoiceRecording();
  const voiceBusy = voice.phase !== 'idle';
  // While a voice note records, the other side sees "Recording audio…", refreshed before the server's 6 s expiry.
  const recording = voice.phase === 'recording';
  useEffect(() => {
    if (!recording) return;
    onTyping?.(true, "recording");
    const keep = setInterval(() => onTyping?.(true, "recording"), 2000);
    return () => { clearInterval(keep); onTyping?.(false); };
  }, [recording]); // eslint-disable-line react-hooks/exhaustive-deps
  const fileRef=useRef<HTMLInputElement>(null);
  const pickerMode=useRef<'visual'|'once'|'document'|'audio'>('document');
  const nativePicker = useRef<AbortController | null>(null);
  const mounted = useRef(true);
  const [nativePicking, setNativePicking] = useState(false);
  const nativeMedia = nativeMediaAvailable();
  const [preview, setPreview] = useState<{ files: File[]; viewOnce: boolean; externalShare?: boolean; document?: boolean } | null>(null);
  const transfer=useRef<AbortController|null>(null);
  const [progress,setProgress]=useState<number|null>(null);
  const [batch,setBatch]=useState<{index:number;total:number}|null>(null);
  useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;transfer.current?.abort();nativePicker.current?.abort();};},[]);
  const upload=async(file:File,viewOnce=false)=>{
    if(!onAttachment || transfer.current || disabled)return false;
    if(!validAttachment(file)){toast({title:'Choose a nonempty file up to 25 MiB',variant:'destructive'});return false;}
    const controller=new AbortController();transfer.current=controller;setProgress(0);
    try{return (await onAttachment(file,controller.signal,n=>{if(!controller.signal.aborted)setProgress(Math.min(100,n));},{viewOnce})) === 'sent';}catch{if(!controller.signal.aborted)toast({title:'Upload failed',variant:'destructive'});return false;}finally{transfer.current=null;setProgress(null);}
  };
  // Several photos or videos upload one after another, so they arrive as an album.
  const uploadAll=async(list:File[],viewOnce=false)=>{
    const files=list.slice(0,MAX_ATTACHMENT_BATCH);
    if(list.length>MAX_ATTACHMENT_BATCH)toast({title:'Up to 30 files at a time'});
    for(let i=0;i<files.length;i++){
      setBatch(files.length>1?{index:i+1,total:files.length}:null);
      if(!(await upload(files[i],viewOnce)))break;
    }
    setBatch(null);
  };
  const prepareAttachments = (list: File[], mode: 'visual' | 'once' | 'document' | 'audio' | 'paste' | 'native') => {
    if (!onAttachment || disabled || voiceBusy || transfer.current || preview || sending.current || !list.length) return;
    const visual = mode === 'visual' || mode === 'once' || mode === 'native' || list.some(isVisualFile);
    if (!visual) { void uploadAll(list); return; }
    const available = list.filter(file => validAttachment(file) && (mode !== 'once' && mode !== 'visual' || isVisualFile(file)));
    const files = available.slice(0, mode === 'once' ? 1 : MAX_ATTACHMENT_BATCH);
    if (files.length < list.length) toast({ title: 'Some files were skipped', description: 'Choose nonempty files up to 25 MiB; up to 30 per batch, or one view once photo/video.' });
    if (!files.length) return;
    setShowAttachments(false);
    onTyping?.(false);
    setPreview({ files, viewOnce: mode === 'once', document: mode === 'document' });
  };
  const latestPrepare = useRef(prepareAttachments);
  latestPrepare.current = prepareAttachments;
  const consumedShare = useRef("");
  useEffect(() => {
    if (!sharedAttachments || consumedShare.current === sharedAttachments.id || appLocked || document.querySelector("[data-bliss-app-locked]") ||
        !onAttachment || disabled || voiceBusy || transfer.current || preview || nativePicker.current || sending.current) return;
    consumedShare.current = sharedAttachments.id;
    const files = sharedAttachments.files.filter(validAttachment).slice(0, MAX_ATTACHMENT_BATCH);
    onSharedAttachmentsConsumed?.(sharedAttachments.id);
    if (files.length) {
      setShowAttachments(false); onTyping?.(false);
      // Even non-visual shares must go through explicit preview and confirmation.
      setPreview({ files, viewOnce: false, externalShare: true });
    }
  }, [sharedAttachments, appLocked, onAttachment, disabled, voiceBusy, preview, onSharedAttachmentsConsumed, onTyping]);
  useEffect(() => {
    if (appLocked && preview?.externalShare) setPreview(null);
  }, [appLocked, preview]);
  const inputRef = useRef<HTMLTextAreaElement>(null);
  const sending = useRef(false);
  const caret = useRef<{ text: string; position: number } | null>(null);
  useLayoutEffect(() => {
    const pending = caret.current, input = inputRef.current;
    if (pending && input && pending.text === message) {
      caret.current = null;
      if (document.activeElement === input) input.setSelectionRange(pending.position, pending.position);
    }
  }, [message]);
  // Grow with the text up to about six lines, then scroll.
  useLayoutEffect(() => {
    const el = inputRef.current;
    if (!el) return;
    el.style.height = "auto";
    el.style.height = Math.min(el.scrollHeight, 168) + "px";
  }, [message]);
  // The compact attach menu closes on any press outside it.
  useEffect(() => {
    if (!showAttachments) return;
    const away = (e: PointerEvent) => { if (e.target instanceof Node && !attachBox.current?.contains(e.target)) setShowAttachments(false); };
    document.addEventListener("pointerdown", away, true);
    return () => document.removeEventListener("pointerdown", away, true);
  }, [showAttachments]);
  useEffect(() => {
    if (!showAttachments) return;
    const close = (e: KeyboardEvent) => {
      if (e.key !== "Escape" || e.defaultPrevented || isAndroidDialogEscape(e) || document.querySelector('[role="dialog"][data-state="open"],[role="menu"][data-state="open"]')) return;
      e.preventDefault();
      setShowAttachments(false);
    };
    window.addEventListener("keydown", close);
    return () => window.removeEventListener("keydown", close);
  }, [showAttachments]);
  const focusComposer = () => inputRef.current?.focus({ preventScroll: true });
  const restorePreviewFocus = () => {
    if (!document.querySelector('[role="dialog"][data-state="open"]')) focusComposer();
  };

  const handleSend = async () => {
    if (!disabled && !voiceBusy && !transfer.current && !preview && !nativePicker.current && !sending.current && message.trim()) {
      sending.current = true;
      focusComposer();
      onTyping?.(false);
      try { const sent = await onSendMessage(message, fx); if (sent !== false) setFx(undefined); }
      finally { sending.current = false; }
    }
  };

  // Wraps the selection (or inserts a pair at the caret) in a formatting marker.
  const wrap = (open: string, close = open) => {
    const el = inputRef.current;
    if (!el || disabled || voiceBusy) return;
    const start = el.selectionStart ?? message.length, end = el.selectionEnd ?? start;
    const inner = message.slice(start, end);
    const block = open === '```' && inner.includes('\n');
    const before = block ? '```\n' : open, after = block ? '\n```' : close;
    const next = message.slice(0, start) + before + inner + after + message.slice(end);
    setMessage(next);
    onTyping?.(!!next.trim());
    requestAnimationFrame(() => { el.focus({ preventScroll: true }); el.setSelectionRange(start + before.length, start + before.length + inner.length); });
  };
  const formats = [
    { label: 'Bold', key: 'b', icon: Bold, open: '*' },
    { label: 'Italic', key: 'i', icon: Italic, open: '_' },
    { label: 'Strikethrough', key: 'x', icon: Strikethrough, open: '~' },
    { label: 'Monospace', key: 'm', icon: Code, open: '```' },
  ];
  // On touch keyboards Enter adds a line, like WhatsApp; elsewhere Shift+Enter does.
  const touchKeyboard = typeof window !== 'undefined' && !!window.matchMedia?.('(pointer: coarse)').matches && !window.matchMedia?.('(any-pointer: fine)').matches;
  const handleKeyPress = (e: React.KeyboardEvent) => {
    if (colonItems.length && !e.nativeEvent.isComposing) {
      if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
        e.preventDefault();
        setColonPick(p => (p + (e.key === 'ArrowDown' ? 1 : -1) + colonItems.length) % colonItems.length); return;
      }
      if ((e.key === 'Enter' && !e.shiftKey) || e.key === 'Tab') { e.preventDefault(); insertColon(colonItems[Math.min(colonPick, colonItems.length - 1)].emoji); return; }
      if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); setColonDismissed(colonKey); return; }
    }
    if ((e.ctrlKey || e.metaKey) && !e.altKey) {
      const k = e.key.toLowerCase();
      const f = k === 'b' || k === 'i' ? formats.find(x => x.key === k && !e.shiftKey) : e.shiftKey ? formats.find(x => x.key === k && (k === 'x' || k === 'm')) : undefined;
      if (f) { e.preventDefault(); wrap(f.open); return; }
    }
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing && !touchKeyboard) {
      e.preventDefault();
      handleSend();
    }
  };

  const handleEmojiSelect = (emoji: string) => {
    if (disabled || voiceBusy || preview || nativePicker.current || sending.current) return false;
    const input = inputRef.current;
    if (input) {
      const start = input.selectionStart || 0;
      const end = input.selectionEnd || 0;
      const newMessage = message.slice(0, start) + emoji + message.slice(end);
      caret.current = { text: newMessage, position: start + emoji.length };
      setMessage(newMessage);
      onTyping?.(!!newMessage.trim());
      
      // Focus back to input and set cursor position
      // The layout effect restores the caret after React commits the new value.
      focusComposer();
      if (newMessage === message) { input.setSelectionRange(start + emoji.length, start + emoji.length); caret.current = null; }
    } else {
      setMessage(message + emoji);
      onTyping?.(true);
    }
    return true;
  };

  const chooseAttachment = (label: string) => {
    setShowAttachments(false);
    if (!onAttachment) { toast({ title: "Attachments unavailable in preview" }); return; }
    if (disabled || voiceBusy || transfer.current || preview || nativePicker.current || sending.current) return;
    const visual = label === "Photos & Videos" || label === "View once" || label === "Camera";
    const nativeDocument = nativeMedia && nativeFileSaveAvailable() && (label === "Document" || label === "Audio");
    if (nativeMedia && (visual || nativeDocument)) {
      const controller = new AbortController();
      nativePicker.current = controller;
      setNativePicking(true);
      onTyping?.(false);
      void (async () => {
        try {
          const result = await pickNativeMedia(label === "Camera" ? "camera" : label === "Document" ? "document" : label === "Audio" ? "audio" : "gallery", label === "Photos & Videos" || nativeDocument, controller.signal);
          if (controller.signal.aborted || document.querySelector("[data-bliss-app-locked]")) return;
          if (result.skipped) toast({ title: "Some media could not be imported", description: "Choose supported files up to 25 MiB each and 100 MiB total." });
          if (result.files.length) latestPrepare.current(result.files, label === "View once" ? "once" : nativeDocument ? "native" : "visual");
        } catch (err) {
          if (!controller.signal.aborted) toast({ title: "Could not open or import media", description: err instanceof Error ? err.message : "Try again.", variant: "destructive" });
        } finally {
          if (nativePicker.current === controller) {
            nativePicker.current = null;
            if (mounted.current) setNativePicking(false);
          }
        }
      })();
      return;
    }
    pickerMode.current = label === "View once" ? 'once' : label === "Photos & Videos" ? 'visual' : label === "Audio" ? 'audio' : 'document';
    if (fileRef.current) {
      fileRef.current.accept = visual ? "image/*,video/*" : label === "Audio" ? "audio/*" : "";
      fileRef.current.multiple = label === "Photos & Videos";
      fileRef.current.click();
    }
  };
  const attachmentOptions = [
    { icon: Image, label: 'Photos & Videos', color: 'bg-purple-500' },
    ...(nativeMedia ? [{ icon: Camera, label: 'Camera', color: 'bg-teal-700' }] : []),
    { icon: FileText, label: 'Document', color: 'bg-blue-500' },
    { icon: Mic, label: 'Audio', color: 'bg-red-500' },
    { icon: Eye, label: 'View once', color: 'bg-teal-600' },
  ];

  return (
    <div data-chat-composer data-bliss-switch-blocked={voiceBusy || nativePicking || progress !== null || batch !== null ? true : undefined} onKeyDown={e => { if (e.key === "Escape" && showAttachments && !isAndroidDialogEscape(e.nativeEvent)) { e.preventDefault(); e.stopPropagation(); setShowAttachments(false); } }} className="shrink-0 border-t border-gray-200/50 dark:border-border p-3 sm:p-4 bg-white/70 dark:bg-background/70 backdrop-blur-sm pb-[max(0.75rem,env(safe-area-inset-bottom))]">
      <input ref={fileRef} type="file" hidden onChange={e=>{const list=Array.from(e.target.files||[]);e.target.value='';prepareAttachments(list,pickerMode.current);}} />
      {nativePicking && <div className="mb-2 flex items-center gap-3 text-sm" role="status"><span className="flex-1">Preparing selected media…</span><Button variant="ghost" size="sm" onClick={() => nativePicker.current?.abort()}>Cancel import</Button></div>}
      {progress!==null && <div className="mb-2 flex items-center gap-3 text-sm" role="status"><span className="flex-1">{batch?`${batch.index} of ${batch.total} · `:''}{progress===100?'Waiting for server…':`Uploading ${progress}%`}</span><Button variant="ghost" size="sm" onClick={()=>transfer.current?.abort()}>Cancel</Button></div>}
      {/* Style and effect chosen for the next message */}
      {fx && (fx.s || fx.e || fx.g) && <div className="mb-2 flex items-center gap-2 text-xs" role="status">
        <span className="inline-flex min-w-0 items-center gap-1.5 rounded-full border border-amber-300/70 bg-amber-50 px-2.5 py-1 font-medium text-amber-900 dark:border-amber-400/30 dark:bg-amber-400/10 dark:text-amber-200">
          <span aria-hidden="true">✨</span>
          <span className="truncate">{[fx.g && '🎁 Gift', styleLabel(fx.s), fx.e && `${effectInfo(fx.e)?.icon} ${effectInfo(fx.e)?.label}`].filter(Boolean).join(' · ')}</span>
          <button type="button" onClick={() => setFx(undefined)} aria-label="Remove style and effect" className="-mr-1 rounded-full p-0.5 hover:bg-amber-200/60 dark:hover:bg-amber-400/20"><X className="h-3 w-3" /></button>
        </span>
      </div>}
      {/* Formatting for selected text */}
      {selected && !voiceBusy && <div role="toolbar" aria-label="Format text" className="mb-2 flex w-fit items-center gap-0.5 rounded-xl border border-border bg-popover p-1 shadow-md animate-in fade-in slide-in-from-bottom-1">
        {formats.map(f => <button key={f.label} type="button" onMouseDown={e => e.preventDefault()} onClick={() => wrap(f.open)}
          aria-label={f.label} title={`${f.label} (${f.key === 'b' || f.key === 'i' ? 'Ctrl+' : 'Ctrl+Shift+'}${f.key.toUpperCase()})`}
          className="grid h-8 w-8 place-items-center rounded-lg text-foreground hover:bg-muted focus-visible:outline focus-visible:outline-2"><f.icon className="h-4 w-4" /></button>)}
      </div>}

      <div className="flex items-end space-x-2">
        {/* Attachment button and its compact menu */}
        <div ref={attachBox} className="relative flex-shrink-0">
          <Button
            type="button"
            variant="ghost"
            size="icon"
            className={`h-9 w-9 transition-transform ${showAttachments ? 'rotate-45 bg-muted' : ''}`}
            aria-label="Attach file" aria-expanded={showAttachments} disabled={disabled || voiceBusy || nativePicking || progress!==null}
            onClick={() => setShowAttachments(!showAttachments)}
          >
            <Paperclip className="h-4 w-4" />
          </Button>
          {showAttachments && (
            <div role="group" aria-label="Attach" data-bliss-escape-layer="true"
              className="absolute bottom-full left-0 z-30 mb-2 w-52 origin-bottom-left rounded-2xl border border-border bg-popover p-1.5 text-popover-foreground shadow-xl animate-in fade-in zoom-in-95 slide-in-from-bottom-2">
              {attachmentOptions.filter(option => allowViewOnce || option.label !== "View once").map(option => (
                <button key={option.label} type="button" onClick={() => chooseAttachment(option.label)}
                  className="flex w-full items-center gap-3 rounded-xl px-2 py-1.5 text-left text-sm font-medium transition-colors hover:bg-muted focus-visible:outline focus-visible:outline-2">
                  <span className={`grid h-8 w-8 shrink-0 place-items-center rounded-full text-white ${option.color}`}><option.icon size={16} aria-hidden="true" /></span>
                  {option.label}
                </button>
              ))}
              {extraAttachments.map(option => (
                <button key={option.label} type="button" onClick={() => { setShowAttachments(false); option.onSelect(); }}
                  className="flex w-full items-center gap-3 rounded-xl px-2 py-1.5 text-left text-sm font-medium transition-colors hover:bg-muted focus-visible:outline focus-visible:outline-2">
                  <span className={`grid h-8 w-8 shrink-0 place-items-center rounded-full text-white ${option.color}`}><option.icon size={16} aria-hidden="true" /></span>
                  {option.label}
                </button>
              ))}
            </div>
          )}
        </div>
        {!voiceBusy && extraAction}

        {/* Message Input Container */}
        <div className="bliss-composer-field relative min-w-0 flex-1 rounded-xl bg-background">
          {colonItems.length > 0 && (
            <div role="listbox" aria-label="Emoji suggestions" className="absolute bottom-full left-0 right-0 z-30 mb-2 flex gap-0.5 overflow-x-auto rounded-xl border border-border bg-popover p-1 shadow-lg">
              {colonItems.map((item, i) => (
                <button key={item.emoji} type="button" role="option" aria-selected={i === colonPick} title={`:${item.name.replace(/ /g, '_')}:`}
                  aria-label={item.name} onMouseDown={e => e.preventDefault()} onClick={() => insertColon(item.emoji)}
                  className={`grid h-10 w-10 shrink-0 place-items-center rounded-lg text-2xl leading-none hover:bg-muted ${i === colonPick ? 'bg-muted' : ''}`}>
                  <EmojiGlyph emoji={item.emoji} />
                </button>
              ))}
            </div>
          )}
          <textarea
            ref={inputRef}
            rows={1}
            value={message}
            aria-label="Message"
            onChange={(e) => { setMessage(e.target.value); setColonCaret(e.target.selectionStart ?? e.target.value.length); setColonPick(0); onTyping?.(!!e.target.value.trim()); }}
            onSelect={e => { const t = e.currentTarget; setSelected(t.selectionStart !== t.selectionEnd); setColonCaret(t.selectionEnd ?? 0); }}
            onBlur={() => { onTyping?.(false); setSelected(false); }}
            onKeyDown={handleKeyPress}
            onPaste={e => { const pasted = Array.from(e.clipboardData.files); if (pasted.length && onAttachment && !nativePicker.current && progress === null && !disabled) { e.preventDefault(); prepareAttachments(pasted, 'paste'); } }}
            placeholder="Type a message..."
            data-emoji-keep-open
            data-bliss-composer
            disabled={voiceBusy}
            className="block max-h-[168px] min-h-10 w-full resize-none overflow-y-auto rounded-xl border-0 bg-transparent py-2 pl-3 pr-[4.5rem] text-base leading-6 transition-colors placeholder:text-muted-foreground focus-visible:outline-none focus-visible:ring-0 disabled:cursor-not-allowed disabled:opacity-50 md:text-sm"
          />

          {/* Style/effect and emoji pickers */}
          <div className="absolute bottom-1.5 right-2 flex items-center gap-0.5">
            <MessageFxPicker value={fx} onChange={setFx} onClosed={focusComposer} disabled={voiceBusy || !!disabled} />
            <EmojiPicker onEmojiSelect={handleEmojiSelect} disabled={voiceBusy} insertionDisabled={!!disabled} onFocusComposer={focusComposer} />
          </div>
        </div>

        {/* Send/Voice Button */}
        {voiceBusy ? (
          <Button type="button" size="icon" variant="ghost" aria-label="Cancel voice recording" disabled={progress!==null} onClick={voice.cancel} className="h-9 w-9 shrink-0"><Mic className="h-4 w-4 text-red-500"/></Button>
        ) : message.trim() ? (
          <Button
            onPointerDown={event => { if (event.isPrimary && event.button === 0) event.preventDefault(); }}
            onMouseDown={event => event.preventDefault()}
            onClick={handleSend}
            data-emoji-keep-open
            aria-label="Send message"
            disabled={disabled || nativePicking || progress!==null || !message.trim()}
            className="bg-teal-700 text-white hover:bg-teal-800 h-10 w-10 rounded-xl p-0 flex-shrink-0"
          >
            <Send className="h-4 w-4" />
          </Button>
        ) : (
          <Button
            type="button"
            variant="ghost"
            size="icon"
            className="h-9 w-9 flex-shrink-0" aria-label="Record voice message" disabled={disabled || nativePicking || progress!==null || !onAttachment}
            onClick={() => {setShowAttachments(false);void voice.start();}}
          >
            <Mic className="h-4 w-4" />
          </Button>
        )}
      </div>

      {preview && onAttachment && <AttachmentPreviewDialog files={preview.files} viewOnce={preview.viewOnce} keepOriginal={preview.document} recipientName={attachmentRecipient}
        disabled={disabled || (preview.externalShare && !!appLocked)} onSend={onAttachment} onClose={() => { setPreview(null); requestAnimationFrame(restorePreviewFocus); }}
        onRestoreFocus={restorePreviewFocus} />}
      {/* Recording Indicator */}
      {voice.error && <p role="alert" className="mt-2 text-xs text-destructive">{voice.error}</p>}
      {voiceBusy && <div className="mt-2 flex flex-wrap items-center gap-2 rounded-xl border border-border bg-muted/40 p-2">
        <span role="status" className="flex-1 text-sm">{voice.phase==='requesting'?'Waiting for microphone permission…':voice.phase==='recording'?'Recording · '+voice.seconds+'s / 60s':voice.phase==='stopping'?'Preparing recording…':'Voice message ready'}</span>
        {voice.phase==='recording' && <Button size="sm" variant="outline" onClick={voice.stop}>Stop</Button>}
        {voice.phase==='ready' && <><audio controls preload="metadata" src={voice.url} className="w-full h-10"/><Button size="sm" className="bg-emerald-500 hover:bg-emerald-600" disabled={disabled || progress!==null} onClick={async()=>{if(voice.file && await upload(voice.file))voice.cancel();}}>Send recording</Button></>}
        <Button size="sm" variant="ghost" disabled={progress!==null} onClick={voice.cancel}>Discard</Button>
      </div>}
    </div>
  );
};
