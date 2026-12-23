import { test } from "node:test";
import assert from "node:assert/strict";
import { swipeIntent, swipeDistance, swipeOffset, SWIPE_REPLY_DISTANCE, SWIPE_MAX_OFFSET } from "../src/lib/swipe-reply.ts";

test("small movements are pending and vertical or diagonal motions cancel", () => {
  assert.equal(swipeIntent(9, 9), "pending");
  assert.equal(swipeIntent(12, 12), "cancel");
  assert.equal(swipeIntent(8, 25), "cancel");
  assert.equal(swipeIntent(14, 3), 1);
  assert.equal(swipeIntent(-14, 3), -1);
});
test("either direction arms only on sufficient horizontal displacement", () => {
  for (const direction of [-1, 1]) {
    assert.ok(swipeDistance(direction, direction*53, 2) < SWIPE_REPLY_DISTANCE);
    assert.ok(swipeDistance(direction, direction*54, 2) >= SWIPE_REPLY_DISTANCE);
    assert.equal(swipeDistance(direction, -direction*90, 0), 0);
    assert.equal(swipeDistance(direction, direction*90, 75), 0);
    assert.equal(swipeOffset(direction, 1000), direction*SWIPE_MAX_OFFSET);
  }
});
