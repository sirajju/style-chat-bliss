
import React from 'react';
import { CheckSquare, MoreVertical, Edit, Trash2, Copy, Reply, Forward, Pin, Share2, Flag, Info, Star, StarOff, Download, Sticker, Bell } from 'lucide-react';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';
import type { DeleteScope } from '@/pages/Index';

interface MessageMenuProps {
  onSelectMessage?: (id: string) => void;
  messageId: string;
  messageText: string;
  isOwn: boolean;
  onEdit?: (messageId: string, newText: string) => void;
  onDelete?: (messageId: string, scope: DeleteScope) => void;
  /** The message is a tombstone: only Delete for me applies. */
  deleted?: boolean;
  bookmarked?: boolean;
  /** Location and contact cards can't be edited or forwarded as text. */
  card?: boolean;
  canDeleteForEveryone?: boolean;
  onCopy?: (text: string) => void;
  onReply?: (messageId: string) => void;
  onForward?: (messageId: string) => void;
  onPin?: (messageId: string) => void;
  onShare?: (messageId: string) => void;
  onBookmark?: (messageId: string) => void;
  onRemind?: (messageId: string, origin: HTMLElement | null) => void;
  onReport?: (messageId: string) => void;
  onInfo?: (messageId: string) => void;
  onDownload?: (messageId: string) => void;
  /** Offered on stickers from others. */
  onSaveSticker?: (messageId: string) => void;
  /** Opens the menu at this point (a right-click on the message). */
  openAt?: { x: number; y: number } | null;
  onOpenAtHandled?: () => void;
}

type Anchor = { left: number; top: number; width: number; height: number };

