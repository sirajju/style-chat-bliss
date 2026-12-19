import { test } from "node:test";
import assert from "node:assert/strict";
import { localDateTime, scheduleTime } from "../src/lib/scheduled.ts";

test("local schedule date round-trips to UTC epoch seconds", () => {
  const now = new Date(2026, 11, 19, 12, 0).getTime();
  const date = new Date(now+3600000);
  assert.equal(scheduleTime(localDateTime(date), now), date.getTime()/1000);
});
test("invalid, past, immediate, rolled-over and excessive future dates are rejected", () => {
  const now = new Date(2026, 11, 19, 12, 0).getTime();
  for (const invalid of ["", "not a date", "2026-02-30T10:00", localDateTime(new Date(now-60000)), localDateTime(new Date(now)), localDateTime(new Date(now+366*86400000))]) {
    assert.equal(scheduleTime(invalid,now),null,invalid);
  }
  assert.equal(scheduleTime(localDateTime(new Date(now+60000)),now),now/1000+60);
});
