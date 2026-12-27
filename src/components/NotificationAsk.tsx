import { useEffect, useState } from "react";
import { Bell } from "lucide-react";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { enableWebPush, pushSetupMessage, webPushSupported } from "@/lib/web-push";
import { withPermissionHint } from "@/lib/permission-hint";

const snoozeKey = "bliss.notify-ask.snooze";
const SNOOZE_MS = 3 * 24 * 60 * 60 * 1000;

/** Asks once Bliss opens, like WhatsApp Web: a friendly dialog first, then the browser's own prompt with an arrow. */
export function NotificationAsk({ account, onEnabled }: { account: string | null; onEnabled: (mode: "app" | "desktop") => void }) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (!account || typeof Notification === "undefined" || Notification.permission !== "default") return;
    let snoozed = 0;
    try { snoozed = Number(localStorage.getItem(snoozeKey) || 0); } catch { /* private mode */ }
    if (Date.now() < snoozed) return;
    const timer = window.setTimeout(() => setOpen(Notification.permission === "default"), 1200);
    return () => window.clearTimeout(timer);
  }, [account]);
  const later = () => {
    try { localStorage.setItem(snoozeKey, String(Date.now() + SNOOZE_MS)); } catch { /* private mode */ }
    setOpen(false);
  };
  const turnOn = async () => {
    setBusy(true);
    try {
      if (webPushSupported()) {
        try {
          await enableWebPush(fetch);
          onEnabled("app");
          toast({ title: "Notifications are on", description: "You'll get alerts even when Bliss is closed." });
          setOpen(false);
          return;
        } catch (e) {
          if (Notification.permission !== "granted") throw e;
          // Allowed, but push itself isn't available here: alerts still work while Bliss is open.
          onEnabled("desktop");
          toast({ title: "Notifications are on while Bliss is open", description: pushSetupMessage(e) });
          setOpen(false);
          return;
        }
      }
      if ((await withPermissionHint("notifications", () => Notification.requestPermission())) === "granted") {
        onEnabled("desktop");
        setOpen(false);
      } else later();
    } catch (e) {
      toast({ title: "Notifications are off", description: pushSetupMessage(e) });
      later();
    } finally { setBusy(false); }
  };
  return (
    <Dialog open={open} onOpenChange={next => { if (!next) later(); }}>
      <DialogContent className="max-w-sm text-center">
        <span className="mx-auto grid h-16 w-16 place-items-center rounded-full bg-emerald-500/15 text-emerald-600 dark:text-emerald-400">
          <Bell className="h-8 w-8" aria-hidden="true" />
        </span>
        <DialogTitle className="text-xl">Turn on notifications</DialogTitle>
        <DialogDescription>Get alerts for new messages and calls, even when Bliss is closed. You can change this any time in Settings.</DialogDescription>
        <div className="mt-2 flex flex-col gap-2">
          <Button onClick={turnOn} disabled={busy} className="bg-emerald-600 text-white hover:bg-emerald-700">{busy ? "Turning on…" : "Turn on"}</Button>
          <Button variant="ghost" onClick={later} disabled={busy}>Not now</Button>
        </div>
      </DialogContent>
    </Dialog>
  );
}
