import { test } from "node:test";
import assert from "node:assert/strict";
import { formatInAppAlert } from "../src/lib/message-alert-preview.ts";

test("formatInAppAlert shows sender and preview for direct chats", () => {
  const result = formatInAppAlert({
    name: "Amina",
    group: false,
    lastSenderName: "Amina",
    lastMessage: "  See you\n  at 7 PM  ",
  });
  assert.deepEqual(result, {
    title: "Amina",
    body: "See you at 7 PM",
  });
});

test("formatInAppAlert shows sender and group name for group chats", () => {
  const result = formatInAppAlert({
    name: "Weekend Plan",
    group: true,
    lastSenderName: "Ravi",
    lastMessage: "Photo",
  });
  assert.deepEqual(result, {
    title: "Ravi · Weekend Plan",
    body: "Photo",
  });
});

test("formatInAppAlert falls back gracefully when sender or preview is empty", () => {
  assert.deepEqual(
    formatInAppAlert({ name: "Team", group: true, lastSenderName: "", lastMessage: "" }),
    { title: "Team", body: "Sent a message" },
  );
  assert.deepEqual(
    formatInAppAlert({ name: "", group: false, lastMessage: "   " }),
    { title: "New message", body: "Sent a message" },
  );
});

test("formatInAppAlert truncates long previews cleanly by Unicode code points", () => {
  const text = "😀".repeat(160);
  const result = formatInAppAlert({ name: "Amina", lastMessage: text });
  assert.equal(Array.from(result.body).length, 140);
  assert.ok(result.body.endsWith("…"));
});
