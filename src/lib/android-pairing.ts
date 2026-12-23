// Diagnostic transcript, distinct from message and enrollment signatures.
export interface AndroidPairingChallenge {
  id: string;
  deviceId: string;
  e2eeId: string;
  origin: string;
  challenge: string;
  androidHash: string;
  e2eeHash: string;
  expires: number;
}

export function parseAndroidPairingChallenge(value: unknown, deviceId: string, e2eeId: string, origin: string): AndroidPairingChallenge | null {
  if (!value || typeof value !== "object" || !/^https:\/\/[a-z0-9.\[\]:-]{1,255}$/.test(origin)) return null;
  const r = value as Record<string, unknown>;
  if (r.deviceId !== deviceId || r.e2eeId !== e2eeId || r.origin !== origin
    || !/^ad_[0-9a-f]{20}$/.test(deviceId) || !/^[0-9a-f]{24}$/.test(e2eeId)
    || typeof r.id !== "string" || !/^ab_[0-9a-f]{20}$/.test(r.id)
    || typeof r.challenge !== "string" || !/^[0-9a-f]{64}$/.test(r.challenge)
    || typeof r.androidHash !== "string" || !/^[0-9a-f]{64}$/.test(r.androidHash)
    || typeof r.e2eeHash !== "string" || !/^[0-9a-f]{64}$/.test(r.e2eeHash)
    || typeof r.expires !== "number" || !Number.isSafeInteger(r.expires)) return null;
  // Expiry is enforced server-side; don't rely on the phone's wall clock.
  return {id:r.id,deviceId,e2eeId,origin,challenge:r.challenge,androidHash:r.androidHash,e2eeHash:r.e2eeHash,expires:r.expires};
}

export function androidPairingTranscript(c: AndroidPairingChallenge) {
  return new TextEncoder().encode(["bliss.android.e2ee-pair.v1", c.origin, c.deviceId, c.e2eeId, c.id, c.challenge, c.androidHash, c.e2eeHash].join("|"));
}

export async function androidPairingKeyHash(enc: string, sig: string): Promise<string> {
  const bytes = new TextEncoder().encode(enc+"."+sig);
  const hash = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes));
  return Array.from(hash, b => b.toString(16).padStart(2,"0")).join("");
}
