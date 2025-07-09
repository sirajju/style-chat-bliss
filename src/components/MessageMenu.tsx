
import React from 'react';
import { MoreVertical, Edit, Trash2, Copy, Reply, Forward, Pin } from 'lucide-react';
import {
  ContextMenu,
  ContextMenuContent,
  ContextMenuItem,
  ContextMenuSeparator,
  ContextMenuTrigger,
} from '@/components/ui/context-menu';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from '@/components/ui/dialog';
import { Button } from '@/components/ui/button';

interface MessageMenuProps {
  messageId: string;
  messageText: string;
  isOwn: boolean;
  onEdit?: (messageId: string, newText: string) => void;
  onDelete?: (messageId: string) => void;
  onCopy?: (text: string) => void;
  onReply?: (messageId: string) => void;
  onForward?: (messageId: string) => void;
  onPin?: (messageId: string) => void;
}

const MessageMenu: React.FC<MessageMenuProps> = ({
  messageId,
  messageText,
  isOwn,
  onEdit,
  onDelete,
  onCopy,
  onReply,
  onForward,
  onPin
}) => {
  const [isDeleteDialogOpen, setIsDeleteDialogOpen] = React.useState(false);

  const handleCopy = () => {
    navigator.clipboard.writeText(messageText);
    onCopy?.(messageText);
  };

  const handleDelete = () => {
    onDelete?.(messageId);
    setIsDeleteDialogOpen(false);
  };

  return (
    <ContextMenu>
      <ContextMenuTrigger asChild>
        <button className="opacity-0 group-hover:opacity-100 transition-opacity duration-200 p-1 rounded hover:bg-gray-100 dark:hover:bg-gray-800">
          <MoreVertical className="w-4 h-4 text-gray-500" />
        </button>
      </ContextMenuTrigger>
      <ContextMenuContent className="w-48">
        <ContextMenuItem onClick={() => onReply?.(messageId)} className="cursor-pointer">
          <Reply className="w-4 h-4 mr-2" />
          Reply
        </ContextMenuItem>
        
        <ContextMenuItem onClick={() => onForward?.(messageId)} className="cursor-pointer">
          <Forward className="w-4 h-4 mr-2" />
          Forward
        </ContextMenuItem>
        
        <ContextMenuItem onClick={handleCopy} className="cursor-pointer">
          <Copy className="w-4 h-4 mr-2" />
          Copy
        </ContextMenuItem>
        
        <ContextMenuItem onClick={() => onPin?.(messageId)} className="cursor-pointer">
          <Pin className="w-4 h-4 mr-2" />
          Pin Message
        </ContextMenuItem>
        
        <ContextMenuSeparator />
        
        {isOwn && (
          <ContextMenuItem onClick={() => onEdit?.(messageId, messageText)} className="cursor-pointer">
            <Edit className="w-4 h-4 mr-2" />
            Edit
          </ContextMenuItem>
        )}
        
        <Dialog open={isDeleteDialogOpen} onOpenChange={setIsDeleteDialogOpen}>
          <DialogTrigger asChild>
            <ContextMenuItem 
              onSelect={(e) => {
                e.preventDefault();
                setIsDeleteDialogOpen(true);
              }}
              className="cursor-pointer text-red-600 dark:text-red-400 focus:text-red-600 focus:bg-red-50 dark:focus:bg-red-950"
            >
              <Trash2 className="w-4 h-4 mr-2" />
              Delete
            </ContextMenuItem>
          </DialogTrigger>
          <DialogContent>
            <DialogHeader>
              <DialogTitle>Delete Message</DialogTitle>
            </DialogHeader>
            <div className="py-4">
              <p className="text-sm text-gray-600 dark:text-gray-400 mb-4">
                Are you sure you want to delete this message? This action cannot be undone.
              </p>
              <div className="flex justify-end space-x-2">
                <Button 
                  variant="outline" 
                  onClick={() => setIsDeleteDialogOpen(false)}
                >
                  Cancel
                </Button>
                <Button 
                  variant="destructive" 
                  onClick={handleDelete}
                >
                  Delete
                </Button>
              </div>
            </div>
          </DialogContent>
        </Dialog>
      </ContextMenuContent>
    </ContextMenu>
  );
};

export default MessageMenu;
