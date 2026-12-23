import { test } from "node:test";
import assert from "node:assert/strict";
import {
  clearFailedUnlocks,
  createAppLockConfig,
  lockoutRemainingMs,
  recordFailedUnlock,
  shouldAutoLock,
  timingSafeEqualBytes,
  validatePin,
  verifyAppLockPin,
} from "../src/lib/app-lock.ts";

test("P3.4 validates PINs and compares hashes in constant time", () => {
  assert.equal(validatePin("123").ok, false);
  assert.equal(validatePin("abcd").ok, false);
  assert.equal(validatePin("1234").ok, true);
  assert.equal(validatePin("123456789012").ok, true);
  assert.equal(validatePin("1234567890123").ok, false);

  assert.equal(timingSafeEqualBytes(new Uint8Array([1, 2, 3]), new Uint8Array([1, 2, 3])), true);
  assert.equal(timingSafeEqualBytes(new Uint8Array([1, 2, 3]), new Uint8Array([1, 2, 4])), false);
  assert.equal(timingSafeEqualBytes(new Uint8Array([1, 2]), new Uint8Array([1, 2, 3])), false);
});

test("P3.4 hashes/verifies PIN with PBKDF2, enforces cooldown and idle timeout", async () => {
  const cfg = await createAppLockConfig("4829", 5, 100_000);
  assert.ok(!cfg.hash.includes("4829"));
  assert.equal(await verifyAppLockPin(cfg, "4829"), true);
  assert.equal(await verifyAppLockPin(cfg, "0000"), false);

  let state = cfg;
  for (let i = 0; i < 4; i++) state = recordFailedUnlock(state, 1000);
  assert.equal(lockoutRemainingMs(state, 1000), 0);
  state = recordFailedUnlock(state, 1000);
  assert.equal(lockoutRemainingMs(state, 1000), 30_000);
  assert.equal(lockoutRemainingMs(clearFailedUnlocks(state), 1000), 0);

  assert.equal(shouldAutoLock(cfg, 0, 4 * 60_000), false);
  assert.equal(shouldAutoLock(cfg, 0, 5 * 60_000), true);
  assert.equal(shouldAutoLock({ ...cfg, timeoutMinutes: 0 }, 0, 99 * 60_000), false);
});
