import { test } from "node:test";
import assert from "node:assert/strict";
import { createProfileLoader, parseOwnProfile } from "../src/lib/own-profile.ts";

const profile = { avatar: "", name: "Fixture Account", email: "private@example.invalid", about: "", phone: "", location: "" };
const deferred = () => {
  let resolve, reject;
  const promise = new Promise((a, b) => { resolve = a; reject = b; });
  return { promise, resolve, reject };
};

test("profile response validates the actual authenticated GET/PUT shape", () => {
  assert.deepEqual(parseOwnProfile({ ...profile, extra: "ignored" }), profile);
  for (const value of [null, "", [], {}, { ...profile, name: "" }, { ...profile, email: null }, { ...profile, phone: 123 }]) {
    assert.equal(parseOwnProfile(value), null);
  }
  for (const field of Object.keys(profile)) {
    const copy = { ...profile };
    delete copy[field];
    assert.equal(parseOwnProfile(copy), null);
  }
});

test("pending requests publish no private data, failures require retry, good response alone becomes ready", async () => {
  const states = [], calls = [];
  const loader = createProfileLoader(signal => {
    const next = deferred(); calls.push({ signal, ...next }); return next.promise;
  }, s => states.push(s));
  const first = loader.load();
  assert.deepEqual(states, [{ phase: "loading" }]);
  await loader.load(); await loader.retry();
  assert.equal(calls.length, 1);
  calls[0].resolve({ status: 503, data: profile });
  await first;
  assert.deepEqual(states.at(-1), { phase: "error" });
  const retry = loader.retry();
  assert.deepEqual(states.at(-1), { phase: "retrying" });
  await loader.retry(); assert.equal(calls.length, 2);
  calls[1].resolve({ status: 200, data: { name: "partial" } });
  await retry; assert.deepEqual(states.at(-1), { phase: "error" });
  const final = loader.retry();
  calls[2].resolve({ status: 200, data: profile });
  await final;
  assert.deepEqual(states.at(-1), { phase: "ready", profile });
  await loader.retry(); assert.equal(calls.length, 3);
});

test("transport rejection and unauthorized responses never publish profile data", async () => {
  for (const request of [async () => { throw Error("Network down"); }, async () => ({ status: 403, data: profile }), async () => ({ status: 401, data: profile }), async () => ({ status: 0 })]) {
    const states = [];
    await createProfileLoader(request, s => states.push(s)).load();
    assert.deepEqual(states, [{ phase: "loading" }, { phase: "error" }]);
  }
});

test("disposing one account or panel aborts its request and drops late success even if transport ignores abort", async () => {
  const old = deferred(), newer = deferred(), previous = [], current = [];
  let oldSignal;
  const a = createProfileLoader(signal => { oldSignal = signal; return old.promise; }, state => previous.push(state));
  const b = createProfileLoader(() => newer.promise, state => current.push(state));
  const outstanding = a.load();
  a.dispose();
  assert.equal(oldSignal.aborted, true);
  const next = b.load();
  newer.resolve({ status: 200, data: { ...profile, name: "New account" } }); await next;
  old.resolve({ status: 200, data: { ...profile, name: "Old account" } }); await outstanding;
  await a.retry(); await a.load();
  assert.deepEqual(previous, [{ phase: "loading" }]);
  assert.equal(current.at(-1).profile.name, "New account");
});
