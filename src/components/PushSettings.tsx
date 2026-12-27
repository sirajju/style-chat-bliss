import { useEffect, useState } from "react";
import { useAxios } from "@/hooks/use-axios";
import { Switch } from "./ui/switch";
import { SoundPicker } from "./notifications/SoundPicker";
import { detectPlatform } from "@/lib/platform";
import { NativePushSettings } from "./android/NativePushSettings";
import { enableWebPush, pushSetupMessage } from "@/lib/web-push";
import { setPushTurnedOff } from "@/lib/notify-ask";

export function PushSettings({ onEnabled }: { onEnabled: () => void }) {
  if (detectPlatform() === "android") return <div className="space-y-3"><NativePushSettings onEnabled={onEnabled} /><SoundPicker /></div>;
  return <WebPushSettings onEnabled={onEnabled} />;
}

function WebPushSettings({ onEnabled }: { onEnabled: () => void }) {
  const { fetch } = useAxios();
  const [enabled, setEnabled] = useState(false);
  const [key, setKey] = useState("");
  const [pending, setPending] = useState(false);
  const [error, setError] = useState("");
  const supported =
    window.isSecureContext &&
    "serviceWorker" in navigator &&
    "PushManager" in window &&
    "Notification" in window;
  useEffect(() => {
    if (!supported) return;
    void fetch("/push")
      .then(async (r) => {
        if (r.status !== 200) throw Error();
        const registration = await navigator.serviceWorker.getRegistration("/");
        const sub = await registration?.pushManager.getSubscription();
        setEnabled(
          !!sub && r.data.enabled && Notification.permission === "granted",
        );
        setKey(r.data.publicKey);
      })
      .catch(() => setError("Cannot check push settings."));
  }, [fetch, supported]);

  async function change(on: boolean) {
    setPending(true);
    setError("");
    try {
      if (on) {
        setPushTurnedOff(false);
        await enableWebPush(fetch, key);
        onEnabled();
      } else {
        if ((await fetch("/push", { method: "DELETE" })).status !== 200)
          throw Error();
        const reg = await navigator.serviceWorker.getRegistration("/");
        await (await reg?.pushManager.getSubscription())?.unsubscribe();
        setPushTurnedOff(true); // stays off: Bliss won't ask or turn it back on when it opens
      }
      setEnabled(on);
    } catch (e) {
      setError(pushSetupMessage(e));
    } finally {
      setPending(false);
    }
  }
  return (
    <div className="space-y-2">
      <div className="flex items-center justify-between gap-3">
        <span>Web Push</span>
        <Switch
          aria-label="Web Push"
          checked={enabled}
          disabled={!key || pending}
          onCheckedChange={change}
        />
      </div>
      <p className="text-sm text-muted-foreground">
        {supported
          ? "Receive private alerts even with Bliss closed. Replaces browser alerts on this device until sign-out or session expiry. Your browser’s push service delivers them."
          : "Requires a supported browser and trusted HTTPS or localhost."}
      </p>
      {enabled && <button type="button" className="text-sm font-medium underline" onClick={async()=>{
        try {
          const worker=await navigator.serviceWorker.ready;
          await worker.showNotification("Bliss",{body:"Notifications are enabled on this device.",icon:"/bliss-192.png",tag:"bliss-local-test"});
        } catch {setError("Check notification permissions for this site.")}
      }}>Test local notification</button>}
      {error && (
        <p role="alert" className="text-sm text-destructive">
          {error}
        </p>
      )}
      <div className="pt-2">
        <SoundPicker />
      </div>
    </div>
  );
}
