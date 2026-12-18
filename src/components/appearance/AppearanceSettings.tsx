import { Check, Monitor, Moon, Sun } from "lucide-react";
import { useTheme, type FontSize } from "@/contexts/ThemeContext";
import { ACCENTS } from "@/lib/appearance";
import { WallpaperPicker } from "./WallpaperPicker";

const MODES = [
  { id: "light", label: "Light", icon: Sun },
  { id: "dark", label: "Dark", icon: Moon },
  { id: "system", label: "System", icon: Monitor },
] as const;
const SIZES: { id: FontSize; label: string; sample: string }[] = [
  { id: "small", label: "Small", sample: "text-xs" },
  { id: "medium", label: "Medium", sample: "text-sm" },
  { id: "large", label: "Large", sample: "text-base" },
];

/** Theme, accent colour, chat text size and wallpaper; synced to the account. */
export function AppearanceSettings({ signedIn }: { signedIn: boolean }) {
  const { appearance, updateAppearance } = useTheme();
  const segment = (active: boolean) =>
    `flex flex-1 items-center justify-center gap-2 rounded-lg border px-3 py-2 text-sm font-medium transition ${active ? "border-emerald-600 bg-emerald-50 text-emerald-800 dark:bg-emerald-950/40 dark:text-emerald-200" : "border-border hover:bg-muted"} focus-visible:outline focus-visible:outline-2`;
  return (
    <div className="space-y-6">
      <section className="space-y-2">
        <h3 className="text-sm font-semibold">Mode</h3>
        <div className="flex gap-2" role="radiogroup" aria-label="Mode">
          {MODES.map(m => (
            <button key={m.id} type="button" role="radio" aria-checked={appearance.theme === m.id} className={segment(appearance.theme === m.id)}
              onClick={() => updateAppearance({ theme: m.id })}><m.icon className="h-4 w-4" />{m.label}</button>
          ))}
        </div>
      </section>
      <section className="space-y-2">
        <h3 className="text-sm font-semibold">Colour</h3>
        <div className="flex flex-wrap gap-3" role="radiogroup" aria-label="Colour">
          {ACCENTS.map(a => (
            <button key={a.id} type="button" role="radio" aria-checked={appearance.accent === a.id} aria-label={a.label} title={a.label}
              onClick={() => updateAppearance({ accent: a.id })}
              className={`grid h-10 w-10 place-items-center rounded-full text-white ring-offset-2 ring-offset-background transition ${appearance.accent === a.id ? "ring-2 ring-foreground" : "hover:scale-105"} focus-visible:outline focus-visible:outline-2`}
              style={{ backgroundColor: a.swatch }}>
              {appearance.accent === a.id && <Check className="h-4 w-4" />}
            </button>
          ))}
        </div>
      </section>
      <section className="space-y-2">
        <h3 className="text-sm font-semibold">Chat text size</h3>
        <div className="flex gap-2" role="radiogroup" aria-label="Chat text size">
          {SIZES.map(s => (
            <button key={s.id} type="button" role="radio" aria-checked={appearance.fontSize === s.id} className={segment(appearance.fontSize === s.id)}
              onClick={() => updateAppearance({ fontSize: s.id })}><span className={s.sample}>Aa</span>{s.label}</button>
          ))}
        </div>
      </section>
      <section className="space-y-2">
        <h3 className="text-sm font-semibold">Wallpaper</h3>
        <WallpaperPicker signedIn={signedIn} />
      </section>
      {!signedIn && <p className="text-xs text-muted-foreground">Sign in to keep these settings on all your devices and to upload your own pictures.</p>}
    </div>
  );
}
