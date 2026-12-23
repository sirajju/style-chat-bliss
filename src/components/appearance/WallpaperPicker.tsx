import { useEffect, useId, useRef, useState, type ReactNode } from "react";
import { Check, ImagePlus, Loader2, RotateCcw, X } from "lucide-react";
import { useTheme, type Wallpaper } from "@/contexts/ThemeContext";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { Button } from "@/components/ui/button";
import { GRADIENTS, WALLPAPER_COLORS, prepareWallpaper, wallpaperUrl } from "@/lib/appearance";
import { PackedEmojiText } from "@/components/emoji/PackedEmoji";
import { ChatWallpaper, DoodlePattern } from "./ChatWallpaper";
import { CHAT_ACCENTS, getChatAccent, setChatAccent, type ChatAccent } from "@/lib/chat-appearance";

const same = (a?: Wallpaper, b?: Wallpaper) => !!a && !!b && a.kind === b.kind && (a.value || "") === (b.value || "");

/** Choose the wallpaper for all chats, or (with chatId) override it for one chat. */
export function WallpaperPicker({ chatId, signedIn = true }: { chatId?: string; signedIn?: boolean }) {
  const { appearance, updateAppearance, refreshAppearance } = useTheme();
  const { fetch } = useAxios<string[]>();
  const { toast } = useToast();
  const file = useRef<HTMLInputElement>(null);
  const paletteId = useId();
  const [images, setImages] = useState<string[]>([]);
  const [uploading, setUploading] = useState(false);
  const override = chatId ? appearance.chatWallpapers?.[chatId] : undefined;
  const current = override ?? appearance.wallpaper;
  const [chatAccent, setLocalChatAccent] = useState<ChatAccent | null>(() => getChatAccent(chatId));

  useEffect(() => {
    setLocalChatAccent(getChatAccent(chatId));
  }, [chatId]);

  const chooseChatAccent = (accent: ChatAccent | null) => {
    if (!chatId) return;
    setChatAccent(chatId, accent);
    setLocalChatAccent(accent);
    window.dispatchEvent(new CustomEvent("bliss:chat-accent", { detail: { chatId, accent } }));
  };

  useEffect(() => {
    if (!signedIn) return;
    void fetch("/appearance/wallpapers").then(r => { if (r.status === 200 && Array.isArray(r.data)) setImages(r.data); });
  }, [fetch, signedIn]);

  const choose = (w: Wallpaper) => {
    if (!chatId) updateAppearance({ wallpaper: w });
    else updateAppearance({ chatWallpapers: { ...appearance.chatWallpapers, [chatId]: w } });
  };
  const pick = (kind: Wallpaper["kind"], value?: string) => choose({ kind, value, dim: current.dim });
  const useDefault = () => {
    if (!chatId) return;
    const next = { ...appearance.chatWallpapers };
    delete next[chatId];
    updateAppearance({ chatWallpapers: next });
  };

  const upload = async (picked: File) => {
    setUploading(true);
    try {
      const blob = await prepareWallpaper(picked);
      const r = await fetch("/appearance/wallpapers", { method: "POST", data: blob, headers: { "Content-Type": "image/jpeg" }, timeout: 60000 });
      const id = (r.data as unknown as { id?: string })?.id;
      if (r.status === 201 && id) { setImages(list => [...list, id]); pick("image", id); }
      else toast({ title: "Wallpaper not saved", description: r.status === 409 ? "You can keep up to 6 pictures. Remove one first." : "Try a different picture.", variant: "destructive" });
    } catch (e) {
      toast({ title: "Wallpaper not saved", description: e instanceof Error ? e.message : "Try a different picture.", variant: "destructive" });
    } finally {
      setUploading(false);
    }
  };
  const remove = async (id: string) => {
    const r = await fetch("/appearance/wallpapers/" + encodeURIComponent(id), { method: "DELETE" });
    if (r.status === 200) { setImages(list => list.filter(x => x !== id)); await refreshAppearance(); }
    else toast({ title: "Could not remove the picture", variant: "destructive" });
  };

  const tile = (selected: boolean, label: string, onClick: () => void, content: ReactNode, extra?: ReactNode, key = label) => (
    <div className="relative" key={key}>
      <button type="button" aria-label={label} aria-pressed={selected} onClick={onClick}
        className={`relative block aspect-[4/3] w-full overflow-hidden rounded-lg border ${selected ? "border-[var(--bliss-focus)] ring-1 ring-[var(--bliss-focus)]" : "border-[var(--bliss-control-border)]"} bliss-row-focus`}>
        {content}
        {selected && <span className="absolute right-0.5 top-0.5 grid h-4 w-4 place-items-center rounded-full bg-foreground text-background"><Check className="h-3 w-3" /></span>}
      </button>
      {extra}
    </div>
  );

  return (
    <div className="space-y-4">
      <div className="overflow-hidden rounded-xl border border-border" data-chat-accent={chatId && chatAccent ? chatAccent : undefined}>
        <div className="flex items-center gap-2.5 border-b border-border bg-card px-3 py-2.5">
          <span className="grid h-8 w-8 shrink-0 place-items-center rounded-full bg-[var(--bliss-selected)] text-xs font-semibold text-[var(--bliss-selected-text)]">B</span>
          <span className="min-w-0 flex-1 text-sm font-semibold">Live preview</span>
          <span className="text-xs text-muted-foreground">Chat</span>
        </div>
        <div className="relative h-32 overflow-hidden">
          <ChatWallpaper spec={current} />
          <div className="relative flex h-full flex-col justify-center gap-2 p-3">
            <span className="max-w-[85%] self-start rounded-2xl rounded-bl-md border border-border bg-card px-3 py-2 chat-text shadow-sm">How does this look?</span>
            <span className="max-w-[85%] self-end rounded-2xl rounded-br-md bliss-own-bubble px-3 py-2 chat-text shadow-sm"><PackedEmojiText text="Love it! ✨" /></span>
          </div>
        </div>
      </div>
      {chatId && (
        <Button type="button" variant={override ? "outline" : "secondary"} size="sm" onClick={useDefault} disabled={!override}>
          {override ? "Use my default wallpaper" : "Using your default wallpaper"}
        </Button>
      )}
      <div className="grid grid-cols-5 gap-1.5 sm:grid-cols-6">
        {tile(current.kind === "doodle", "Doodle", () => pick("doodle"),
          <span className="absolute inset-0 bg-teal-50 text-teal-900/[0.15] dark:bg-[hsl(194_24%_7%)] dark:text-teal-200/[0.12]"><DoodlePattern /></span>)}
        {tile(current.kind === "none", "No wallpaper", () => pick("none"),
          <span className="absolute inset-0 flex items-end justify-center bg-background pb-1 text-[11px] text-muted-foreground">None</span>)}
        {WALLPAPER_COLORS.map(c => tile(same(current, { kind: "color", value: c, dim: 0 }), `Colour ${c}`, () => pick("color", c),
          <span className="absolute inset-0" style={{ backgroundColor: c }} />))}
        {Object.entries(GRADIENTS).map(([id, css]) => tile(same(current, { kind: "gradient", value: id, dim: 0 }), `Gradient ${id.slice(1)}`, () => pick("gradient", id),
          <span className="absolute inset-0" style={{ backgroundImage: css }} />))}
        {images.map(id => tile(same(current, { kind: "image", value: id, dim: 0 }), "Your picture", () => pick("image", id),
          <img src={wallpaperUrl(id)} alt="" className="absolute inset-0 h-full w-full object-cover" />,
          <button type="button" aria-label="Remove picture" onClick={() => void remove(id)}
            className="absolute -right-1 -top-1 grid h-7 w-7 place-items-center rounded-full bg-foreground text-background shadow focus-visible:outline focus-visible:outline-2"><X className="h-3 w-3" /></button>, id))}
        {signedIn && images.length < 6 && (
          <button type="button" onClick={() => file.current?.click()} disabled={uploading} aria-label="Upload a picture"
            className="grid aspect-[4/3] w-full place-items-center rounded-lg border-2 border-dashed border-[var(--bliss-control-border)] text-muted-foreground hover:bg-muted focus-visible:outline focus-visible:outline-2">
            {uploading ? <Loader2 className="h-5 w-5 animate-spin" /> : <ImagePlus className="h-5 w-5" />}
          </button>
        )}
      </div>
      <input ref={file} type="file" hidden accept="image/png,image/jpeg,image/webp"
        onChange={e => { const f = e.target.files?.[0]; e.target.value = ""; if (f) void upload(f); }} />
      {current.kind !== "none" && (
        <label className="flex flex-wrap items-center gap-2 text-sm">
          <span className="basis-full">Dim in dark mode</span>
          <input type="range" min={0} max={80} step={5} value={current.dim} className="min-w-0 flex-1 accent-emerald-600 bliss-row-focus"
            onChange={e => choose({ ...current, dim: e.target.valueAsNumber })} />
          <span className="w-9 text-right tabular-nums text-muted-foreground">{current.dim}%</span>
        </label>
      )}
      {chatId && (
        <div className="space-y-2 border-t border-border pt-3">
          <div className="flex items-center justify-between gap-2">
            <div>
              <p className="text-sm font-medium">Bubble colour</p>
              <p className="text-xs text-muted-foreground">Saved for this chat on this device.</p>
            </div>
            {chatAccent && (
              <Button type="button" variant="ghost" size="sm" className="h-7 px-2 text-xs" onClick={() => chooseChatAccent(null)}>
                <RotateCcw className="mr-1 h-3 w-3" /> Reset
              </Button>
            )}
          </div>
          <fieldset className="grid grid-cols-3 gap-2 sm:grid-cols-4">
            <legend className="sr-only">Chat bubble colour</legend>
            {[{ id: null, label: "Default" }, ...CHAT_ACCENTS].map(a => {
              const selected = chatAccent === a.id;
              return (
                <label key={a.id ?? "default"} data-state={selected ? "checked" : "unchecked"} data-chat-accent={a.id ?? undefined}
                  className={`bliss-appearance-choice relative flex cursor-pointer flex-col items-center gap-1 rounded-xl border p-2 text-xs ${selected ? "border-[var(--bliss-focus)] ring-1 ring-[var(--bliss-focus)]" : "border-border hover:bg-muted"}`}>
                  <input type="radio" name={paletteId} className="sr-only" checked={selected} onChange={()=>chooseChatAccent(a.id)} aria-label={a.id === null ? "Default, follows app theme" : a.label} value={a.id ?? "default"}/>
                  <span className="grid h-8 w-10 place-items-center rounded-xl rounded-br-sm border border-[var(--bliss-own-border)] bg-[var(--bliss-own-bg)] text-[var(--bliss-own-fg)]" aria-hidden="true">
                    {selected ? <Check className="h-4 w-4" strokeWidth={2.5}/> : <span className="h-1.5 w-5 rounded-full bg-current opacity-30"/>}
                  </span>
                  <span className="max-w-full truncate">{a.label}</span>
                </label>
              );
            })}
          </fieldset>
        </div>
      )}
    </div>
  );
}
