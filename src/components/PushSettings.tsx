import { useEffect, useState } from "react";
import { useAxios } from "@/hooks/use-axios";
import { Switch } from "./ui/switch";
import { SoundPicker } from "./notifications/SoundPicker";
import { detectPlatform } from "@/lib/platform";
import { NativePushSettings } from "./android/NativePushSettings";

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
    let step = "";
    setPending(true);
    setError("");
    try {
      if (on) {
        if ((await Notification.requestPermission()) !== "granted") {
          setError("Allow notifications in your browser settings.");
          return;
        }
        step = "service";
        await navigator.serviceWorker.register("/bliss-push.js", { updateViaCache: "none" });
        const registration = await navigator.serviceWorker.ready;
        const bytes = Uint8Array.from(
          atob(key.replace(/-/g, "+").replace(/_/g, "/")),
          (c) => c.charCodeAt(0),
        );
        step = "subscribe";
        const options = { userVisibleOnly: true, applicationServerKey: bytes };
        let sub: PushSubscription;
        try {
          sub = await registration.pushManager.subscribe(options);
        } catch {
          // A subscription made earlier with another server key blocks a new one: drop it and try once more.
          await (await registration.pushManager.getSubscription())?.unsubscribe();
          sub = await registration.pushManager.subscribe(options);
        }
        step = "server";
        const { endpoint, keys } = sub.toJSON();
        const r = await fetch("/push", {
          method: "PUT",
          data: { endpoint, keys },
        });
        if (r.status !== 200) throw Error(`HTTP ${r.status}${endpoint ? " · " + new URL(endpoint).hostname : ""}`);
        onEnabled();
      } else {
        if ((await fetch("/push", { method: "DELETE" })).status !== 200)
          throw Error();
        const reg = await navigator.serviceWorker.getRegistration("/");
        await (await reg?.pushManager.getSubscription())?.unsubscribe();
      }
      setEnabled(on);
    } catch (e) {
      const detail = e instanceof Error ? [e.name !== "Error" ? e.name : "", e.message].filter(Boolean).join(": ") : "";
      setError((({
        service: "Push setup failed: the browser could not start Bliss's background worker. Reload the page and try again.",
        subscribe: "Push setup failed: this browser's push service refused. In Brave, turn on \u201cUse Google services for push messaging\u201d in Settings \u203a Privacy; in other browsers, check that notifications aren't blocked for this site.",
        server: "Push setup failed: the server didn't accept this browser's push address.",
      } as Record<string, string>)[step] ?? "Push setup failed. Check browser support and network access.") + (detail ? ` (${detail})` : ""));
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
