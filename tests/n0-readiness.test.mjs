import test from "node:test";
import assert from "node:assert/strict";
import { verifySequence, withinDeadline } from "../src/lib/n0-readiness.ts";

test("missing, duplicate, and reordered message rows/glyphs fail readiness", () => {
  const expected = ["1", "2", "3"];
  verifySequence(expected, expected, "rows");
  for (const actual of [["1", "3"], ["1", "1", "3"], ["3", "2", "1"]]) {
    assert.throws(() => verifySequence(expected, actual, "rows"));
  }
  assert.throws(() => verifySequence(["😀", "🔥"], ["😀"], "glyphs"));
});
test("stalled decode, failure, expiry and cancellation fail readiness", async () => {
  const stalled = new Promise(() => {});
  assert.equal(await withinDeadline(Promise.resolve(7), 1000), 7);
  await assert.rejects(withinDeadline(stalled, 15), /deadline/);
  await assert.rejects(withinDeadline(Promise.reject(new Error("decode")), 1000), /decode/);
  await assert.rejects(withinDeadline(Promise.resolve(7), 0), /deadline/);
  const controller = new AbortController();
  const pending = withinDeadline(stalled, 1000, controller.signal);
  controller.abort();
  await assert.rejects(pending, /cancelled/);
});
