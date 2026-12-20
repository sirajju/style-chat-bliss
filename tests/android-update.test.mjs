import { test } from "node:test";
import assert from "node:assert/strict";
import { compareSemver, isUpdateAvailable, isValidReleasePayload } from "../src/lib/android-update.ts";

const GOOD_SHA = "a".repeat(64);
const GOOD_URL = "https://github.com/sirajju/style-chat-bliss/releases/download/v1.2.0/bliss.apk";

test("P3.7 compares semantic versions accurately", () => {
  assert.ok((compareSemver("1.2.0", "1.1.9") ?? 0) > 0);
  assert.ok((compareSemver("1.2.0", "1.2.0-beta.1") ?? 0) > 0);
  assert.equal(compareSemver("2.0.0", "2.0.0"), 0);
  assert.ok((compareSemver("1.0.0", "1.0.1") ?? 0) < 0);
  assert.equal(compareSemver("bad", "1.0.0"), null);
});

test("P3.7 validates signed APK release payloads and rejects insecure URLs or bad checksums", () => {
  const ok = isValidReleasePayload({ available: true, version: "1.2.0", url: GOOD_URL, sha256: GOOD_SHA, notes: "Bug fixes" });
  assert.equal(ok.ok, true);
  assert.equal(isUpdateAvailable("1.1.0", { available: true, version: "1.2.0", url: GOOD_URL, sha256: GOOD_SHA }), true);
  assert.equal(isUpdateAvailable("1.2.0", { available: true, version: "1.2.0", url: GOOD_URL, sha256: GOOD_SHA }), false);

  assert.equal(isValidReleasePayload({ available: false }).ok, false);
  assert.equal(isValidReleasePayload({ available: true, version: "1.2.0", url: "http://example.com/a.apk", sha256: GOOD_SHA }).ok, false);
  assert.equal(isValidReleasePayload({ available: true, version: "1.2.0", url: "https://u:p@example.com/a.apk", sha256: GOOD_SHA }).ok, false);
  assert.equal(isValidReleasePayload({ available: true, version: "1.2.0", url: GOOD_URL, sha256: "short" }).ok, false);
});
