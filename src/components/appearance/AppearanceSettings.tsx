import { Check } from "lucide-react";
import { useId, type ReactNode } from "react";
import { useTheme, type FontSize } from "@/contexts/ThemeContext";
import { ACCENTS } from "@/lib/appearance";
import { THEME_MODES } from "@/lib/theme-modes";
import { EMOJI_PACKS, normalizeEmojiPack } from "@/lib/emoji/packs";
import { EmojiGlyph } from "@/components/emoji/PackedEmoji";
import { WallpaperPicker } from "./WallpaperPicker";

const SIZES: { id: FontSize; label: string; sample: string }[] = [
  { id: "small", label: "Small", sample: "text-xs" },
  { id: "medium", label: "Medium", sample: "text-sm" },
  { id: "large", label: "Large", sample: "text-base" },
];

function Choice({ name, value, checked, select, children, className = "", label }: {
  name: string; value: string; checked: boolean; select: () => void; children: ReactNode; className?: string; label?: string;
}) {
  return (
    <label className={`bliss-appearance-choice relative cursor-pointer ${className}`} data-state={checked ? "checked" : "unchecked"}>
      <input className="sr-only" type="radio" name={name} value={value} checked={checked} onChange={select} aria-label={label} />
      {children}
    </label>
  );
}

/** Shared appearance preferences with a live chat preview and compact controls. */
export function AppearanceSettings({ signedIn }: { signedIn: boolean }) {
  const { appearance, updateAppearance, setTheme, emojiPack, setEmojiPack } = useTheme();
  const id = useId();
  return (
    <div className="grid min-w-0 gap-4 md:grid-cols-[minmax(0,1fr)_minmax(0,1.04fr)] md:gap-6">
      <section className="min-w-0 space-y-4 md:border-r md:border-border md:pr-6">
        <fieldset className="min-w-0">
          <legend className="mb-2 text-sm font-semibold">Mode</legend>
          <div className="bliss-appearance-segment grid grid-cols-3 gap-1">
            {THEME_MODES.map(m => (
              <Choice key={m.id} name={id + "-mode"} value={m.id} checked={appearance.theme === m.id} select={() => setTheme(m.id)}
                className="flex items-center justify-center gap-1.5 px-2 py-2 text-sm">
                <m.icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                <span>{m.label}</span>
              </Choice>
            ))}
          </div>
        </fieldset>
        <fieldset className="min-w-0">
          <legend className="mb-2 text-sm font-semibold">Colour</legend>
          <div className="grid grid-cols-6 gap-1">
            {ACCENTS.map(a => (
              <Choice key={a.id} name={id + "-colour"} value={a.id} label={a.label} checked={appearance.accent === a.id} select={() => updateAppearance({ accent: a.id })}
                className="flex min-w-0 flex-col items-center gap-1 px-0.5 py-2 text-[11px]">
                <span className="relative grid h-7 w-7 place-items-center rounded-full text-white" style={{ backgroundColor: a.swatch }} aria-hidden="true">
                  {appearance.accent === a.id && <Check className="h-4 w-4 drop-shadow-sm" strokeWidth={2.5} />}
                </span>
                <span className="max-w-full truncate">{a.label}</span>
              </Choice>
            ))}
          </div>
        </fieldset>
        <fieldset className="min-w-0">
          <legend className="mb-2 text-sm font-semibold">Chat text size</legend>
          <div className="bliss-appearance-segment grid grid-cols-3 gap-1">
            {SIZES.map(s => (
              <Choice key={s.id} name={id + "-size"} value={s.id} checked={appearance.fontSize === s.id} select={() => updateAppearance({ fontSize: s.id })}
                className="flex items-center justify-center gap-1.5 px-1 py-2 text-sm">
                <span className={s.sample + " font-semibold"} aria-hidden="true">Aa</span>
                {s.label}
              </Choice>
            ))}
          </div>
        </fieldset>
        <fieldset className="min-w-0">
          <legend className="mb-2 text-sm font-semibold">Emoji pack</legend>
          <div className="flex min-w-0 flex-wrap items-center gap-2">
            <select aria-label="Emoji pack" value={emojiPack} onChange={event=>setEmojiPack(normalizeEmojiPack(event.target.value))}
              className="min-h-11 min-w-0 flex-1 rounded-xl border border-input bg-background px-3 text-sm font-medium focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring">
              {EMOJI_PACKS.map(pack=><option key={pack.id} value={pack.id}>{pack.label}</option>)}
            </select>
            <div aria-label="Emoji pack preview" className="flex shrink-0 gap-1.5 rounded-xl bg-muted px-2.5 py-2 text-2xl leading-none">
              <EmojiGlyph emoji="😀" pack={emojiPack}/><EmojiGlyph emoji="❤️" pack={emojiPack}/><EmojiGlyph emoji="🫢" pack={emojiPack}/>
            </div>
          </div>
          <p className="mt-2 text-xs text-muted-foreground">On this device only. <a className="underline" href="emoji-licenses/twemoji.txt" target="_blank" rel="noreferrer">Twemoji</a> · <a className="underline" href="emoji-licenses/noto.txt" target="_blank" rel="noreferrer">Noto</a> licenses</p>
        </fieldset>
      </section>
      <section className="min-w-0 space-y-2 border-t border-border pt-4 md:border-t-0 md:pt-0">
        <h3 className="text-sm font-semibold">Wallpaper</h3>
        <WallpaperPicker signedIn={signedIn} />
      </section>
      {!signedIn && <p className="text-xs text-muted-foreground md:col-span-2">Sign in to sync mode, colour, text size and wallpaper across devices and upload your own pictures.</p>}
    </div>
  );
}
