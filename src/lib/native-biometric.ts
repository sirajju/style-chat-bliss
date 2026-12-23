import { API_BASE } from "./api-base.ts";
import { detectPlatform } from "./platform.ts";
import { getAppLockConfig, type AppLockConfig } from "./app-lock.ts";

export type BiometricStatus = { available: boolean; enabled: boolean; reason: string };
type Result = { authenticated: boolean; reason?: string };
type Plugin = {
  status(input: { scope: string }): Promise<BiometricStatus>;
  enroll(input: { scope: string; request: string }): Promise<Result>;
  unlock(input: { scope: string; request: string }): Promise<Result>;
  cancel(input: { request: string }): Promise<void>;
  remove(input: { scope: string }): Promise<void>;
};
type Bridge = { isPluginAvailable?: (name: string) => boolean; Plugins?: { BlissBiometric?: Plugin } };
const bridge = () => (window as unknown as { Capacitor?: Bridge }).Capacitor;
export const nativeBiometricSupported = () => detectPlatform() === "android" && bridge()?.isPluginAvailable?.("BlissBiometric") === true;

async function scope(account: string, config: AppLockConfig): Promise<string> {
  // Bind the local enrollment to the server, account and current PIN generation.
  // Neither the PIN nor its verifier is sent to native code.
  const input = new TextEncoder().encode(JSON.stringify([API_BASE, account, config.salt]));
  return Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", input)), x => x.toString(16).padStart(2, "0")).join("");
}

export const currentPinConfig = (account: string, original: AppLockConfig) => {
  const current = getAppLockConfig(account);
  return current && current.salt === original.salt && current.hash === original.hash && current.iterations === original.iterations ? current : null;
};

export async function biometricStatus(account: string, config: AppLockConfig): Promise<BiometricStatus> {
  const plugin = nativeBiometricSupported() ? bridge()?.Plugins?.BlissBiometric : undefined;
  if (!plugin) return { available: false, enabled: false, reason: "Install an updated Android app to use biometrics." };
  try {
    const result = await plugin.status({ scope: await scope(account, config) });
    return { available: result.available === true, enabled: result.enabled === true, reason: typeof result.reason === "string" ? result.reason : "" };
  } catch { return { available: false, enabled: false, reason: "Could not check biometrics. Use your Bliss PIN." }; }
}

export async function authenticateBiometric(mode: "enroll" | "unlock", account: string, config: AppLockConfig, signal: AbortSignal): Promise<Result> {
  const plugin = nativeBiometricSupported() ? bridge()?.Plugins?.BlissBiometric : undefined;
  if (!plugin) return { authenticated: false, reason: "Biometrics are unavailable." };
  const key = await scope(account, config);
  if (signal.aborted || !currentPinConfig(account, config)) return { authenticated: false };
  const request = crypto.randomUUID();
  const cancel = () => { void plugin.cancel({ request }).catch(() => {}); };
  signal.addEventListener("abort", cancel, { once: true });
  try {
    if (signal.aborted) return { authenticated: false };
    const result = await plugin[mode]({ scope: key, request });
    if (signal.aborted || !currentPinConfig(account, config)) {
      // A completed but obsolete enrollment must not persist.
      if (mode === "enroll" && result.authenticated) await plugin.remove({ scope: key }).catch(() => {});
      return { authenticated: false };
    }
    return { authenticated: result.authenticated === true, reason: result.reason };
  } finally { signal.removeEventListener("abort", cancel); }
}

export async function removeBiometric(account: string, config: AppLockConfig) {
  if (!nativeBiometricSupported()) return;
  await bridge()?.Plugins?.BlissBiometric?.remove({ scope: await scope(account, config) });
}
