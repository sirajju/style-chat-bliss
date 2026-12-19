import { test } from "node:test";
import assert from "node:assert/strict";
import { settleOutgoing, visibleOutgoing } from "../src/lib/outgoing.ts";

const msg = { id: "local-1", chatId: "chat-a", text: "Hello", timestamp: "12:00", state: "sending" };
test("only a successful acknowledged message ID becomes sent", () => {
  assert.equal(settleOutgoing(msg, {status:201,data:{id:"123"}}).state, "sent");
  assert.equal(settleOutgoing(msg, {status:200,data:{id:"123"}}).state, "failed");
  assert.equal(settleOutgoing(msg, {status:201,data:{id:"fake"}}).state, "uncertain");
  assert.equal(settleOutgoing(msg, {status:201}).state, "uncertain");
  assert.equal(settleOutgoing(msg, {status:403}).state, "failed");
  for (const status of [0,408,499,500,503]) assert.equal(settleOutgoing(msg, {status}).state, "uncertain");
  assert.equal(settleOutgoing(msg, {status:0,data:{code:"ABORTED_BEFORE_SEND"}}).state, "failed");
});
test("confirm by exact chat and server ID, never text or optimistic UUID", () => {
  const accepted = settleOutgoing(msg, {status:201,data:{id:"123"}});
  const another = {...msg,id:"local-2",chatId:"chat-b"};
  assert.deepEqual(visibleOutgoing([accepted,msg,another], "chat-a", new Set(["123"])), [msg]);
  assert.deepEqual(visibleOutgoing([accepted,msg,another], "chat-b", new Set(["123"])), [another]);
  assert.deepEqual(visibleOutgoing([accepted], "chat-a", new Set(["local-1"])), [accepted]);
});
