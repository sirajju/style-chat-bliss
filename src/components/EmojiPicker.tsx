import { useRef, useState } from 'react';
import { Smile, Search } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Popover, PopoverTrigger, PopoverContent } from '@/components/ui/popover';
import { useTheme } from '@/contexts/ThemeContext';
import { EMOJI_CATALOG, EMOJI_PACKS, normalizeEmojiPack } from '@/lib/emoji/packs';
import { EmojiGlyph } from '@/components/emoji/PackedEmoji';

interface EmojiPickerProps {
  onEmojiSelect: (emoji: string) => void;
  disabled?: boolean;
}

export const EmojiPicker = ({ onEmojiSelect, disabled }: EmojiPickerProps) => {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const selected = useRef(false);
  const { emojiPack, setEmojiPack } = useTheme();
  const term = query.trim().toLowerCase();
  const groups = EMOJI_CATALOG.map(group => ({
    ...group, items: group.items.filter(item => !term || item.name.includes(term) || item.emoji.includes(term)),
  })).filter(group => group.items.length > 0);

  return (
    <Popover open={open && !disabled} onOpenChange={value => { setOpen(value); if (value) { setQuery(''); selected.current = false; } }}>
      <PopoverTrigger asChild>
        <Button type="button" variant="ghost" size="icon" className="h-9 w-9" aria-label="Choose emoji" disabled={disabled}>
          <Smile className="h-4 w-4" />
        </Button>
      </PopoverTrigger>
      <PopoverContent side="top" align="end" collisionPadding={8} className="w-[min(22rem,calc(100vw-1rem))] max-h-[min(25rem,var(--radix-popover-content-available-height))] flex flex-col overflow-hidden rounded-xl p-0"
        aria-label="Emoji picker" onCloseAutoFocus={event => { if (selected.current) event.preventDefault(); }}>
        <div className="space-y-2 border-b border-border p-3">
          <div className="flex items-center justify-between gap-2">
            <span className="text-sm font-semibold">Emoji</span>
            <select aria-label="Emoji pack" value={emojiPack} onChange={e => setEmojiPack(normalizeEmojiPack(e.target.value))}
              className="max-w-[60%] rounded-md border border-input bg-background px-2 py-1.5 text-sm focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring">
              {EMOJI_PACKS.map(pack => <option key={pack.id} value={pack.id}>{pack.label}</option>)}
            </select>
          </div>
          <label className="flex items-center gap-2 rounded-md border border-input bg-background px-2.5 focus-within:ring-2 focus-within:ring-ring">
            <Search className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />
            <input value={query} onChange={e => setQuery(e.target.value)} aria-label="Search emoji" placeholder="Search emoji"
              className="min-w-0 flex-1 bg-transparent py-2 text-sm outline-none" />
          </label>
        </div>
        <div className="min-h-0 overflow-y-auto overscroll-contain p-2">
          {groups.map(group => (
            <section key={group.label} className="mb-2">
              <h4 className="px-1 py-2 text-xs font-semibold text-muted-foreground">{group.label}</h4>
              <div className="grid grid-cols-7 gap-0.5">
                {group.items.map(({ emoji, name }) => (
                  <button key={emoji} type="button" aria-label={`Insert ${name} ${emoji}`} title={name}
                    className="grid h-10 min-w-0 place-items-center rounded-md text-2xl leading-none hover:bg-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring"
                    onClick={() => { selected.current = true; onEmojiSelect(emoji); setOpen(false); }}>
                    <EmojiGlyph emoji={emoji} />
                  </button>
                ))}
              </div>
            </section>
          ))}
          {!groups.length && <p role="status" className="px-2 py-5 text-center text-sm text-muted-foreground">No matching emoji.</p>}
        </div>
      </PopoverContent>
    </Popover>
  );
};
