import { detectPlatform } from "./platform.ts";

export interface PasskeyRecord {
  id: string;
  label: string;
  created: number;
  lastUsed: number;
}

export interface PasskeySupport {
  supported: boolean;
  mode: "android" | "web" | "none";
  reason: string;
}

export interface PasskeyResult {
  ok: boolean;
  cancelled?: boolean;
  noCredential?: boolean;
  error?: string;
}

interface NativePasskeyResponse {
  responseJson?: string;
  cancelled?: boolean;
  noCredential?: boolean;
  message?: string;
}

interface NativePasskeyPlugin {
  isAvailable(): Promise<{ available: boolean; reason?: string }>;
  createPasskey(input: { requestJson: string }): Promise<NativePasskeyResponse>;
  getPasskey(input: { requestJson: string }): Promise<NativePasskeyResponse>;
}

interface CapacitorBridge {
  isPluginAvailable?: (name: string) => boolean;
  Plugins?: { BlissPasskey?: NativePasskeyPlugin };
}

export type PasskeyFetch = (
  url: string,
  config?: { method?: string; data?: unknown; withCredentials?: boolean },
) => Promise<{ status: number; data: any }>;

function bridge(): CapacitorBridge | undefined {
  if (typeof window === "undefined") return undefined;
  return (window as unknown as { Capacitor?: CapacitorBridge }).Capacitor;
}

function nativePlugin(): NativePasskeyPlugin | undefined {
  if (detectPlatform() !== "android") return undefined;
  const cap = bridge();
  return cap?.isPluginAvailable?.("BlissPasskey") === true
    ? cap.Plugins?.BlissPasskey
    : undefined;
}

const HINT_PREFIX = "bliss.passkey.hint:";

export function passkeyHintKey(origin: string): string {
  return HINT_PREFIX + (origin || "default").toLowerCase().replace(/\/+$/, "");
}

export function hasRegisteredPasskeyHint(origin: string): boolean {
  try {
    return typeof localStorage !== "undefined" && localStorage.getItem(passkeyHintKey(origin)) === "1";
  } catch {
    return false;
  }
}

export function setRegisteredPasskeyHint(origin: string, registered: boolean): void {
  try {
    if (typeof localStorage === "undefined") return;
    const key = passkeyHintKey(origin);
    if (registered) localStorage.setItem(key, "1");
    else localStorage.removeItem(key);
  } catch {
    // Storage may be unavailable in private browsing modes.
  }
}

export function bytesToBase64Url(input: ArrayBuffer | Uint8Array): string {
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input);
  let binary = "";
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function base64UrlToBytes(value: string): Uint8Array {
  const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
  const padLen = (4 - (normalized.length % 4)) % 4;
  const binary = atob(normalized + "=".repeat(padLen));
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) out[i] = binary.charCodeAt(i);
  return out;
}

export function isWebPasskeyAvailable(): boolean {
  return (
    typeof window !== "undefined" &&
    window.isSecureContext &&
    typeof window.PublicKeyCredential !== "undefined" &&
    typeof navigator !== "undefined" &&
    typeof navigator.credentials?.create === "function" &&
    typeof navigator.credentials?.get === "function"
  );
}

export async function checkPasskeySupport(): Promise<PasskeySupport> {
  const plugin = nativePlugin();
  if (detectPlatform() === "android") {
    if (!plugin) {
      return {
        supported: false,
        mode: "none",
        reason: "Install the updated Bliss Android app to use native passkeys.",
      };
    }
    try {
      const res = await plugin.isAvailable();
      return res.available
        ? { supported: true, mode: "android", reason: "" }
        : {
            supported: false,
            mode: "none",
            reason: res.reason || "Android Credential Manager passkeys are unavailable on this device.",
          };
    } catch {
      return {
        supported: false,
        mode: "none",
        reason: "Could not check Android passkey support on this device.",
      };
    }
  }
  if (isWebPasskeyAvailable()) {
    return { supported: true, mode: "web", reason: "" };
  }
  return {
    supported: false,
    mode: "none",
    reason: "Passkeys require a supported browser on HTTPS or localhost.",
  };
}

