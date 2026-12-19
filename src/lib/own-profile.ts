/** The authenticated /profile GET and PUT both return these six strings. */
export type OwnProfile = {
  avatar: string;
  name: string;
  email: string;
  about: string;
  phone: string;
  location: string;
};

export function parseOwnProfile(value: unknown): OwnProfile | null {
  if (!value || typeof value !== "object") return null;
  const p = value as Record<string, unknown>;
  const { avatar, name, email, about, phone, location } = p;
  if (typeof avatar !== "string" || typeof name !== "string" || !name.trim() ||
      typeof email !== "string" || !email.trim() || typeof about !== "string" ||
      typeof phone !== "string" || typeof location !== "string") return null;
  return { avatar, name, email, about, phone, location };
}

export type ProfileLoadState =
  | { phase: "loading" | "retrying" | "error" }
  | { phase: "ready"; profile: OwnProfile };

export const initialProfileLoad: ProfileLoadState = { phase: "loading" };

type Response = { status: number; data?: unknown };

/**
 * One controller per mounted, authenticated account/panel. Never cache profile
 * data across routes or accounts. Ignore even a response that arrives after abort.
 */
export function createProfileLoader(
  request: (signal: AbortSignal) => Promise<Response>,
  publish: (state: ProfileLoadState) => void,
) {
  let active: AbortController | null = null;
  let disposed = false;
  let phase: ProfileLoadState["phase"] = "loading";
  const load = async (retry = false) => {
    if (disposed || active || (retry && phase !== "error")) return;
    const controller = new AbortController();
    active = controller;
    phase = retry ? "retrying" : "loading";
    publish({ phase });
    let profile: OwnProfile | null = null;
    try {
      const result = await request(controller.signal);
      if (result.status === 200) profile = parseOwnProfile(result.data);
    } catch {
      // Network errors and bad responses are not an empty profile.
    }
    if (disposed || controller.signal.aborted || active !== controller) return;
    active = null;
    phase = profile ? "ready" : "error";
    publish(profile ? { phase: "ready", profile } : { phase: "error" });
  };
  return {
    load: () => load(),
    retry: () => load(true),
    dispose: () => { disposed = true; active?.abort(); active = null; },
  };
}
