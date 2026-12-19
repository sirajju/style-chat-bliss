import { Check } from "lucide-react";
import { useId, type ReactNode } from "react";
import { useTheme, type FontSize } from "@/contexts/ThemeContext";
import { ACCENTS } from "@/lib/appearance";
import { THEME_MODES } from "@/lib/theme-modes";
import { EMOJI_PACKS } from '@/lib/emoji/packs';
import { EmojiGlyph } from '@/components/emoji/PackedEmoji';
import { WallpaperPicker } from "./WallpaperPicker";

const SIZES: { id: FontSize; label: string; sample: string }[] = [
  { id: "small", label: "Small", sample: "text-xs" },
  { id: "medium", label: "Medium", sample: "text-sm" },
  { id: "large", label: "Large", sample: "text-base" },
];

function Choice({ name, value, checked, select, children }: {
  name: string; value: string; checked: boolean; select: () => void; children: ReactNode;
}) {
  return (
    <label className="bliss-choice relative cursor-pointer flex-col" data-state={checked ? "checked" : "unchecked"}>
      <input className="sr-only" type="radio" name={name} value={value} checked={checked} onChange={select} />
      {children}
    </label>
  );
}

const CheckMark = ({ selected }: { selected: boolean }) => (
  <span className="grid h-4 w-4 place-items-center" aria-hidden="true">{selected && <Check className="h-4 w-4" />}</span>
);

/** Shared mode preference, accent, text size and wallpaper; synced to the account. */
export function AppearanceSettings({ signedIn }: { signedIn: boolean }) {
  const { appearance, updateAppearance, setTheme, emojiPack, setEmojiPack } = useTheme();
  const id = useId();
  return (
    <div className="space-y-6">
      <div className="grid min-w-0 gap-6 md:grid-cols-[minmax(0,1fr)_minmax(0,1.1fr)]">
        <div className="min-w-0 space-y-6">
          <fieldset className="min-w-0">
            <legend className="mb-2 text-sm font-semibold">Mode</legend>
            <div className="grid grid-cols-3 gap-2">
              {THEME_MODES.map(m => (
                <Choice key={m.id} name={id + "-mode"} value={m.id} checked={appearance.theme === m.id} select={() => setTheme(m.id)}>
                  <m.icon className="h-5 w-5" aria-hidden="true" />
                  <span>{m.label}</span>
                  <CheckMark selected={appearance.theme === m.id} />
                </Choice>
              ))}
            </div>
          </fieldset>
          <fieldset className="min-w-0">
            <legend className="mb-2 text-sm font-semibold">Colour</legend>
            <div className="grid grid-cols-3 gap-2">
              {ACCENTS.map(a => (
                <Choice key={a.id} name={id + "-colour"} value={a.id} checked={appearance.accent === a.id} select={() => updateAppearance({ accent: a.id })}>
                  <span className="grid h-7 w-7 place-items-center rounded-full text-white" style={{ backgroundColor: a.swatch }} aria-hidden="true">
                    {appearance.accent === a.id && <Check className="h-4 w-4" />}
                  </span>
                  <span className="text-xs">{a.label}</span>
                </Choice>
              ))}
            </div>
          </fieldset>
          <fieldset className="min-w-0">
            <legend className="mb-2 text-sm font-semibold">Chat text size</legend>
            <div className="grid grid-cols-3 gap-2">
              {SIZES.map(s => (
                <Choice key={s.id} name={id + "-size"} value={s.id} checked={appearance.fontSize === s.id} select={() => updateAppearance({ fontSize: s.id })}>
                  <span className={s.sample} aria-hidden="true">Aa</span>
                  {s.label}
                  <CheckMark selected={appearance.fontSize === s.id} />
                </Choice>
              ))}
            </div>
          </fieldset>
          <fieldset className="min-w-0">
            <legend className="mb-2 text-sm font-semibold">Emoji pack</legend>
            <div className="space-y-2">
              {EMOJI_PACKS.map(pack => (
                <Choice key={pack.id} name={id + "-emoji"} value={pack.id} checked={emojiPack === pack.id} select={() => setEmojiPack(pack.id)}>
                  <div className="flex w-full items-center gap-2 text-left">
                    <span aria-hidden="true" className="flex shrink-0 gap-0.5 text-lg"><EmojiGlyph emoji="😀" pack={pack.id} /><EmojiGlyph emoji="❤️" pack={pack.id} /></span>
                    <span className="min-w-0 flex-1"><span className="block font-medium">{pack.label}</span><span className="block text-xs text-muted-foreground">{pack.description}</span></span>
                    <CheckMark selected={emojiPack === pack.id} />
                  </div>
                </Choice>
              ))}
            </div>
            <p className="mt-2 text-xs text-muted-foreground">Changes this device only. Other people see emoji in their own style. <a className="underline" href="emoji-licenses/twemoji.txt" target="_blank" rel="noreferrer">Twemoji license</a> · <a className="underline" href="emoji-licenses/noto.txt" target="_blank" rel="noreferrer">Noto license</a></p>
          </fieldset>
        </div>
        <section className="min-w-0 space-y-2 md:border-l md:pl-6">
          <h3 className="text-sm font-semibold">Wallpaper</h3>
          <WallpaperPicker signedIn={signedIn} />
        </section>
      </div>
      {!signedIn && <p className="text-sm text-muted-foreground">Sign in to sync mode, colour, text size and wallpaper across devices and to upload your own pictures.</p>}
    </div>
  );
}
