import { test } from "node:test";
import assert from "node:assert/strict";
import { notifyStep, openedAgain, ASK_AGAIN_AFTER_MS } from "../src/lib/notify-ask.ts";

test("asks on open while the browser can still prompt", () => {
  assert.equal(notifyStep({ permission: "default", turnedOff: false, dismissed: false }), "ask");
});

test("explains how to unblock when the browser won't prompt", () => {
  assert.equal(notifyStep({ permission: "denied", turnedOff: false, dismissed: false }), "blocked");
});

test("subscribes quietly once notifications are allowed", () => {
  assert.equal(notifyStep({ permission: "granted", turnedOff: false, dismissed: false }), "subscribe");
  assert.equal(notifyStep({ permission: "granted", turnedOff: false, dismissed: true }), "subscribe");
});

test("Not now lasts until the next open; switching push off stops everything", () => {
  assert.equal(notifyStep({ permission: "default", turnedOff: false, dismissed: true }), "none");
  assert.equal(notifyStep({ permission: "default", turnedOff: true, dismissed: false }), "none");
  assert.equal(notifyStep({ permission: "granted", turnedOff: true, dismissed: false }), "none");
  assert.equal(notifyStep({ permission: null, turnedOff: false, dismissed: false }), "none");
});

test("coming back after a while counts as opening again", () => {
  assert.equal(openedAgain(0, 1_000_000), false);
  assert.equal(openedAgain(1000, 1000 + ASK_AGAIN_AFTER_MS - 1), false);
  assert.equal(openedAgain(1000, 1000 + ASK_AGAIN_AFTER_MS), true);
});
