import { useEffect, useMemo, useRef, useState, type KeyboardEvent as ReactKeyboardEvent } from 'react';
import { Smile, Search, Star, X, Clock3 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Popover, PopoverTrigger, PopoverContent } from '@/components/ui/popover';
import { useTheme } from '@/contexts/ThemeContext';
import { useEmojiHistory } from '@/contexts/emoji-history-state';
import { EMOJI_PACKS, normalizeEmojiPack } from '@/lib/emoji/packs';
import { EmojiGlyph } from '@/components/emoji/PackedEmoji';
import { emojiItem, MAX_FAVOURITE_EMOJI, searchEmoji } from '@/lib/emoji-history';

interface EmojiPickerProps {
  /** True only when the composer accepted the insertion. */
  onEmojiSelect: (emoji: string) => boolean;
  disabled?: boolean;
  insertionDisabled?: boolean;
  onFocusComposer: () => void;
}
type Collection = 'recent' | 'favourites' | 'all';

const PAGE_SIZE = 120;
const collections: {id:Collection;label:string}[]=[
  {id:'recent',label:'Recent'},{id:'favourites',label:'Favourites'},{id:'all',label:'All'},
];

export const EmojiPicker = ({ onEmojiSelect, disabled, insertionDisabled, onFocusComposer }: EmojiPickerProps) => {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [collection,setCollection]=useState<Collection>('all');
  const [editing,setEditing]=useState(false);
  const [category,setCategory]=useState<string>('Smileys & Emotion');
  const [pageSizes,setPageSizes]=useState<Record<string, number>>({});
  const {history,record,toggleFavourite,clearRecent}=useEmojiHistory();
  const explicitClose = useRef(false);
  const openedFromComposer=useRef(false);
  const panelRef = useRef<HTMLDivElement>(null);
  const scrollRef = useRef<HTMLDivElement>(null);
  const editRef = useRef<HTMLButtonElement>(null);
  const recentRef = useRef<HTMLButtonElement>(null);
  const allRef = useRef<HTMLButtonElement>(null);
  const searchRef = useRef<HTMLInputElement>(null);
  useEffect(() => { if (disabled) setOpen(false); }, [disabled]);
  // A transient toast can be Radix's newest dismissable layer. Give Escape
  // to the focused picker/composer first, without dismissing the conversation.
  useEffect(() => {
    if (!open || disabled) return;
    const escape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape' || event.defaultPrevented || event.isComposing || event.repeat ||
          !(event.target instanceof Element) || event.target instanceof HTMLSelectElement) return;
      const inComposer = !!event.target.closest('[data-emoji-keep-open]');
      if (!inComposer && !panelRef.current?.contains(event.target)) return;
      event.preventDefault();
      event.stopPropagation();
      explicitClose.current = inComposer;
      setOpen(false);
    };
    window.addEventListener('keydown', escape, true);
    return () => window.removeEventListener('keydown', escape, true);
  }, [open, disabled]);
  const { emojiPack, setEmojiPack } = useTheme();
  const searching=!!query.trim();
  const activeCollection=searching?'all':collection;
  const favourites=useMemo(()=>new Set(history.favourites),[history.favourites]);
  const groups=useMemo(()=>{
    if(searching || collection==='all') return searchEmoji(query,history);
    const items=history[collection].map(emojiItem);
    return items.length?[{label:collection==='recent'?'Recently used':'Favourites',items}]:[];
  },[query,searching,collection,history]);
  const visibleGroups = activeCollection === 'all' && !searching ? groups.filter(group=>group.label===category) : groups;
  const browse=(next:Collection)=>{
    setCollection(next);setQuery('');setPageSizes({});
    if(scrollRef.current)scrollRef.current.scrollTop=0;
  };
  const changeQuery=(value:string)=>{
    setQuery(value);setPageSizes({});
    if(scrollRef.current)scrollRef.current.scrollTop=0;
  };
  const pick=(emoji:string,button:HTMLButtonElement)=>{
    if(editing){
      // Removing an item from its own collection unmounts the focused tile.
      // Keep keyboard focus on a stable action rather than dropping to body.
      const mayDisappear=activeCollection==='favourites' || (searching && emojiItem(emoji).name==='native emoji' && query.trim()!==emoji && !history.recent.includes(emoji));
      if(mayDisappear && favourites.has(emoji) && document.activeElement===button) editRef.current?.focus({preventScroll:true});
      toggleFavourite(emoji);
    }else if(!insertionDisabled && onEmojiSelect(emoji)) record(emoji);
  };

  const navigateGrid=(event:ReactKeyboardEvent<HTMLDivElement>)=>{
    const target=event.target;
    if(!(target instanceof HTMLButtonElement) || !target.hasAttribute('data-emoji-tile')) return;
    const tiles=Array.from(event.currentTarget.querySelectorAll<HTMLButtonElement>('[data-emoji-tile]:not(:disabled)'));
    const index=tiles.indexOf(target);
    if(index<0)return;
    let next:HTMLButtonElement|undefined;
    if(event.key==='ArrowRight')next=tiles[index+1];
    else if(event.key==='ArrowLeft')next=tiles[index-1];
    else if(event.key==='Home')next=tiles[0];
    else if(event.key==='End')next=tiles[tiles.length-1];
    else if(event.key==='ArrowUp'||event.key==='ArrowDown'){
      const box=target.getBoundingClientRect(), direction=event.key==='ArrowDown'?1:-1;
      let best=Infinity;
      for(const tile of tiles){
        const rect=tile.getBoundingClientRect(),dy=(rect.top-box.top)*direction;
        if(dy<1)continue;
        // Prefer the next visual row, then the closest column in that row.
        const score=dy*1000+Math.abs(rect.left-box.left);
        if(score<best){best=score;next=tile;}
      }
    }else return;
    if(next){event.preventDefault();next.focus();}
  };

  return (
    <Popover open={open && !disabled} onOpenChange={value => {
      setOpen(value);
      if (value) {
        setQuery('');setPageSizes({});setEditing(false);setCollection(history.recent.length?'recent':history.favourites.length?'favourites':'all');
        explicitClose.current = false;
      }else openedFromComposer.current=false;
    }}>
      <PopoverTrigger asChild>
        <Button type="button" variant="ghost" size="icon" className="h-9 w-9" aria-label="Choose emoji" disabled={disabled}
          onPointerDown={event=>{
            openedFromComposer.current=!!document.activeElement?.matches('[data-bliss-composer]');
            if(event.isPrimary && event.button===0 && openedFromComposer.current)event.preventDefault();
          }}
          onKeyDown={()=>{openedFromComposer.current=false;}}>
          <Smile className="h-4 w-4" />
        </Button>
      </PopoverTrigger>
      <PopoverContent ref={panelRef} side="top" align="end" collisionPadding={8}
        className="w-[min(22rem,calc(100vw-1rem))] max-h-[min(25rem,var(--radix-popover-content-available-height))] flex flex-col overflow-y-auto overscroll-contain rounded-xl p-0"
        aria-label="Emoji picker"
        onOpenAutoFocus={event=>{
          if(openedFromComposer.current){event.preventDefault();onFocusComposer();}
          openedFromComposer.current=false;
        }}
        onInteractOutside={event => {
          if (event.target instanceof Element && event.target.closest("[data-emoji-keep-open]")) event.preventDefault();
        }}
        onEscapeKeyDown={() => { explicitClose.current = document.activeElement?.hasAttribute("data-emoji-keep-open") ?? false; }}
        onCloseAutoFocus={event => { if (explicitClose.current) { event.preventDefault(); onFocusComposer(); } }}>
        <div className="shrink-0 space-y-2 border-b border-border px-2.5 py-2">
          <div className="flex items-center justify-between gap-2">
            <span className="flex-1 text-sm font-semibold">Emoji</span>
            <select aria-label="Emoji pack" value={emojiPack} onChange={e => setEmojiPack(normalizeEmojiPack(e.target.value))}
              className="min-h-11 max-w-[60%] rounded-lg border border-input bg-background px-2 text-sm focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring">
              {EMOJI_PACKS.map(pack => <option key={pack.id} value={pack.id}>{pack.label}</option>)}
            </select>
            <Button type="button" size="icon" variant="ghost" className="h-11 w-11 shrink-0" aria-label="Close emoji picker"
              onClick={() => { explicitClose.current = true; setOpen(false); }}><X className="h-4 w-4" /></Button>
          </div>
          <label className="flex items-center gap-2 rounded-lg border border-input bg-background px-2.5 focus-within:ring-2 focus-within:ring-ring">
            <Search className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />
            <input ref={searchRef} value={query} onChange={e => changeQuery(e.target.value)} aria-label="Search emoji" placeholder="Search or paste an emoji"
              className="min-h-10 min-w-0 flex-1 bg-transparent py-2 text-sm outline-none" />
            {query && <button type="button" aria-label="Clear emoji search" onClick={()=>{searchRef.current?.focus({preventScroll:true});changeQuery('');}}
              className="grid h-11 w-11 shrink-0 place-items-center rounded-lg text-muted-foreground hover:bg-muted focus-visible:outline focus-visible:outline-2"><X className="h-4 w-4"/></button>}
          </label>
          <div className="flex items-center gap-1.5">
            <div role="group" aria-label="Emoji collection" className="grid min-w-0 flex-1 grid-cols-3 rounded-xl border border-border bg-muted p-0.5">
              {collections.map(tab=><button key={tab.id} ref={tab.id==='recent'?recentRef:tab.id==='all'?allRef:undefined} type="button"
                aria-pressed={activeCollection===tab.id} onClick={()=>browse(tab.id)}
                className={`min-h-11 min-w-0 rounded-lg px-0.5 text-xs font-semibold focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring ${activeCollection===tab.id?'bg-card text-foreground shadow-sm ring-1 ring-border':'text-muted-foreground hover:bg-card/70 hover:text-foreground'}`}>
                {tab.label}
              </button>)}
            </div>
            <Button ref={editRef} type="button" variant={editing?'secondary':'ghost'} aria-label={editing?'Done editing emoji favourites':'Edit emoji favourites'}
              aria-pressed={editing} className={`h-11 shrink-0 gap-1 px-2 text-xs ${editing?'bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]':''}`}
              title={editing?'Done editing favourites':'Edit favourites'} onClick={()=>{setEditing(value=>!value);}}>
              <Star aria-hidden="true" className={editing?'fill-current':''}/>{editing?'Done':'Edit'}
            </Button>
          </div>
          {!searching && activeCollection==='all' && <select aria-label="Emoji category" value={category}
            onChange={event=>{setCategory(event.target.value);setPageSizes({});if(scrollRef.current)scrollRef.current.scrollTop=0;}}
            className="min-h-10 w-full rounded-lg border border-input bg-background px-2 text-sm focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring">
            {groups.map(group=><option key={group.label} value={group.label}>{group.label} ({group.items.length})</option>)}
          </select>}
        </div>
        <div ref={scrollRef} onKeyDown={navigateGrid} className="min-h-[5rem] flex-1 overflow-y-auto overscroll-contain px-2 py-1.5">
          {editing && <p className="px-1 py-2 text-xs leading-relaxed text-muted-foreground" role="status">
            {history.favourites.length>=MAX_FAVOURITE_EMOJI?'Favourite limit reached. Remove one to add another.':'Choose emoji to add or remove favourites. Nothing is inserted while editing.'}
          </p>}
          {!editing && activeCollection==='recent' && history.recent.length>0 && <div className="flex justify-end">
            <Button variant="ghost" type="button" className="min-h-11 px-2 text-xs text-muted-foreground" onClick={()=>{
              recentRef.current?.focus({preventScroll:true});clearRecent();
            }}>Clear recent</Button>
          </div>}
          {visibleGroups.map(group => (
            <section key={group.label} aria-label={group.label} className="mb-1">
              <h4 className="px-1 py-1.5 text-xs font-semibold text-muted-foreground">{group.label}</h4>
              <div className="grid grid-cols-[repeat(auto-fill,minmax(44px,1fr))] gap-0.5">
                {group.items.slice(0,pageSizes[group.label]??PAGE_SIZE).map(({ emoji, name }) => {
                  const favourite=favourites.has(emoji);
                  return <button key={emoji} type="button" data-emoji-tile aria-label={editing?`${favourite?'Remove':'Add'} ${name} ${emoji} ${favourite?'from':'to'} favourites`:`Insert ${name} ${emoji}`}
                    aria-pressed={editing?favourite:undefined} title={editing?(favourite?'Remove favourite':'Add favourite'):name}
                    className={`relative grid h-11 min-w-0 place-items-center rounded-lg text-2xl leading-none hover:bg-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring disabled:opacity-50 disabled:cursor-not-allowed ${editing&&favourite?'bg-[var(--bliss-selected)] ring-1 ring-[var(--bliss-focus)]':''}`}
                    disabled={editing?(!favourite&&history.favourites.length>=MAX_FAVOURITE_EMOJI):insertionDisabled}
                    onPointerDown={event=>{if(!editing&&event.isPrimary&&event.button===0)event.preventDefault();}}
                    onMouseDown={event=>{if(!editing)event.preventDefault();}}
                    onClick={event=>pick(emoji,event.currentTarget)}>
                    <EmojiGlyph emoji={emoji} />
                    {favourite && <Star aria-hidden="true" className="pointer-events-none absolute right-1 top-1 h-3 w-3 fill-current text-amber-600 dark:text-amber-400"/>}
                  </button>;
                })}
              </div>
              {group.items.length > (pageSizes[group.label]??PAGE_SIZE) && <Button type="button" variant="ghost" className="mt-1 h-11 w-full text-xs"
                onClick={event=>{
                  const previouslyVisible=pageSizes[group.label]??PAGE_SIZE;
                  setPageSizes(old=>({...old,[group.label]:previouslyVisible+PAGE_SIZE}));
                  // The last page removes this control; focus the first new tile.
                  const section=event.currentTarget.closest("section");
                  requestAnimationFrame(()=>section?.querySelectorAll<HTMLButtonElement>('[data-emoji-tile]')[previouslyVisible]?.focus({preventScroll:true}));
                }}>Show more ({group.items.length-(pageSizes[group.label]??PAGE_SIZE)} remaining)</Button>}
            </section>
          ))}
          {!visibleGroups.length && <div className="flex flex-col items-center gap-2 px-2 py-5 text-center text-sm text-muted-foreground">
            <div role="status" className="flex flex-col items-center gap-2">{activeCollection==='recent'? <><Clock3 className="h-5 w-5" aria-hidden="true"/>No recent emojis yet.</>:
              activeCollection==='favourites'? <><Star className="h-5 w-5" aria-hidden="true"/>No favourite emojis yet.</> : 'No matching emoji.'}</div>
            {!searching && activeCollection!=='all' && <Button type="button" variant="outline" className="h-11" onClick={()=>{browse('all');if(activeCollection==='favourites'){setEditing(true);editRef.current?.focus({preventScroll:true});}else allRef.current?.focus({preventScroll:true});}}>
              {activeCollection==='favourites'?'Choose favourites':'Browse all'}
            </Button>}
          </div>}
        </div>
      </PopoverContent>
    </Popover>
  );
};
