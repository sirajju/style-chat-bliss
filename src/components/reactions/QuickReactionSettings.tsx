import { Switch } from "@/components/ui/switch";
import { EmojiGlyph } from "@/components/emoji/PackedEmoji";
import { REACTION_CHOICES, type QuickReactionPreference } from "@/lib/quick-reaction";
import { EMOJI_CATALOG } from "@/lib/emoji/packs";

const names = new Map(EMOJI_CATALOG.flatMap(c=>c.items.map(e=>[e.emoji,e.name] as const)));
export function QuickReactionSettings({preference,onChange}:{preference:QuickReactionPreference;onChange:(value:QuickReactionPreference)=>void}) {
  return <div className="space-y-4">
    <div className="flex items-center justify-between gap-4">
      <div className="min-w-0"><label htmlFor="double-tap-reactions" className="text-base font-medium">Double-tap reactions</label>
        <p className="text-sm text-muted-foreground">Double-tap text bubbles in direct chats on a touchscreen to react or remove your favourite reaction.</p></div>
      <Switch id="double-tap-reactions" className="bliss-settings-switch shrink-0" checked={preference.enabled} onCheckedChange={enabled=>onChange({...preference,enabled})}/>
    </div>
    <fieldset className="min-w-0 border-t border-border pt-3">
      <legend className="text-sm font-semibold">Favourite reaction</legend>
      <p className="mb-3 text-sm text-muted-foreground">Also shown first in the direct-chat reaction picker. Saved for this account on this device.</p>
      <div className="grid grid-cols-[repeat(auto-fit,minmax(44px,1fr))] gap-1.5">
        {REACTION_CHOICES.map(emoji=><label key={emoji} className="relative cursor-pointer">
          <input className="peer sr-only" type="radio" name="favourite-reaction" value={emoji} checked={preference.emoji===emoji}
            aria-label={`${emoji} ${names.get(emoji)||""}`.trim()} onChange={()=>onChange({...preference,emoji})}/>
          <span className="grid h-11 place-items-center rounded-lg border border-border bg-card text-2xl hover:bg-accent peer-checked:border-[var(--bliss-focus)] peer-checked:bg-[var(--bliss-selected)] peer-checked:ring-1 peer-checked:ring-[var(--bliss-focus)] peer-focus-visible:outline peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-ring">
            <EmojiGlyph emoji={emoji}/>
          </span>
        </label>)}
      </div>
    </fieldset>
  </div>;
}
