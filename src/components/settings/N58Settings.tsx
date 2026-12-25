import { useEffect, useId, useState } from "react";
import { Check } from "lucide-react";
import { CHAT_FONTS, TEXT_SIZES, applyChatText, readChatText, saveChatText, type ChatFont, type TextSize } from "@/lib/chat-text";
import { PHOTO_LIMITS, readPhotoQuality, savePhotoQuality, type PhotoQuality } from "@/lib/photo-quality";
import { useToast } from "@/hooks/use-toast";

function Option({ name, checked, onSelect, title, detail, style }: { name: string; checked: boolean; onSelect: () => void; title: string; detail?: string; style?: React.CSSProperties }) {
  return (
    <label className={`flex cursor-pointer items-center gap-3 rounded-xl border px-3 py-2.5 transition-colors ${checked ? "border-[var(--bliss-focus)] bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]" : "border-border hover:bg-accent"}`}>
      <input type="radio" className="sr-only" name={name} checked={checked} onChange={onSelect} />
      <span className="min-w-0 flex-1">
        <span className="block text-sm font-medium" style={style}>{title}</span>
        {detail && <span className="block text-xs text-muted-foreground">{detail}</span>}
      </span>
      {checked && <Check className="h-4 w-4 shrink-0" aria-hidden="true" />}
    </label>
  );
}

/** Settings › Chats › Text size and Chat font, with a live preview. Device only. */
export function ChatTextSettings() {
  const id = useId();
  const { toast } = useToast();
  const [value, setValue] = useState(readChatText);
  useEffect(() => { applyChatText(value); }, [value]);
  const change = (next: { size?: TextSize; font?: ChatFont }) => {
    const merged = { ...value, ...next };
    setValue(merged);
    if (!saveChatText(next)) toast({ title: "Saved for this session only", description: "This browser blocked local storage." });
  };
  return (
    <div className="space-y-5">
      <div aria-label="Preview" className="space-y-2 rounded-2xl border border-border bg-muted/40 p-3">
        <div className="max-w-[85%] rounded-2xl rounded-bl-md border border-border bg-card px-3 py-2 shadow-sm">
          <p className="chat-quote mb-1 rounded-md border-l-[3px] border-emerald-500 bg-emerald-50 px-2 py-1 dark:bg-emerald-950/30">Are we still on for dinner?</p>
          <p className="chat-text">Yes! See you at 7 🍝</p>
        </div>
        <div className="ml-auto max-w-[85%] rounded-2xl rounded-br-md bliss-own-bubble px-3 py-2 shadow-sm"><p className="chat-text">Perfect, I'll bring dessert.</p></div>
      </div>
      <fieldset className="space-y-2">
        <legend className="mb-1 text-sm font-semibold">Text size</legend>
        {TEXT_SIZES.map(s => <Option key={s.id} name={id + "-size"} checked={value.size === s.id} onSelect={() => change({ size: s.id })} title={s.label} detail={s.id === "default" ? "Recommended" : `${Math.round(s.scale * 100)}%`} />)}
      </fieldset>
      <fieldset className="space-y-2">
        <legend className="mb-1 text-sm font-semibold">Chat font</legend>
        {CHAT_FONTS.map(f => <Option key={f.id} name={id + "-font"} checked={value.font === f.id} onSelect={() => change({ font: f.id })} title={f.label} style={{ fontFamily: f.css }} />)}
      </fieldset>
      <p className="text-xs text-muted-foreground">Changes message text, quotes, captions and the message box on this device only. The rest of Bliss keeps its size.</p>
    </div>
  );
}

/** Settings › Storage and data › Photo upload quality. Device only. */
export function PhotoQualitySetting() {
  const id = useId();
  const { toast } = useToast();
  const [quality, setQuality] = useState<PhotoQuality>(readPhotoQuality);
  const choose = (next: PhotoQuality) => {
    setQuality(next);
    if (!savePhotoQuality(next)) toast({ title: "Couldn't save the setting", variant: "destructive" });
  };
  return (
    <div className="space-y-3">
      <fieldset className="space-y-2">
        <legend className="mb-1 text-sm font-semibold">Photo upload quality</legend>
        <Option name={id} checked={quality === "standard"} onSelect={() => choose("standard")} title="Standard" detail={`Faster uploads, smaller files (up to ${PHOTO_LIMITS.standard.maxSide} px)`} />
        <Option name={id} checked={quality === "hd"} onSelect={() => choose("hd")} title="HD" detail={`Sharper photos, larger files (up to ${PHOTO_LIMITS.hd.maxSide} px)`} />
      </fieldset>
      <p className="text-xs text-muted-foreground">You can switch HD on or off for each send in the photo preview. Location data (EXIF) is always removed from photos. GIFs, stickers, transparent pictures and documents are sent as they are.</p>
    </div>
  );
}
