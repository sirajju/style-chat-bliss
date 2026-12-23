/**
 * P3.7 — Signed APK release update verification helpers (shared-source).
 *
 * Security model:
 * - Never performs dynamic remote code loading into the WebView.
 * - Accepts only strict semver versions, HTTPS download URLs, and 64-hex SHA-256
 *   checksums so the native Android updater verifies integrity before handing off
 *   to the OS package installer with explicit user confirmation.
 */

export type AndroidReleaseInfo = {
  available: boolean;
  version?: string;
  url?: string;
  sha256?: string;
  notes?: string;
};

const SEMVER_RE = /^(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?$/;
const SHA256_RE = /^[0-9a-f]{64}$/i;

export function parseSemver(version: string): { major: number; minor: number; patch: number; pre: string } | null {
  const m = SEMVER_RE.exec(version.trim());
  if (!m) return null;
  return { major: Number(m[1]), minor: Number(m[2]), patch: Number(m[3]), pre: m[4] || "" };
}

/** Returns > 0 if a > b, < 0 if a < b, 0 if equal (or null if invalid). */
export function compareSemver(a: string, b: string): number | null {
  const pa = parseSemver(a);
  const pb = parseSemver(b);
  if (!pa || !pb) return null;
  if (pa.major !== pb.major) return pa.major - pb.major;
  if (pa.minor !== pb.minor) return pa.minor - pb.minor;
  if (pa.patch !== pb.patch) return pa.patch - pb.patch;
  if (pa.pre === pb.pre) return 0;
  if (!pa.pre) return 1;
  if (!pb.pre) return -1;
  return pa.pre.localeCompare(pb.pre);
}

export function isValidReleasePayload(raw: unknown): { ok: boolean; value?: Required<AndroidReleaseInfo>; error?: string } {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
    return { ok: false, error: "Invalid release response." };
  }
  const r = raw as Partial<AndroidReleaseInfo>;
  if (!r.available) return { ok: false, error: "No Android release configured." };
  if (typeof r.version !== "string" || !parseSemver(r.version)) {
    return { ok: false, error: "Invalid release version." };
  }
  if (typeof r.url !== "string") {
    return { ok: false, error: "Missing release download URL." };
  }
  let parsedUrl: URL;
  try {
    parsedUrl = new URL(r.url);
  } catch {
    return { ok: false, error: "Invalid release download URL." };
  }
  if (parsedUrl.protocol !== "https:" || parsedUrl.username || parsedUrl.password) {
    return { ok: false, error: "Release download must use HTTPS without credentials." };
  }
  if (typeof r.sha256 !== "string" || !SHA256_RE.test(r.sha256.trim())) {
    return { ok: false, error: "Invalid release SHA-256 checksum." };
  }
  return {
    ok: true,
    value: {
      available: true,
      version: r.version.trim(),
      url: parsedUrl.toString(),
      sha256: r.sha256.trim().toLowerCase(),
      notes: typeof r.notes === "string" ? r.notes.slice(0, 1000) : "",
    },
  };
}

export function isUpdateAvailable(currentVersion: string, release: AndroidReleaseInfo): boolean {
  const checked = isValidReleasePayload(release);
  if (!checked.ok || !checked.value) return false;
  const cmp = compareSemver(checked.value.version, currentVersion);
  return cmp !== null && cmp > 0;
}
