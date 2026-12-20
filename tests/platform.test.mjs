import { test } from "node:test";
import assert from "node:assert/strict";
import {
  detectPlatform,
  getPlatformCapabilities,
  resolveApiBase,
  validateServerOrigin,
} from "../src/lib/platform.ts";

test("P3.7 validates self-hosted server origins strictly", () => {
  assert.deepEqual(validateServerOrigin("https://192.168.1.230:8090"), { ok: true, origin: "https://192.168.1.230:8090" });
  assert.deepEqual(validateServerOrigin("http://localhost:8080"), { ok: true, origin: "http://localhost:8080" });
  assert.deepEqual(validateServerOrigin("http://127.0.0.1:8090"), { ok: true, origin: "http://127.0.0.1:8090" });

  // Reject unsafe schemes, credentials, paths/queries, and plain HTTP on LAN/public hosts.
  assert.equal(validateServerOrigin("http://192.168.1.230:8090").ok, false);
  assert.equal(validateServerOrigin("javascript:alert(1)").ok, false);
  assert.equal(validateServerOrigin("https://user:pass@bliss.example").ok, false);
  assert.equal(validateServerOrigin("https://bliss.example/api").ok, false);
  assert.equal(validateServerOrigin("https://bliss.example?x=1").ok, false);
  assert.equal(validateServerOrigin("").ok, false);
});

test("P3.7 defaults to web with honest capability flags", () => {
  assert.equal(detectPlatform(), "web");
  assert.equal(resolveApiBase("/api"), "/api");
  const caps = getPlatformCapabilities();
  assert.equal(caps.platform, "web");
  assert.equal(caps.nativeSecureViewOnce, false);
  assert.equal(caps.biometricLockAvailable, false);
});
