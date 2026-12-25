import test from "node:test";
import assert from "node:assert/strict";

const store = new Map();
globalThis.sessionStorage = { getItem: k => store.get(k) ?? null, setItem: (k, v) => store.set(k, String(v)), removeItem: k => store.delete(k) };
const { rememberPendingSignup, pendingSignup, forgetPendingSignup } = await import("../src/lib/pending-signup.ts");

const challenge = "a".repeat(64);

test("a sign-up waiting for its code survives a reload, without the password", () => {
  rememberPendingSignup({ firstName: "Ana", lastName: "K", email: "ana@example.com", challenge }, 1000);
  const saved = pendingSignup(2000);
  assert.equal(saved?.email, "ana@example.com");
  assert.equal(saved?.challenge, challenge);
  assert.ok(!JSON.stringify(saved).includes("password"));
});

test("it is forgotten once the code would have expired, or on request", () => {
  rememberPendingSignup({ firstName: "Ana", lastName: "K", email: "ana@example.com", challenge }, 0);
  assert.equal(pendingSignup(11 * 60 * 1000), null);
  rememberPendingSignup({ firstName: "Ana", lastName: "K", email: "ana@example.com", challenge }, 0);
  forgetPendingSignup();
  assert.equal(pendingSignup(1), null);
});
