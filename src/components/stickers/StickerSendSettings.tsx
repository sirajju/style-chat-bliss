import { useState } from "react";
import { Switch } from "@/components/ui/switch";
import { Button } from "@/components/ui/button";
import { useToast } from "@/hooks/use-toast";
import { readConfirmStickers, readStickerUsage, saveConfirmStickers, writeStickerUsage } from "@/lib/sticker-usage";

/** Settings → Chats → Stickers & GIFs. Saved for this account on this device. */
export function StickerSendSettings({ accountId, disabled }: { accountId: string | null; disabled?: boolean }) {
  const { toast } = useToast();
  const [confirm, setConfirm] = useState(() => readConfirmStickers(accountId));
  const [hasUsage, setHasUsage] = useState(() => Object.keys(readStickerUsage(accountId)).length > 0);
  return <div className="space-y-4">
    <div className="flex items-center justify-between gap-4">
      <div className="min-w-0">
        <label htmlFor="confirm-stickers" className="text-base font-medium">Confirm stickers and GIFs before sending</label>
        <p className="text-sm text-muted-foreground">Show a preview with Send and Cancel when you tap a sticker or GIF. Turn off to send on tap.</p>
      </div>
      <Switch id="confirm-stickers" className="bliss-settings-switch shrink-0" checked={confirm} disabled={disabled} onCheckedChange={on => {
        if (saveConfirmStickers(accountId, on)) setConfirm(on);
        else toast({ title: "Preference couldn't be saved", variant: "destructive" });
      }} />
    </div>
    <div className="flex items-center justify-between gap-4 border-t border-border pt-3">
      <div className="min-w-0">
        <p className="text-base font-medium">Recent and most used stickers</p>
        <p className="text-sm text-muted-foreground">Kept only on this device and cleared when you sign out.</p>
      </div>
      <Button type="button" variant="outline" size="sm" className="shrink-0" disabled={disabled || !hasUsage} onClick={() => {
        if (writeStickerUsage(accountId, {})) { setHasUsage(false); toast({ title: "Sticker history cleared" }); }
      }}>Clear</Button>
    </div>
  </div>;
}
