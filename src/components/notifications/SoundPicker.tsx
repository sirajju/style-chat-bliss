import { useState } from "react";
import { RotateCcw, Volume2, VolumeX } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  getChatSound,
  getGlobalSound,
  NOTIFICATION_SOUNDS,
  playNotificationSound,
  setChatSound,
  setGlobalSound,
  type NotificationSoundId,
} from "@/lib/notification-sounds";

/** P2.7 — Device-local notification sound selector (global or per-conversation). */
export function SoundPicker({ chatId, muted = false }: { chatId?: string; muted?: boolean }) {
  const [selected, setSelected] = useState<NotificationSoundId | null>(() =>
    chatId ? getChatSound(chatId) : getGlobalSound(),
  );

  const effective = selected ?? getGlobalSound();

  const choose = (id: NotificationSoundId) => {
    setSelected(id);
    if (chatId) setChatSound(chatId, id);
    else setGlobalSound(id);
    if (id !== "mute") playNotificationSound(id, { isSoundId: true });
  };

  const reset = () => {
    if (!chatId) return;
    setSelected(null);
    setChatSound(chatId, null);
  };

  return (
    <div className="space-y-2.5">
      <div className="flex items-start justify-between gap-2">
        <div>
          <h4 className="text-sm font-medium text-foreground">{chatId ? "Notification sound" : "Default notification sound"}</h4>
          <p className="text-xs text-muted-foreground">
            Saved on this device. {muted ? "This chat is muted." : "Synthesized locally — no external audio files."}
          </p>
        </div>
        {chatId && selected !== null && (
          <Button type="button" variant="ghost" size="sm" onClick={reset} className="min-h-8 shrink-0 px-2 text-xs">
            <RotateCcw className="mr-1 h-3 w-3" /> Default
          </Button>
        )}
      </div>
      <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-3" role="radiogroup" aria-label="Notification sound">
        {NOTIFICATION_SOUNDS.map(s => {
          const active = effective === s.id;
          return (
            <button
              key={s.id}
              type="button"
              role="radio"
              aria-checked={active}
              onClick={() => choose(s.id)}
              className={`bliss-row-focus flex min-h-10 items-center justify-between gap-1.5 rounded-lg border px-2.5 text-xs font-medium transition-colors ${active ? "border-[var(--bliss-focus)] bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]" : "border-border text-muted-foreground hover:bg-muted hover:text-foreground"}`}
            >
              <span className="truncate">{s.label}</span>
              {s.id === "mute" ? <VolumeX className="h-3.5 w-3.5 shrink-0" /> : <Volume2 className="h-3.5 w-3.5 shrink-0" />}
            </button>
          );
        })}
      </div>
    </div>
  );
}
