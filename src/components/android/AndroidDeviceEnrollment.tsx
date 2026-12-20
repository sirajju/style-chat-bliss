import { useState } from "react";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { detectPlatform } from "@/lib/platform";

type Device = { id: string; label: string; keyProofVerified: boolean; revoked: boolean; expires: number };
type Bridge = {
  createDeviceProof(input: { challengeId: string; challenge: string }): Promise<{publicKey: string; signature: string}>;
  removeDeviceProofKey(input: { deviceId: string }): Promise<void>;
};
const bridge = (): Bridge | undefined => detectPlatform() === "android"
  ? (window as unknown as { Capacitor?: { Plugins?: { BlissSecurity?: Bridge } } }).Capacitor?.Plugins?.BlissSecurity
  : undefined;

/** Enrollment is a proof of possession only. Nothing here grants media access. */
export function AndroidDeviceEnrollment() {
  const { fetch } = useAxios();
  const [devices, setDevices] = useState<Device[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [status, setStatus] = useState("");
  const refresh = async () => {
    const r = await fetch("/android/devices");
    if (r.status !== 200 || !Array.isArray(r.data?.devices)) throw Error("Could not load Android enrollments.");
    setDevices(r.data.devices);
  };
  const run = async (action: () => Promise<void>) => {
    setBusy(true);
    setStatus("");
    try { await action(); }
    catch (err) { setStatus(err instanceof Error ? err.message : "Device enrollment failed."); }
    finally { setBusy(false); }
  };

  const enroll = () => run(async () => {
    const native = bridge();
    if (!native?.createDeviceProof) throw Error("Install the latest Android app to enroll this phone.");
    const r = await fetch("/android/challenge", {method: "POST"});
    const challengeId = r.data?.id;
    const challenge = r.data?.challenge;
    if (r.status !== 201 || typeof challengeId !== "string" || !/^ac_[0-9a-f]{20}$/.test(challengeId)
      || typeof challenge !== "string" || !/^[0-9a-f]{64}$/.test(challenge)) {
      throw Error("Could not obtain a fresh enrollment challenge.");
    }
    const proof = await native.createDeviceProof({challengeId, challenge});
    const result = await fetch("/android/enroll", {method: "POST", data: {challengeId, publicKey: proof.publicKey, signature: proof.signature}});
    if (result.status !== 201) {
      // A lost response may mean the server saved an untrusted enrollment.
      // Keep that key until the user can refresh/revoke it.
      if (result.status >= 400 && result.status < 500) {
        await native.removeDeviceProofKey({deviceId: "ad_" + challengeId.slice(3)}).catch(() => {});
      }
      throw Error(result.data?.code === "ANDROID_DEVICE_LIMIT" ? "Enrollment limit reached. Revoke an old enrollment first." : "Enrollment could not be confirmed. Refresh before retrying.");
    }
    setStatus("Key possession verified. Hardware trust is still unverified.");
    await refresh();
  });

  const revoke = (id: string) => run(async () => {
    const r = await fetch("/android/devices/" + encodeURIComponent(id), {method: "DELETE"});
    if (r.status !== 200) throw Error("Could not revoke this enrollment.");
    setStatus("Enrollment revoked.");
    await refresh();
    try { await bridge()?.removeDeviceProofKey({deviceId: id}); }
    catch { setStatus("Enrollment revoked on the server. Local key removal was unavailable."); }
  });
  return (
    <section className="space-y-2 border-t border-border pt-3">
      <h4 className="text-sm font-semibold">Android device enrollment</h4>
      <p className="text-xs text-muted-foreground">Verify possession of a device key. Hardware trust and protected media access are not enabled.</p>
      <div className="flex flex-wrap gap-2">
        {detectPlatform() === "android" && <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void enroll()}>Enroll this phone</Button>}
        <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void run(refresh)}>Refresh enrollments</Button>
      </div>
      {devices?.length === 0 && <p className="text-xs text-muted-foreground">No enrollments found.</p>}
      {devices?.map(d => (
        <div key={d.id} className="flex flex-wrap items-center justify-between gap-2 border-t border-border py-2">
          <div className="min-w-0">
            <p className="text-sm font-medium break-words">{d.label}</p>
            <p className="text-xs text-muted-foreground">{d.revoked ? "Revoked" : d.expires <= Date.now() / 1000 ? "Expired" : d.keyProofVerified ? "Key proof verified · hardware unverified" : "Unverified"} · {d.id.slice(-8)}</p>
          </div>
          {!d.revoked && <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void revoke(d.id)}>Revoke enrollment</Button>}
        </div>
      ))}
      <p role="status" className="text-xs text-muted-foreground">{busy ? "Working…" : status}</p>
    </section>
  );
}
