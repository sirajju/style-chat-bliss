import { useState } from "react";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { detectPlatform } from "@/lib/platform";
import { apiServerOrigin } from "@/lib/api-base";
import { e2ee } from "@/lib/e2ee-client";
import { parseAndroidPairingChallenge, type AndroidPairingChallenge } from "@/lib/android-pairing";

type Device = { id: string; label: string; keyProofVerified: boolean; revoked: boolean; expired?: boolean; expires: number; created: number };
type RetiredCursor = { id: string; created: number };
const keyId = /^ad_[0-9a-f]{20}$/;
const expired = (d: Device) => d.expired ?? d.expires <= Date.now() / 1000;
const retired = (d: Device) => d.revoked || expired(d);
type Bridge = {
  createDeviceProof(input: { challengeId: string; challenge: string; includeCertificateEvidence?: boolean }): Promise<{publicKey: string; signature: string; certificateChain?: string[]}>;
  signPairingProof(input: AndroidPairingChallenge): Promise<{signature: string}>;
  signSessionProof(input: { deviceId: string; challengeId: string; challenge: string }): Promise<{signature: string}>;
  getDeviceProofKeyStatus(input: { deviceIds: string[] }): Promise<{presentDeviceIds: string[]}>;
  removeDeviceProofKey(input: { deviceId: string }): Promise<void>;
};
const bridge = (): Bridge | undefined => detectPlatform() === "android"
  ? (window as unknown as { Capacitor?: { Plugins?: { BlissSecurity?: Bridge } } }).Capacitor?.Plugins?.BlissSecurity
  : undefined;