const MessageMenu: React.FC<MessageMenuProps> = ({
  onSelectMessage, messageId,
  messageText,
  isOwn,
  deleted = false,
  bookmarked = false,
  card = false,
  canDeleteForEveryone = false,
  onEdit,
  onDelete,
  onCopy,
  onReply,
  onForward,
  onPin,
  onShare,
  onBookmark,
  onRemind,
  onReport,
  onInfo,
  onDownload,
  onSaveSticker,
  openAt,
  onOpenAtHandled,
}) => {
  const [isDeleteDialogOpen, setIsDeleteDialogOpen] = React.useState(false);
  // The menu hangs off an invisible anchor placed over the button, or at the
  // pointer for a right-click, so both open the same menu where expected.
  const [open, setOpen] = React.useState(false);
  const [anchor, setAnchor] = React.useState<Anchor | null>(null);
  const [fromPointer, setFromPointer] = React.useState(false);
  const button = React.useRef<HTMLButtonElement>(null);
  const reminderOpening = React.useRef(false);
  React.useEffect(() => {
    if (!openAt) return;
    setAnchor({ left: openAt.x, top: openAt.y, width: 0, height: 0 });
    setFromPointer(true);
    setOpen(true);
    onOpenAtHandled?.();
  }, [openAt, onOpenAtHandled]);
  const openFromButton = () => {
    const r = button.current?.getBoundingClientRect();
    if (r) setAnchor({ left: r.left, top: r.top, width: r.width, height: r.height });
    setFromPointer(false);
    setOpen(o => !o);
  };

  const handleCopy = () => {
    onCopy?.(messageText);
  };

  const handleDelete = (scope: DeleteScope) => {
    onDelete?.(messageId, scope);
    setIsDeleteDialogOpen(false);
  };

  return (
    <DropdownMenu open={open} onOpenChange={setOpen} modal={false}>
      <DropdownMenuTrigger asChild>
        <span aria-hidden="true" tabIndex={-1} className="pointer-events-none fixed" style={anchor ? { left: anchor.left, top: anchor.top, width: anchor.width, height: anchor.height } : { left: 0, top: 0, width: 0, height: 0 }} />
      </DropdownMenuTrigger>
        <button ref={button} type="button" data-message-action-trigger aria-label="Message actions" aria-haspopup="menu" aria-expanded={open} data-state={open ? "open" : "closed"}
          onClick={openFromButton}
          onKeyDown={e => { if (e.key === "ArrowDown") { e.preventDefault(); openFromButton(); } }}
          className="opacity-0 pointer-events-none group-hover:opacity-100 group-hover:pointer-events-auto group-focus-within:opacity-100 group-focus-within:pointer-events-auto focus-visible:opacity-100 focus-visible:pointer-events-auto data-[state=open]:opacity-100 data-[state=open]:pointer-events-auto transition-opacity duration-200 p-1 rounded hover:bg-accent dark:hover:bg-accent">
          <MoreVertical className="w-4 h-4 text-muted-foreground" />
        </button>
      <DropdownMenuContent align={fromPointer ? "start" : "center"} sideOffset={fromPointer ? 2 : 4} collisionPadding={8}
        onCloseAutoFocus={e => { e.preventDefault(); if (!fromPointer && !reminderOpening.current) button.current?.focus(); reminderOpening.current = false; }}
        onInteractOutside={e => { if (e.target instanceof Node && button.current?.contains(e.target)) e.preventDefault(); }}
        className="w-56 bg-popover dark:bg-popover border-border dark:border-border">
        {onSelectMessage && <DropdownMenuItem onSelect={() => onSelectMessage(messageId)}>
          <CheckSquare className="w-4 h-4 mr-2"/>Select message
        </DropdownMenuItem>}
        {!deleted && (<>
        <DropdownMenuItem onClick={() => onReply?.(messageId)} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
          <Reply className="w-4 h-4 mr-2" />
          Reply
        </DropdownMenuItem>
        
        {!card && <DropdownMenuItem onClick={() => onForward?.(messageId)} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
          <Forward className="w-4 h-4 mr-2" />
          Forward
        </DropdownMenuItem>}
        
        <DropdownMenuItem onClick={handleCopy} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
          <Copy className="w-4 h-4 mr-2" />
          Copy Text
        </DropdownMenuItem>
        
        <DropdownMenuItem onClick={() => onShare?.(messageId)} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
          <Share2 className="w-4 h-4 mr-2" />
          Share
        </DropdownMenuItem>
        
        <DropdownMenuSeparator className="bg-border dark:bg-border" />
        
        <DropdownMenuItem onClick={() => onPin?.(messageId)} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
          <Pin className="w-4 h-4 mr-2" />
          Pin Message
        </DropdownMenuItem>
        
        <DropdownMenuItem onClick={() => onBookmark?.(messageId)} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
          {bookmarked ? <StarOff className="w-4 h-4 mr-2" /> : <Star className="w-4 h-4 mr-2" />}
          {bookmarked ? "Unstar" : "Star"}
        </DropdownMenuItem>
        
        {onRemind && <DropdownMenuItem onSelect={() => { reminderOpening.current = true; onRemind(messageId, button.current); }}>
          <Bell className="w-4 h-4 mr-2" aria-hidden="true" />Remind me
        </DropdownMenuItem>}
        <DropdownMenuItem onClick={() => onDownload?.(messageId)} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
          <Download className="w-4 h-4 mr-2" />
          Save Message
        </DropdownMenuItem>
        {onSaveSticker && (
          <DropdownMenuItem onClick={() => onSaveSticker(messageId)} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
            <Sticker className="w-4 h-4 mr-2" />
            Save sticker
          </DropdownMenuItem>
        )}
        
        <DropdownMenuSeparator className="bg-border dark:bg-border" />
        
        <DropdownMenuItem onClick={() => onInfo?.(messageId)} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
          <Info className="w-4 h-4 mr-2" />
          Message Info
        </DropdownMenuItem>
        
        {isOwn && (
          <>
            <DropdownMenuSeparator className="bg-border dark:bg-border" />
            {!card && <DropdownMenuItem onClick={() => onEdit?.(messageId, messageText)} className="cursor-pointer hover:bg-accent dark:hover:bg-accent">
              <Edit className="w-4 h-4 mr-2" />
              Edit Message
            </DropdownMenuItem>}
          </>
        )}
        
        <DropdownMenuSeparator className="bg-border dark:bg-border" />
        
        {!isOwn && (
          <DropdownMenuItem 
            onClick={() => onReport?.(messageId)} 
            className="cursor-pointer text-orange-600 dark:text-orange-400 focus:text-orange-600 focus:bg-orange-50 dark:focus:bg-orange-950/50"
          >
            <Flag className="w-4 h-4 mr-2" />
            Report Message
          </DropdownMenuItem>
        )}
        
        </>)}
        <Dialog open={isDeleteDialogOpen} onOpenChange={setIsDeleteDialogOpen}>
          <DialogTrigger asChild>
            <DropdownMenuItem 
              onSelect={(e) => {
                e.preventDefault();
                setIsDeleteDialogOpen(true);
              }}
              className="cursor-pointer text-destructive dark:text-destructive focus:text-destructive focus:bg-destructive/10 dark:focus:bg-destructive/10"
            >
              <Trash2 className="w-4 h-4 mr-2" />
              Delete
            </DropdownMenuItem>
          </DialogTrigger>
          <DialogContent className="bg-background dark:bg-background border-border dark:border-border sm:max-w-sm">
            <DialogHeader>
              <DialogTitle className="text-foreground dark:text-foreground">Delete message?</DialogTitle>
            </DialogHeader>
            <p className="text-sm text-muted-foreground dark:text-muted-foreground">
              {canDeleteForEveryone
                ? "Delete for everyone replaces it with a notice for everyone in this chat. You can restore it for 24 hours."
                : "Delete for me removes it from your view only."}
            </p>
            <div className="flex flex-col gap-2 pt-2">
              {canDeleteForEveryone && (
                <Button variant="destructive" onClick={() => handleDelete('everyone')}>
                  Delete for everyone
                </Button>
              )}
              <Button variant={canDeleteForEveryone ? 'outline' : 'destructive'} onClick={() => handleDelete('me')}>
                Delete for me
              </Button>
              <Button variant="ghost" onClick={() => setIsDeleteDialogOpen(false)}>
                Cancel
              </Button>
            </div>
          </DialogContent>
        </Dialog>
      </DropdownMenuContent>
    </DropdownMenu>
  );
};

export default MessageMenu;
