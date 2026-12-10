
import React, { useState, useRef, useEffect } from 'react';
import { Send, Paperclip, Mic, Image, FileText } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { useToast } from '@/hooks/use-toast';
import { EmojiPicker } from './EmojiPicker';

interface EnhancedMessageInputProps {
  onSendMessage: (text: string) => boolean | Promise<boolean> | void;
  disabled?: boolean;
  onAttachment?: (file: File, signal: AbortSignal, progress: (value:number)=>void)=>Promise<boolean>;
}

export const EnhancedMessageInput = ({ onSendMessage, disabled, onAttachment }: EnhancedMessageInputProps) => {
  const { toast } = useToast();
  const [message, setMessage] = useState('');
  const [showAttachments, setShowAttachments] = useState(false);
  const [isRecording, setIsRecording] = useState(false);
  const fileRef=useRef<HTMLInputElement>(null);
  const transfer=useRef<AbortController|null>(null);
  const [progress,setProgress]=useState<number|null>(null);
  useEffect(()=>()=>transfer.current?.abort(),[]);
  const upload=async(file:File)=>{
    if(!onAttachment || transfer.current || disabled)return;
    if(!file.size || file.size>2*1024*1024){toast({title:'Choose a nonempty file up to 2 MiB',variant:'destructive'});return;}
    const controller=new AbortController();transfer.current=controller;setProgress(0);
    try{await onAttachment(file,controller.signal,n=>setProgress(Math.min(100,n)));}catch{if(!controller.signal.aborted)toast({title:'Upload failed',variant:'destructive'});}finally{transfer.current=null;setProgress(null);}
  };
  const inputRef = useRef<HTMLInputElement>(null);

  const handleSend = async () => {
    if (!disabled && !transfer.current && message.trim()) {
      const sent = await onSendMessage(message);
      if(sent === false)return;
      setMessage(prev => prev === message ? '' : prev);
    }
  };

  const handleKeyPress = (e: React.KeyboardEvent) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      handleSend();
    }
  };

  const handleEmojiSelect = (emoji: string) => {
    const input = inputRef.current;
    if (input) {
      const start = input.selectionStart || 0;
      const end = input.selectionEnd || 0;
      const newMessage = message.slice(0, start) + emoji + message.slice(end);
      setMessage(newMessage);
      
      // Focus back to input and set cursor position
      setTimeout(() => {
        input.focus();
        input.setSelectionRange(start + emoji.length, start + emoji.length);
      }, 0);
    } else {
      setMessage(prev => prev + emoji);
    }
  };

  const attachmentOptions = [
    { icon: Image, label: 'Photos & Videos', color: 'bg-purple-500' },
    { icon: FileText, label: 'Document', color: 'bg-blue-500' },
    { icon: Mic, label: 'Audio', color: 'bg-red-500' },
  ];

  return (
    <div className="shrink-0 border-t border-gray-200/50 dark:border-border p-3 sm:p-4 bg-white/70 dark:bg-background/70 backdrop-blur-sm pb-[max(0.75rem,env(safe-area-inset-bottom))]">
      <input ref={fileRef} type="file" hidden onChange={e=>{const file=e.target.files?.[0];e.target.value='';if(file)void upload(file);}} />
      {progress!==null && <div className="mb-2 flex items-center gap-3 text-sm" role="status"><span className="flex-1">{progress===100?'Waiting for server…':`Uploading ${progress}%`}</span><Button variant="ghost" size="sm" onClick={()=>transfer.current?.abort()}>Cancel</Button></div>}
      {/* Attachment Menu */}
      {showAttachments && (
        <div className="mb-3 flex flex-wrap gap-2">
          {attachmentOptions.map((option, index) => (
            <button
              key={index}
              className={`flex items-center space-x-2 px-3 py-2 rounded-lg ${option.color} text-white text-sm hover:opacity-80 transition-opacity`}
              onClick={() => {
                setShowAttachments(false);
                if(!onAttachment){toast({title:"Attachments unavailable in preview"});return;}
                if(fileRef.current){fileRef.current.accept=option.label==="Photos & Videos"?"image/*,video/*":option.label==="Audio"?"audio/*":"";fileRef.current.click();}
              }}
            >
              <option.icon size={16} />
              <span>{option.label}</span>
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
          aria-label="Attach file" aria-expanded={showAttachments} disabled={disabled || progress!==null}
          onClick={() => setShowAttachments(!showAttachments)}
        >
          <Paperclip className="h-4 w-4" />
        </Button>

        {/* Message Input Container */}
        <div className="flex-1 relative">
          <Input
            ref={inputRef}
            value={message}
            onChange={(e) => setMessage(e.target.value)}
            onKeyDown={handleKeyPress}
            placeholder="Type a message..."
            disabled={disabled}
            className="pr-12 bg-gray-50/80 dark:bg-muted border-gray-200/50 dark:border-border focus:bg-white dark:focus:bg-background transition-colors"
          />
          
          {/* Emoji Picker */}
          <div className="absolute right-2 top-1/2 transform -translate-y-1/2">
            <EmojiPicker onEmojiSelect={handleEmojiSelect} />
          </div>
        </div>

        {/* Send/Voice Button */}
        {message.trim() ? (
          <Button
            onClick={handleSend}
            disabled={disabled || progress!==null || !message.trim()}
            className="bg-emerald-500 hover:bg-emerald-600 h-9 w-9 p-0 flex-shrink-0"
          >
            <Send className="h-4 w-4" />
          </Button>
        ) : (
          <Button
            type="button"
            variant="ghost"
            size="icon"
            className={`h-9 w-9 flex-shrink-0 ${isRecording ? 'bg-red-100 text-red-600' : ''}`}
            onClick={() => toast({title: "Voice messages unavailable", description: "Audio upload service is not connected."})}
          >
            <Mic className="h-4 w-4" />
          </Button>
        )}
      </div>

      {/* Recording Indicator */}
      {isRecording && (
        <div className="mt-2 flex items-center justify-center space-x-2 text-red-600">
          <div className="w-2 h-2 bg-red-500 rounded-full animate-pulse"></div>
          <span className="text-sm">Recording... Tap to stop</span>
        </div>
      )}
    </div>
  );
};
