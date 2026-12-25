import test from "node:test";
import assert from "node:assert/strict";
import { accountGate, androidOffer, maintenanceFrom } from "../src/lib/platform-gate.ts";

test("account refusals become a pending or banned page", () => {
  assert.deepEqual(accountGate(403, { code: "ACCOUNT_PENDING" }), { kind: "pending", reason: "" });
  assert.deepEqual(accountGate(202, { code: "REGISTER_PENDING" }), { kind: "pending", reason: "" });
  assert.deepEqual(accountGate(403, { code: "ACCOUNT_BANNED", reason: "Spam" }), { kind: "banned", reason: "Spam" });
  assert.equal(accountGate(403, { code: "OWNER_REQUIRED" }), null);
  assert.equal(accountGate(200, { code: "ACCOUNT_BANNED" }), null);
});

test("maintenance is read only from a 503 MAINTENANCE answer", () => {
  assert.deepEqual(maintenanceFrom(503, { code: "MAINTENANCE", message: "Back soon", until: 9 }), { message: "Back soon", until: 9 });
  assert.equal(maintenanceFrom(503, {}), null);
  assert.equal(maintenanceFrom(500, { code: "MAINTENANCE" }), null);
});

test("the Android download is offered only for this server's own file", () => {
  assert.deepEqual(androidOffer({ android: { path: "/download/bliss.apk", version: "1.0.0", size: 52428800 } }),
    { path: "/download/bliss.apk", version: "1.0.0", megabytes: 50 });
  assert.equal(androidOffer({ android: { path: "https://evil.example/app.apk", size: 1 } }), null);
  assert.equal(androidOffer({ android: null }), null);
  assert.equal(androidOffer(null), null);
});