function passkeyErrorMessage(code: string | undefined, fallback: string): string {
  switch (code) {
    case "PASSKEY_NOT_CONFIGURED":
      return "Passkeys are not configured on this server (set BLISS_ORIGIN to an HTTPS domain).";
    case "PASSKEY_IP_NOT_ALLOWED":
      return "Passkeys require an HTTPS domain name (not an IP address). Connect via your HTTPS domain or set BLISS_PASSKEY_RP_ID on the server.";
    case "PASSKEY_LIMIT_REACHED":
      return "You can save up to 10 passkeys on your account.";
    case "PASSKEY_ALREADY_EXISTS":
      return "This passkey is already saved on your account.";
    case "PASSKEY_NOT_RECOGNIZED":
      return "This passkey is not linked to an account on this server.";
    case "PASSKEY_REPLAY_DETECTED":
      return "This passkey could not be verified. Sign in with your password instead.";
    case "INVALID_CHALLENGE":
      return "The passkey request expired. Please try again.";
    case "INVALID_ORIGIN_OR_CHALLENGE":
    case "INVALID_ATTESTATION":
      return "Passkey verification failed. On Android, verify the server hosts /.well-known/assetlinks.json.";
    case "INVALID_ASSERTION":
      return "Could not verify the passkey signature.";
    default:
      return code ? `${fallback} (${code})` : fallback;
  }
}

function isAbortOrCancel(err: unknown): boolean {
  if (!err || typeof err !== "object") return false;
  const name = (err as { name?: string }).name;
  return name === "AbortError" || name === "NotAllowedError";
}

export async function registerPasskey(
  label: string,
  apiFetch: PasskeyFetch,
  origin: string,
): Promise<PasskeyResult> {
  const support = await checkPasskeySupport();
  if (!support.supported) return { ok: false, error: support.reason };

  const optRes = await apiFetch("/auth/passkey/register/options", {
    method: "POST",
    data: {},
    withCredentials: true,
  });
  if (optRes.status !== 200 || !optRes.data?.challengeId || !optRes.data?.publicKey) {
    return {
      ok: false,
      error: passkeyErrorMessage(optRes.data?.code, "Could not start passkey setup."),
    };
  }

  const { challengeId, publicKey } = optRes.data;
  let credentialPayload: Record<string, unknown>;

  if (support.mode === "android") {
    const plugin = nativePlugin()!;
    try {
      const native = await plugin.createPasskey({ requestJson: JSON.stringify(publicKey) });
      if (native.cancelled) return { ok: false, cancelled: true };
      if (!native.responseJson) {
        return { ok: false, error: native.message || "Could not create a passkey on this device." };
      }
      credentialPayload = JSON.parse(native.responseJson) as Record<string, unknown>;
    } catch (err) {
      const message = err instanceof Error ? err.message : "Could not create a passkey on this device.";
      return { ok: false, error: message };
    }
  } else {
    try {
      const creationOptions: PublicKeyCredentialCreationOptions = {
        challenge: base64UrlToBytes(publicKey.challenge),
        rp: publicKey.rp,
        user: {
          ...publicKey.user,
          id: base64UrlToBytes(publicKey.user.id),
        },
        pubKeyCredParams: publicKey.pubKeyCredParams,
        timeout: publicKey.timeout,
        attestation: publicKey.attestation,
        authenticatorSelection: publicKey.authenticatorSelection,
        excludeCredentials: Array.isArray(publicKey.excludeCredentials)
          ? publicKey.excludeCredentials.map((item: { id: string; type: PublicKeyCredentialType; transports?: AuthenticatorTransport[] }) => ({
              type: item.type,
              id: base64UrlToBytes(item.id),
              ...(item.transports ? { transports: item.transports } : {}),
            }))
          : [],
      };
      const created = (await navigator.credentials.create({
        publicKey: creationOptions,
      })) as PublicKeyCredential | null;
      if (!created) return { ok: false, cancelled: true };
      const resp = created.response as AuthenticatorAttestationResponse;
      credentialPayload = {
        id: created.id,
        rawId: bytesToBase64Url(created.rawId),
        type: created.type,
        response: {
          clientDataJSON: bytesToBase64Url(resp.clientDataJSON),
          attestationObject: bytesToBase64Url(resp.attestationObject),
          transports: typeof resp.getTransports === "function" ? resp.getTransports() : [],
        },
      };
    } catch (err) {
      if (isAbortOrCancel(err)) return { ok: false, cancelled: true };
      return { ok: false, error: "Could not create a passkey in this browser." };
    }
  }

  const rawRegResp = (credentialPayload.response || {}) as Record<string, unknown>;
  const verifyRes = await apiFetch("/auth/passkey/register/verify", {
    method: "POST",
    data: {
      challengeId,
      label: label.trim(),
      id: credentialPayload.id,
      rawId: credentialPayload.rawId,
      type: credentialPayload.type,
      response: {
        clientDataJSON: rawRegResp.clientDataJSON,
        attestationObject: rawRegResp.attestationObject,
        ...(Array.isArray(rawRegResp.transports) ? { transports: rawRegResp.transports } : {}),
      },
    },
    withCredentials: true,
  });

  if (verifyRes.status !== 201) {
    return {
      ok: false,
      error: passkeyErrorMessage(verifyRes.data?.code, "Could not save this passkey."),
    };
  }
  setRegisteredPasskeyHint(origin, true);
  return { ok: true };
}

