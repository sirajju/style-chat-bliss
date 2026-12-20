import { useEffect, useId, useState } from "react";
import { Volume2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  getChatSound, getGlobalSound, isNotificationSound, NOTIFICATION_SOUNDS,
  playNotificationSound, setChatSound, setGlobalSound, type NotificationSoundId,
} from "@/lib/notification-sounds";

/** Compact device-local sound control; option count does not increase page height. */
export function SoundPicker({ chatId, muted = false }: { chatId?: string; muted?: boolean }) {
  const id = useId();
  const [selected, setSelected] = useState<NotificationSoundId | null>(() =>
    chatId ? getChatSound(chatId) : getGlobalSound(),
  );
  useEffect(() => { setSelected(chatId ? getChatSound(chatId) : getGlobalSound()); }, [chatId]);
  const effective = selected ?? getGlobalSound();
  const defaultName = NOTIFICATION_SOUNDS.find(sound => sound.id === getGlobalSound())?.label;
  const choose = (value: string) => {
    if (chatId && value === "inherit") {
      setSelected(null);
      setChatSound(chatId, null);
      return;
    }
    if (!isNotificationSound(value)) return;
    setSelected(value);
    if (chatId) setChatSound(chatId, value);
    else setGlobalSound(value);
    if (value !== "mute") playNotificationSound(value, { isSoundId: true });
  };
  return (
    <div className="space-y-2">
      <label htmlFor={id} className="block text-sm font-medium text-foreground">{chatId ? "Notification sound" : "Default notification sound"}</label>
      <div className="flex min-w-0 items-center gap-2">
        <select id={id} value={selected ?? (chatId ? "inherit" : effective)} onChange={event => choose(event.target.value)}
          className="min-h-11 min-w-0 flex-1 rounded-xl border border-input bg-background px-3 text-sm text-foreground focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring">
          {chatId && <option value="inherit">Use default ({defaultName})</option>}
          {NOTIFICATION_SOUNDS.map(sound => <option key={sound.id} value={sound.id}>{sound.label}</option>)}
        </select>
        <Button type="button" variant="outline" size="icon" className="h-11 w-11 shrink-0" aria-label="Preview selected sound" title="Preview sound" disabled={effective === "mute"}
          onClick={() => playNotificationSound(effective, { isSoundId: true })}><Volume2 className="h-5 w-5" /></Button>
      </div>
      <p className="text-xs text-muted-foreground">Saved on this device.{muted ? " This chat is muted." : ""}</p>
    </div>
  );
}
