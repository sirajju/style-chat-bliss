import assert from "node:assert/strict";
import { test } from "node:test";
import { beginLoad, canShowEmpty, createLatestRequests, failLoad, initialLoad, readyLoad } from "../src/lib/chat-load-state.ts";

test("initial pending and failed requests never imply an empty chat or history", () => {
  assert.equal(canShowEmpty(initialLoad), false);
  const failure = failLoad(initialLoad);
  assert.deepEqual(failure, { hasSnapshot: false, pending: false, failed: true });
  assert.equal(canShowEmpty(failure), false);
  const retry = beginLoad(failure);
  assert.equal(retry.pending, true);
  assert.equal(canShowEmpty(retry), false);
  assert.equal(canShowEmpty(readyLoad), true);
});

test("refresh preserves the last confirmed snapshot; its failure does not assert emptiness", () => {
  const refresh = beginLoad(readyLoad);
  assert.deepEqual(refresh, { hasSnapshot: true, pending: true, failed: false });
  assert.equal(canShowEmpty(refresh), true);
  const stale = failLoad(refresh);
  assert.equal(stale.hasSnapshot, true);
  assert.equal(canShowEmpty(stale), false);
  const retry = beginLoad(stale);
  assert.equal(retry.hasSnapshot, true);
  assert.equal(retry.failed, true);
  assert.equal(canShowEmpty(retry), false);
  assert.equal(canShowEmpty(readyLoad), true);
});

test("request tokens reject late same-chat results and are independent across resources", () => {
  const gate = createLatestRequests();
  const chats = gate.begin("chats");
  const a = gate.begin("history:a");
  const b = gate.begin("history:b");
  const replacement = gate.begin("history:a");
  assert.equal(gate.current("history:a", a), false);
  assert.equal(gate.current("history:a", replacement), true);
  assert.equal(gate.current("history:b", b), true);
  assert.equal(gate.current("chats", chats), true);
  gate.cancel("history:a");
  assert.equal(gate.current("history:a", replacement), false);
  assert.equal(gate.current("history:b", b), true);
  gate.invalidate();
  assert.equal(gate.current("history:b", b), false);
  assert.equal(gate.current("chats", chats), false);
  const newAccount = gate.begin("chats");
  assert.notEqual(chats, newAccount);
  assert.equal(gate.current("chats", chats), false);
});

test("a late rejected response cannot change the winning request's snapshot", async () => {
  const gate = createLatestRequests();
  let state = initialLoad;
  let rows = [];
  let resolveOld;
  const oldReply = new Promise(resolve => { resolveOld = resolve; });
  const request = async (response) => {
    const token = gate.begin("chats");
    state = beginLoad(state);
    const result = await response;
    if (!gate.current("chats", token)) return;
    if (result === null) state = failLoad(state);
    else { rows = result; state = readyLoad; }
  };
  const old = request(oldReply);
  await request(Promise.resolve(["known chat"]));
  resolveOld(null);
  await old;
  assert.deepEqual(rows, ["known chat"]);
  assert.deepEqual(state, readyLoad);
});