/** Enrollment is a proof of possession only. Nothing here grants media access. */
export function AndroidDeviceEnrollment() {
  const { fetch } = useAxios();
  const [devices, setDevices] = useState<Device[] | null>(null);
  const [localPresent, setLocalPresent] = useState<Set<string> | null>(null);
  const [retiredView, setRetiredView] = useState(false);
  const [retiredNext, setRetiredNext] = useState<RetiredCursor | null>(null);
  const [olderPage, setOlderPage] = useState(false);
  const [pairingProofAvailable, setPairingProofAvailable] = useState(false);
  const [sessionProofAvailable, setSessionProofAvailable] = useState(false);
  const [busy, setBusy] = useState(false);
  const [status, setStatus] = useState("");
  const refresh = async (showRetired = retiredView, cursor?: RetiredCursor) => {
    const params = new URLSearchParams();
    if (showRetired) params.set("state","retired");
    if (cursor) {
      params.set("beforeCreated",String(cursor.created));
      params.set("beforeId",cursor.id);
    }
    const query = params.toString();
    const r = await fetch("/android/devices" + (query ? "?" + query : ""));
    if (r.status !== 200 || !Array.isArray(r.data?.devices)) throw Error("Could not load Android enrollments.");
    if (showRetired && r.data?.retiredView !== true) throw Error("Update the Bliss server to browse retired enrollments.");
    const list: Device[] = r.data.devices;
    setDevices(list);
    setRetiredView(showRetired);
    setOlderPage(!!cursor);
    setRetiredNext(showRetired && typeof r.data?.retiredNext?.id === "string" && Number.isSafeInteger(r.data?.retiredNext?.created)
      ? r.data.retiredNext as RetiredCursor : null);
    setSessionProofAvailable(r.data?.sessionProofAvailable === true);
    setPairingProofAvailable(r.data?.pairingProofAvailable === true);
    setLocalPresent(null);
    const native = bridge();
    const ids = [...new Set(list.map(d => d.id).filter(id => keyId.test(id)))].slice(0,10);
    if (!native?.getDeviceProofKeyStatus || !ids.length) return;
    try {
      const status = await native.getDeviceProofKeyStatus({deviceIds:ids});
      if (Array.isArray(status?.presentDeviceIds) && status.presentDeviceIds.every(id => ids.includes(id))) {
        setLocalPresent(new Set(status.presentDeviceIds));
      }
    } catch { /* Older clients or inaccessible Keystore: local presence is unknown. */ }
  };
  const run = async (action: () => Promise<void>) => {
    setBusy(true);
    setStatus("");
    try { await action(); }
    catch (err) { setStatus(err instanceof Error ? err.message : "Device enrollment failed."); }
    finally { setBusy(false); }
  };

  const enroll = (withEvidence = false) => run(async () => {
    const native = bridge();
    if (!native?.createDeviceProof) throw Error("Install the latest Android app to enroll this phone.");
    const r = await fetch("/android/challenge", {method: "POST"});
    const challengeId = r.data?.id;
    const challenge = r.data?.challenge;
    if (r.status !== 201 || typeof challengeId !== "string" || !/^ac_[0-9a-f]{20}$/.test(challengeId)
      || typeof challenge !== "string" || !/^[0-9a-f]{64}$/.test(challenge)) {
      throw Error("Could not obtain a fresh enrollment challenge.");
    }
    if (withEvidence && r.data?.certificateEvidenceAvailable !== true) {
      throw Error("Certificate evidence preflight is not enabled on this server.");
    }
    const proof = await native.createDeviceProof({challengeId, challenge, includeCertificateEvidence: withEvidence});
    const chain = proof.certificateChain;
    if (withEvidence && (!Array.isArray(chain) || chain.length < 2 || chain.length > 8
      || !chain.every(value => typeof value === "string" && value.length > 0 && value.length <= 21848)
      || chain.reduce((sum, value) => sum + value.length, 0) > 55 * 1024)) {
      await native.removeDeviceProofKey({deviceId: "ad_" + challengeId.slice(3)}).catch(() => {});
      throw Error("Bounded certificate evidence unavailable. Update the Android app or use key-only enrollment.");
    }
    const result = await fetch("/android/enroll", {method: "POST", data: {
      challengeId, publicKey: proof.publicKey, signature: proof.signature,
      ...(withEvidence ? {certificateChain: chain} : {}),
    }});
    if (result.status !== 201) {
      // A lost response may mean the server saved an untrusted enrollment.
      // Keep that key until the user can refresh/revoke it.
      if (result.status >= 400 && result.status < 500) {
        await native.removeDeviceProofKey({deviceId: "ad_" + challengeId.slice(3)}).catch(() => {});
      }
      if (result.data?.code === "ANDROID_ATTESTATION_PREFLIGHT_FAILED") throw Error("Certificate diagnostic did not pass or was unavailable. Hardware trust remains unverified. You can still enroll with key proof only.");
      throw Error(result.data?.code === "ANDROID_DEVICE_LIMIT" ? "Enrollment limit reached. Revoke an old enrollment first." : "Enrollment could not be confirmed. Refresh before retrying.");
    }
    setStatus(withEvidence && result.data?.evidenceStatus === "policy_preflight_passed_unverified"
      ? "Certificate and policy diagnostic passed. Hardware trust is still unverified."
      : withEvidence && result.data?.evidenceStatus === "received_unverified"
      ? "Certificate evidence received and checked for format and binding. Hardware trust is still unverified."
      : "Key possession verified. Hardware trust is still unverified.");
    await refresh(false);
  });

  const verifySession = (deviceId: string) => run(async () => {
    const native = bridge();
    if (!native?.signSessionProof) throw Error("Install the latest Android app to verify this key.");
    const r = await fetch("/android/session-proof/challenge", {method: "POST", data: {deviceId}});
    const challengeId = r.data?.id;
    const challenge = r.data?.challenge;
    if (r.status === 429) throw Error("Too many verification attempts. Wait two minutes and retry.");
    if (r.status !== 201 || r.data?.deviceId !== deviceId
      || typeof challengeId !== "string" || !/^ap_[0-9a-f]{20}$/.test(challengeId)
      || typeof challenge !== "string" || !/^[0-9a-f]{64}$/.test(challenge)) {
      throw Error("Could not obtain a fresh session proof challenge.");
    }
    const proof = await native.signSessionProof({deviceId, challengeId, challenge});
    if (typeof proof?.signature !== "string" || !proof.signature || proof.signature.length > 256) {
      throw Error("No valid session proof signature was returned.");
    }
    const result = await fetch("/android/session-proof/verify", {method: "POST", data: {
      deviceId, challengeId, signature: proof.signature,
    }});
    if (result.status !== 200 || result.data?.deviceId !== deviceId || result.data?.sessionKeyProofVerified !== true) {
      throw Error("Session key verification failed or expired. Try again with a fresh challenge.");
    }
    setStatus("Key possession confirmed for this login session. Hardware trust and protected media remain unverified.");
  });

  const verifyPairing = (deviceId: string) => run(async () => {
    const native = bridge();
    if (!native?.signPairingProof) throw Error("Install the latest Android app to check key pairing.");
    const owner = e2ee.currentUser();
    const e2eeId = await e2ee.currentDeviceId();
    const origin = apiServerOrigin();
    if (!owner || !e2eeId || !origin.startsWith("https://")) throw Error("An active encryption identity and HTTPS server are required.");
    const r = await fetch("/android/pairing/challenge", {method:"POST", data:{deviceId,e2eeId,origin}});
    if (r.status === 429) throw Error("Too many pairing attempts. Wait two minutes and retry.");
    const challenge = r.status === 201 ? parseAndroidPairingChallenge(r.data,deviceId,e2eeId,origin) : null;
    if (!challenge || e2ee.currentUser() !== owner) throw Error("Could not obtain a matching pairing challenge.");
    const e2eeSignature = await e2ee.signAndroidPairing(challenge);
    const nativeResult = await native.signPairingProof(challenge);
    if (e2ee.currentUser() !== owner || typeof nativeResult?.signature !== "string" ||
        !nativeResult.signature || nativeResult.signature.length > 256) throw Error("Pairing proof unavailable or account changed.");
    const result = await fetch("/android/pairing/verify", {method:"POST",data:{
      challengeId:challenge.id,deviceId,e2eeId,androidSignature:nativeResult.signature,e2eeSignature,
    }});
    if (result.status !== 200 || result.data?.deviceId !== deviceId || result.data?.e2eeId !== e2eeId || result.data?.pairingProofVerified !== true) {
      throw Error("Key pairing diagnostic failed or expired.");
    }
    setStatus("Both signing keys matched for this challenge. No trusted link or protected media access was granted.");
  });

  const revoke = (id: string) => {
    if (!window.confirm("Revoke this Android enrollment? This stops enrollment proofs but does not sign out the device, unlink its encryption identity, or delete chat history.")) return;
    return run(async () => {
      const r = await fetch("/android/devices/" + encodeURIComponent(id), {method: "DELETE"});
      if (r.status !== 200) throw Error("Could not confirm revocation. Refresh enrollments before retrying.");
      setDevices(list => list?.map(d => d.id === id ? {...d, revoked:true} : d) ?? null);
      let message = "Enrollment revoked on the server.";
      const native = bridge();
      if (native && keyId.test(id)) {
        try {
          await native.removeDeviceProofKey({deviceId:id});
          setLocalPresent(present => present ? new Set([...present].filter(value => value !== id)) : null);
        } catch { message += " Local key removal was unavailable; refresh and try cleanup again."; }
      }
      try { await refresh(); }
      catch { message += " Could not refresh the list."; }
      setStatus(message);
    });
  };

  const removeRetiredKey = (id: string) => {
    if (!window.confirm("Remove only this retired Android enrollment key from this phone? Your chats and encryption keys are unaffected.")) return;
    return run(async () => {
      const native = bridge();
      if (!native?.removeDeviceProofKey || !keyId.test(id)) throw Error("Local enrollment key cleanup is unavailable.");
      const r = await fetch("/android/devices/" + encodeURIComponent(id));
      if (r.status !== 200 || r.data?.id !== id || r.data?.retired !== true) throw Error("The server could not confirm this enrollment is retired. No local key was removed.");
      await native.removeDeviceProofKey({deviceId:id});
      setLocalPresent(present => present ? new Set([...present].filter(value => value !== id)) : null);
      setStatus("Retired enrollment key removed from this phone.");
    });
  };
  return (
    <section className="space-y-2 border-t border-border pt-3">
      <h4 className="text-sm font-semibold">Android device enrollment</h4>
      <p className="text-xs text-muted-foreground">Verify possession of a device key. Hardware trust and protected media access are not enabled.</p>
      <div className="flex flex-wrap gap-2">
        {detectPlatform() === "android" && <>
          <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void enroll()}>Enroll this phone</Button>
          <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void enroll(true)}>Enroll with certificate evidence</Button>
        </>}
        <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void run(() => refresh())}>Refresh enrollments</Button>
        <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void run(() => refresh(!retiredView))}>{retiredView ? "Current enrollments" : "Retired enrollments"}</Button>
      </div>
      {detectPlatform() === "android" && <p className="text-xs text-muted-foreground">Optional certificate evidence sends the new key’s public certificate chain, which may include device metadata, to your selected Bliss server for temporary format and binding checks (and optional server-configured certificate and policy diagnostics). It requires server opt-in and does not grant hardware trust or protected media access.</p>}
      {devices?.length === 0 && <p className="text-xs text-muted-foreground">{retiredView ? "No retired enrollments on this page." : "No enrollments found."}</p>}
      {devices?.map(d => (
        <div key={d.id} className="flex flex-wrap items-center justify-between gap-2 border-t border-border py-2">
          <div className="min-w-0">
            <p className="text-sm font-medium break-words">{d.label}</p>
            <p className="text-xs text-muted-foreground">{d.revoked ? "Revoked" : expired(d) ? "Expired" : d.keyProofVerified ? "Key proof verified · hardware unverified" : "Unverified"} · {d.id.slice(-8)}</p>
            {detectPlatform() === "android" && keyId.test(d.id) && localPresent !== null && <p className="text-xs text-muted-foreground">{localPresent.has(d.id) ? "Enrollment key present on this phone" : "Enrollment key not found on this phone"}</p>}
          </div>
          <div className="flex flex-wrap gap-2">
            {sessionProofAvailable && detectPlatform() === "android" && d.keyProofVerified && !retired(d) && (localPresent === null || localPresent.has(d.id)) && <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void verifySession(d.id)}>Verify on this phone</Button>}
            {pairingProofAvailable && detectPlatform() === "android" && d.keyProofVerified && !retired(d) && (localPresent === null || localPresent.has(d.id)) && <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void verifyPairing(d.id)}>Check encryption key pairing</Button>}
            {!d.revoked && <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void revoke(d.id)}>Revoke enrollment</Button>}
            {retired(d) && localPresent?.has(d.id) && <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void removeRetiredKey(d.id)}>Remove local key</Button>}
          </div>
        </div>
      ))}
      {retiredView && (olderPage || retiredNext) && <div className="flex flex-wrap gap-2">
        {olderPage && <Button type="button" size="sm" variant="ghost" disabled={busy} onClick={() => void run(() => refresh(true))}>Newest retired</Button>}
        {retiredNext && <Button type="button" size="sm" variant="outline" disabled={busy} onClick={() => void run(() => refresh(true,retiredNext))}>Older enrollments</Button>}
      </div>}
      <p role="status" className="text-xs text-muted-foreground">{busy ? "Working…" : status}</p>
    </section>
  );
}
