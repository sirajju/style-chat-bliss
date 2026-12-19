
import React, { useState, useRef, useEffect, useLayoutEffect } from 'react';
import { Send, Paperclip, Mic, Image, FileText, Eye, type LucideIcon } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { useToast } from '@/hooks/use-toast';
import { EmojiPicker } from './EmojiPicker';
import { AttachmentPreviewDialog, type AttachmentSender } from './AttachmentPreviewDialog';
import { isVisualFile, MAX_ATTACHMENT_BATCH, validAttachment } from '@/lib/attachment-drafts';
import { useVoiceRecording } from '@/hooks/use-voice-recording';

interface EnhancedMessageInputProps {
  message: string;
  setMessage: (text: string) => void;
  onSendMessage: (text: string) => boolean | Promise<boolean> | void;
  disabled?: boolean;
  onTyping?: (active: boolean) => void;
  onAttachment?: AttachmentSender;
  attachmentRecipient?: string;
  /** Another composer button, e.g. stickers and GIFs. */
  extraAction?: React.ReactNode;
  /** More attach-menu buttons (location, contact). */
  extraAttachments?: { label: string; icon: LucideIcon; color: string; onSelect: () => void }[];
}

export const EnhancedMessageInput = ({ message, setMessage, onSendMessage, disabled, onAttachment, attachmentRecipient, onTyping, extraAction, extraAttachments = [] }: EnhancedMessageInputProps) => {
  const { toast } = useToast();
  const [showAttachments, setShowAttachments] = useState(false);
  const voice = useVoiceRecording();
  const voiceBusy = voice.phase !== 'idle';
  const fileRef=useRef<HTMLInputElement>(null);
  const pickerMode=useRef<'visual'|'once'|'document'|'audio'>('document');
  const [preview, setPreview] = useState<{ files: File[]; viewOnce: boolean } | null>(null);
  const transfer=useRef<AbortController|null>(null);
  const [progress,setProgress]=useState<number|null>(null);
  const [batch,setBatch]=useState<{index:number;total:number}|null>(null);
  useEffect(()=>()=>transfer.current?.abort(),[]);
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
  const prepareAttachments = (list: File[], mode: 'visual' | 'once' | 'document' | 'audio' | 'paste') => {
    if (!onAttachment || disabled || voiceBusy || transfer.current || preview || sending.current || !list.length) return;
    const visual = mode === 'visual' || mode === 'once' || list.some(isVisualFile);
    if (!visual) { void uploadAll(list); return; }
    const available = list.filter(file => validAttachment(file) && (mode !== 'once' && mode !== 'visual' || isVisualFile(file)));
    const files = available.slice(0, mode === 'once' ? 1 : MAX_ATTACHMENT_BATCH);
    if (files.length < list.length) toast({ title: 'Some files were skipped', description: 'Choose nonempty files up to 25 MiB; up to 30 per batch, or one view once photo/video.' });
    if (!files.length) return;
    setShowAttachments(false);
    onTyping?.(false);
    setPreview({ files, viewOnce: mode === 'once' });
  };
  const inputRef = useRef<HTMLInputElement>(null);
  const sending = useRef(false);
  const caret = useRef<{ text: string; position: number } | null>(null);
  useLayoutEffect(() => {
    const pending = caret.current, input = inputRef.current;
    if (pending && input && pending.text === message) {
      caret.current = null;
      if (document.activeElement === input) input.setSelectionRange(pending.position, pending.position);
    }
  }, [message]);
  useEffect(() => {
    if (!showAttachments) return;
    const close = (e: KeyboardEvent) => {
      if (e.key !== "Escape" || e.defaultPrevented || document.querySelector('[role="dialog"][data-state="open"],[role="menu"][data-state="open"]')) return;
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
    if (!disabled && !voiceBusy && !transfer.current && !preview && !sending.current && message.trim()) {
      sending.current = true;
      focusComposer();
      onTyping?.(false);
      try { await onSendMessage(message); }
      finally { sending.current = false; }
    }
  };

  const handleKeyPress = (e: React.KeyboardEvent) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      handleSend();
    }
  };

  const handleEmojiSelect = (emoji: string) => {
    if (disabled || voiceBusy || preview || sending.current) return;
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
  };

  const attachmentOptions = [
    { icon: Image, label: 'Photos & Videos', color: 'bg-purple-500' },
    { icon: FileText, label: 'Document', color: 'bg-blue-500' },
    { icon: Mic, label: 'Audio', color: 'bg-red-500' },
    { icon: Eye, label: 'View once', color: 'bg-teal-600' },
  ];

  return (
    <div onKeyDown={e => { if (e.key === "Escape" && showAttachments) { e.preventDefault(); e.stopPropagation(); setShowAttachments(false); } }} className="shrink-0 border-t border-gray-200/50 dark:border-border p-3 sm:p-4 bg-white/70 dark:bg-background/70 backdrop-blur-sm pb-[max(0.75rem,env(safe-area-inset-bottom))]">
      <input ref={fileRef} type="file" hidden onChange={e=>{const list=Array.from(e.target.files||[]);e.target.value='';prepareAttachments(list,pickerMode.current);}} />
      {progress!==null && <div className="mb-2 flex items-center gap-3 text-sm" role="status"><span className="flex-1">{batch?`${batch.index} of ${batch.total} · `:''}{progress===100?'Waiting for server…':`Uploading ${progress}%`}</span><Button variant="ghost" size="sm" onClick={()=>transfer.current?.abort()}>Cancel</Button></div>}
      {/* Attachment Menu */}
      {showAttachments && (
        <div role="group" aria-label="Attach" data-bliss-escape-layer="true" className="mb-3 grid grid-cols-3 gap-1 rounded-2xl border border-border/70 bg-card p-2 shadow-lg animate-in fade-in slide-in-from-bottom-2 sm:grid-cols-6">
          {attachmentOptions.map((option, index) => (
            <button
              key={index}
              className={`flex flex-col items-center gap-1.5 rounded-xl p-2.5 text-xs font-medium text-foreground transition-colors hover:bg-muted focus-visible:outline focus-visible:outline-2`}
              onClick={() => {
                setShowAttachments(false);
                if(!onAttachment){toast({title:"Attachments unavailable in preview"});return;}
                pickerMode.current=option.label==="View once" ? 'once' : option.label==="Photos & Videos" ? 'visual' : option.label==="Audio" ? 'audio' : 'document';if(fileRef.current){fileRef.current.accept=option.label==="Photos & Videos"||option.label==="View once"?"image/*,video/*":option.label==="Audio"?"audio/*":"";fileRef.current.multiple=option.label==="Photos & Videos";fileRef.current.click();}
              }}
            >
              <span className={`grid h-11 w-11 place-items-center rounded-full text-white shadow-sm ${option.color}`}><option.icon size={20} aria-hidden="true" /></span>
              <span className="text-center leading-tight">{option.label}</span>
            </button>
          ))}
          {extraAttachments.map(option => (
            <button key={option.label} type="button"
              className={`flex flex-col items-center gap-1.5 rounded-xl p-2.5 text-xs font-medium text-foreground transition-colors hover:bg-muted focus-visible:outline focus-visible:outline-2`}
              onClick={() => { setShowAttachments(false); option.onSelect(); }}>
              <span className={`grid h-11 w-11 place-items-center rounded-full text-white shadow-sm ${option.color}`}><option.icon size={20} aria-hidden="true" /></span>
              <span className="text-center leading-tight">{option.label}</span>
            </button>
          ))}
        </div>
      )}

      <div className="flex items-end space-x-2">
        {/* Attachment Button */}
        <Button
          type="button"
          variant="ghost"
          size="icon"
          className="h-9 w-9 flex-shrink-0"
          aria-label="Attach file" aria-expanded={showAttachments} disabled={disabled || voiceBusy || progress!==null}
          onClick={() => setShowAttachments(!showAttachments)}
        >
          <Paperclip className="h-4 w-4" />
        </Button>
        {!voiceBusy && extraAction}

        {/* Message Input Container */}
        <div className="flex-1 relative">
          <Input
            ref={inputRef}
            value={message}
            onChange={(e) => { setMessage(e.target.value); onTyping?.(!!e.target.value.trim()); }}
            onBlur={() => onTyping?.(false)}
            onKeyDown={handleKeyPress}
            onPaste={e => { const pasted = Array.from(e.clipboardData.files); if (pasted.length && onAttachment && progress === null && !disabled) { e.preventDefault(); prepareAttachments(pasted, 'paste'); } }}
            placeholder="Type a message..."
            data-emoji-keep-open
            data-bliss-composer
            readOnly={!!disabled}
            disabled={voiceBusy}
            className="pr-12 rounded-xl bg-background border-[var(--bliss-control-border)] text-base transition-colors"
          />
          
          {/* Emoji Picker */}
          <div className="absolute right-2 top-1/2 transform -translate-y-1/2">
            <EmojiPicker onEmojiSelect={handleEmojiSelect} disabled={voiceBusy} insertionDisabled={!!disabled} onFocusComposer={focusComposer} />
          </div>
        </div>

        {/* Send/Voice Button */}
        {voiceBusy ? (
          <Button type="button" size="icon" variant="ghost" aria-label="Cancel voice recording" disabled={progress!==null} onClick={voice.cancel} className="h-9 w-9 shrink-0"><Mic className="h-4 w-4 text-red-500"/></Button>
        ) : message.trim() ? (
          <Button
            onMouseDown={event => event.preventDefault()}
            onClick={handleSend}
            data-emoji-keep-open
            aria-label="Send message"
            disabled={disabled || progress!==null || !message.trim()}
            className="bg-teal-700 text-white hover:bg-teal-800 h-10 w-10 rounded-xl p-0 flex-shrink-0"
          >
            <Send className="h-4 w-4" />
          </Button>
        ) : (
          <Button
            type="button"
            variant="ghost"
            size="icon"
            className="h-9 w-9 flex-shrink-0" aria-label="Record voice message" disabled={disabled || progress!==null || !onAttachment}
            onClick={() => {setShowAttachments(false);void voice.start();}}
          >
            <Mic className="h-4 w-4" />
          </Button>
        )}
      </div>

      {preview && onAttachment && <AttachmentPreviewDialog files={preview.files} viewOnce={preview.viewOnce} recipientName={attachmentRecipient}
        disabled={disabled} onSend={onAttachment} onClose={() => { setPreview(null); requestAnimationFrame(restorePreviewFocus); }}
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
