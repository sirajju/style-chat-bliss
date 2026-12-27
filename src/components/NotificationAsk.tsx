import { useEffect, useRef, useState } from "react";
import { Bell, BellOff } from "lucide-react";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { enableWebPush, ensureWebPush, pushSetupMessage, webPushSupported } from "@/lib/web-push";
import { withPermissionHint } from "@/lib/permission-hint";
import { notifyStep, openedAgain, pushTurnedOff, setPushTurnedOff } from "@/lib/notify-ask";

/**
 * Notifications are on by default, like WhatsApp: each time Bliss opens (a page load, or coming back after a while)
 * it asks until the browser allows them, then turns Web Push on by itself. "Not now" only lasts until the next open;
 * switching Web Push off in Settings stops both.
 */
export function NotificationAsk({ account, onEnabled }: { account: string | null; onEnabled: (mode: "app" | "desktop") => void }) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [open, setOpen] = useState<"ask" | "blocked" | null>(null);
  const [busy, setBusy] = useState(false);
  const dismissed = useRef(false);
  const subscribing = useRef(false);
  const enabled = useRef(onEnabled);
  enabled.current = onEnabled;

  useEffect(() => {
    if (!account) return;
    const check = () => {
      const step = notifyStep({
        permission: typeof Notification === "undefined" ? null : Notification.permission,
        turnedOff: pushTurnedOff(),
        dismissed: dismissed.current,
      });
      if (step === "ask" || step === "blocked") { setOpen(step); return; }
      setOpen(null);
      if (step !== "subscribe" || subscribing.current) return;
      subscribing.current = true;
      // Allowed already (earlier, or from the site settings): push needs no prompt, so just turn it on.
      void ensureWebPush(fetch)
        .then(result => { if (result === "new") enabled.current("app"); })
        .catch(() => { /* push unavailable here: browser alerts while Bliss is open still work */ })
        .finally(() => { subscribing.current = false; });
    };
    const timer = window.setTimeout(check, 1200);
    let hiddenAt = 0;
    const visibility = () => {
      if (document.hidden) { hiddenAt = Date.now(); return; }
      if (openedAgain(hiddenAt, Date.now())) dismissed.current = false;
      hiddenAt = 0;
      check();
    };
    document.addEventListener("visibilitychange", visibility);
    return () => { window.clearTimeout(timer); document.removeEventListener("visibilitychange", visibility); };
  }, [account, fetch]);

  const later = () => { dismissed.current = true; setOpen(null); };
  const turnOn = async () => {
    setBusy(true);
    setPushTurnedOff(false);
    try {
      if (webPushSupported()) {
        try {
          await enableWebPush(fetch);
          onEnabled("app");
          toast({ title: "Notifications are on", description: "You'll get alerts even when Bliss is closed." });
          setOpen(null);
          return;
        } catch (e) {
          if (Notification.permission !== "granted") throw e;
          // Allowed, but push itself isn't available here: alerts still work while Bliss is open.
          onEnabled("desktop");
          toast({ title: "Notifications are on while Bliss is open", description: pushSetupMessage(e) });
          setOpen(null);
          return;
        }
      }
      if ((await withPermissionHint("notifications", () => Notification.requestPermission())) === "granted") {
        onEnabled("desktop");
        setOpen(null);
      } else later();
    } catch (e) {
      if (Notification.permission === "denied") { setOpen("blocked"); return; }
      toast({ title: "Notifications are off", description: pushSetupMessage(e) });
      later();
    } finally { setBusy(false); }
  };
  const blocked = open === "blocked";
  return (
    <Dialog open={open !== null} onOpenChange={next => { if (!next) later(); }}>
      <DialogContent className="max-w-sm text-center">
        <span className="mx-auto grid h-16 w-16 place-items-center rounded-full bg-emerald-500/15 text-emerald-600 dark:text-emerald-400">
          {blocked ? <BellOff className="h-8 w-8" aria-hidden="true" /> : <Bell className="h-8 w-8" aria-hidden="true" />}
        </span>
        <DialogTitle className="text-xl">{blocked ? "Notifications are blocked" : "Turn on notifications"}</DialogTitle>
        <DialogDescription>
          {blocked
            ? "This browser blocks notifications from Bliss, so you'll miss messages and calls while it's closed. Click the lock icon next to the address, allow Notifications, then reload."
            : "Get alerts for new messages and calls, even when Bliss is closed. You can change this any time in Settings."}
        </DialogDescription>
        <div className="mt-2 flex flex-col gap-2">
          {blocked
            ? <Button onClick={() => window.location.reload()} className="bg-emerald-600 text-white hover:bg-emerald-700">I've allowed them, reload</Button>
            : <Button onClick={turnOn} disabled={busy} className="bg-emerald-600 text-white hover:bg-emerald-700">{busy ? "Turning on…" : "Turn on"}</Button>}
          <Button variant="ghost" onClick={later} disabled={busy}>Not now</Button>
        </div>
      </DialogContent>
    </Dialog>
  );
}