export async function signInWithPasskey(
  apiFetch: PasskeyFetch,
  origin: string,
): Promise<PasskeyResult> {
  const support = await checkPasskeySupport();
  if (!support.supported) return { ok: false, error: support.reason };

  const optRes = await apiFetch("/auth/passkey/login/options", {
    method: "POST",
    data: {},
    withCredentials: true,
  });
  if (optRes.status !== 200 || !optRes.data?.challengeId || !optRes.data?.publicKey) {
    return {
      ok: false,
      error: passkeyErrorMessage(optRes.data?.code, "Passkey sign-in is unavailable on this server."),
    };
  }

  const { challengeId, publicKey } = optRes.data;
  let assertionPayload: Record<string, unknown>;

  if (support.mode === "android") {
    const plugin = nativePlugin()!;
    try {
      const native = await plugin.getPasskey({ requestJson: JSON.stringify(publicKey) });
      if (native.cancelled) return { ok: false, cancelled: true };
      if (native.noCredential) {
        setRegisteredPasskeyHint(origin, false);
        return { ok: false, noCredential: true, error: native.message || "No passkey found on this device." };
      }
      if (!native.responseJson) {
        return { ok: false, error: native.message || "Could not use a passkey on this device." };
      }
      assertionPayload = JSON.parse(native.responseJson) as Record<string, unknown>;
    } catch (err) {
      const message = err instanceof Error ? err.message : "Could not use a passkey on this device.";
      return { ok: false, error: message };
    }
  } else {
    try {
      const requestOptions: PublicKeyCredentialRequestOptions = {
        challenge: base64UrlToBytes(publicKey.challenge),
        rpId: publicKey.rpId,
        timeout: publicKey.timeout,
        userVerification: publicKey.userVerification,
      };
      const credential = (await navigator.credentials.get({
        publicKey: requestOptions,
      })) as PublicKeyCredential | null;
      if (!credential) return { ok: false, cancelled: true };
      const resp = credential.response as AuthenticatorAssertionResponse;
      assertionPayload = {
        id: credential.id,
        rawId: bytesToBase64Url(credential.rawId),
        type: credential.type,
        response: {
          clientDataJSON: bytesToBase64Url(resp.clientDataJSON),
          authenticatorData: bytesToBase64Url(resp.authenticatorData),
          signature: bytesToBase64Url(resp.signature),
          userHandle: resp.userHandle ? bytesToBase64Url(resp.userHandle) : "",
        },
      };
    } catch (err) {
      if (isAbortOrCancel(err)) return { ok: false, cancelled: true };
      return { ok: false, error: "Could not sign in with a passkey in this browser." };
    }
  }

  const rawAuthResp = (assertionPayload.response || {}) as Record<string, unknown>;
  const verifyRes = await apiFetch("/auth/passkey/login/verify", {
    method: "POST",
    data: {
      challengeId,
      id: assertionPayload.id,
      rawId: assertionPayload.rawId,
      type: assertionPayload.type,
      response: {
        clientDataJSON: rawAuthResp.clientDataJSON,
        authenticatorData: rawAuthResp.authenticatorData,
        signature: rawAuthResp.signature,
        userHandle: typeof rawAuthResp.userHandle === "string" ? rawAuthResp.userHandle : "",
      },
    },
    withCredentials: true,
  });

  if (verifyRes.status !== 200) {
    return {
      ok: false,
      error: passkeyErrorMessage(verifyRes.data?.code, "Could not complete passkey sign-in."),
    };
  }
  setRegisteredPasskeyHint(origin, true);
  return { ok: true };
}
