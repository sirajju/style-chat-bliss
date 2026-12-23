import { useContext, useEffect, useState } from "react";
import { AccountIdContext } from "@/auth/Protected";
import { useAxios } from "@/hooks/use-axios";
import { Switch } from "@/components/ui/switch";
import { androidPushStatus, disableNativePush, enableNativePush, nativePushScope, testNativePush } from "@/lib/android-push";

export function NativePushSettings({ onEnabled }: { onEnabled: () => void }) {
  const account = useContext(AccountIdContext);
  const { fetch } = useAxios();
  const [available, setAvailable] = useState(false);
  const [enabled, setEnabled] = useState(false);
  const [localActive, setLocalActive] = useState(false);
  const [pending, setPending] = useState(false);
  const [reason, setReason] = useState("Checking Android notification support…");
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    const refresh = async () => {
      const [native, server] = await Promise.all([androidPushStatus(), fetch("/android/push")]);
      if (!active) return;
      const configured = !!native?.configured && server.status === 200 && server.data?.available === true;
      const local = !!native?.binding && !!account && native.scope === nativePushScope(account);
      setAvailable(configured);
      setLocalActive(local);
      setEnabled(local && !!native?.permitted && server.status === 200 && server.data?.enabled === true && server.data.binding === native?.binding);
      setReason(!native?.configured ? "This APK has no Firebase configuration." :
        server.status !== 200 ? "Cannot check the server’s notification configuration." :
        !server.data?.available ? "The Bliss server has not enabled Android push." :
        !native?.permitted && local ? "Android notification permission is blocked. Check app notification settings." :
        "Receive generic message and incoming-call alerts while Bliss is in the background or closed. Google Firebase delivers the signal; no sender, message content or keys leave Bliss.");
    };
    void refresh();
    window.addEventListener("bliss:android-resume", refresh);
    return () => { active = false; window.removeEventListener("bliss:android-resume", refresh); };
  }, [account, fetch]);

  const change = async (on: boolean) => {
    if (!account || pending) return;
    setPending(true); setError("");
    try {
      if (on) { await enableNativePush(account, fetch); setEnabled(true); setLocalActive(true); onEnabled(); }
      else { await disableNativePush(fetch); setEnabled(false); setLocalActive(false); }
    } catch (err) {
      if (!on) {
        const native = await androidPushStatus();
        const local = !!native?.binding && native.scope === nativePushScope(account);
        setEnabled(local && !!native?.permitted); setLocalActive(local);
      }
      setError(err instanceof Error ? err.message : "Android notification setup failed.");
    } finally { setPending(false); }
  };

  return <div className="space-y-2">
    <div className="flex items-center justify-between gap-3">
      <span className="font-medium">Android background alerts</span>
      <Switch aria-label="Android background alerts" checked={enabled} disabled={pending || (!available && !enabled)}
        onCheckedChange={on => void change(on)} />
    </div>
    <p className="text-sm text-muted-foreground">{reason}</p>
    {enabled && <button type="button" className="text-sm font-medium underline" onClick={() => void testNativePush().catch(() => setError("Check Android notification permissions."))}>Test local notification</button>}
    {!enabled && localActive && <button type="button" disabled={pending} className="block text-sm font-medium underline" onClick={() => void change(false)}>Disable saved registration</button>}
    {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
  </div>;
}
