import { test } from "node:test";
import assert from "node:assert/strict";
import {
  decryptSearchDoc,
  encryptSearchDoc,
  generateSearchKey,
  makeSnippet,
  matchAndRankDocs,
  normalizeSearchText,
  tokenizeSearchQuery,
} from "../src/lib/local-search.ts";

test("P3.2 normalizes, tokenizes, ranks and builds readable snippets", () => {
  assert.equal(normalizeSearchText("  hello\n\tworld\u0007  "), "hello world");
  assert.deepEqual(tokenizeSearchQuery("  Hello   WORLD hello  "), ["hello", "world"]);
  assert.deepEqual(tokenizeSearchQuery("   "), []);

  const docs = [
    { chatId: "c1", messageId: "1", text: "Remember the blue door key is under the mat", sentAt: 100 },
    { chatId: "c1", messageId: "2", text: "Blue door!", sentAt: 90 },
    { chatId: "c2", messageId: "3", text: "Unrelated groceries list", sentAt: 200 },
  ];
  const hits = matchAndRankDocs(docs, "blue door");
  assert.equal(hits.length, 2);
  assert.equal(hits[0].messageId, "2"); // starts with exact phrase
  assert.equal(hits[1].messageId, "1");
  assert.ok(makeSnippet(docs[0].text, ["door"], 24).includes("door"));
});

test("P3.2 encrypts search entries with AES-GCM and enforces owner/chat/message AAD", async () => {
  const key = await generateSearchKey();
  const encRow = await encryptSearchDoc(key, "user-a", {
    chatId: "chat-1",
    messageId: "msg-42",
    text: "Secret meeting at noon",
    sentAt: 1700000000,
  });
  assert.ok(!encRow.ciphertext.includes("Secret"));

  const plain = await decryptSearchDoc(key, "user-a", encRow);
  assert.equal(plain.text, "Secret meeting at noon");

  // Account isolation fails both check and AAD.
  await assert.rejects(() => decryptSearchDoc(key, "user-b", encRow));
  // Swapping chatId or messageId fails AAD.
  await assert.rejects(() => decryptSearchDoc(key, "user-a", { ...encRow, chatId: "chat-2" }));
  await assert.rejects(() => decryptSearchDoc(key, "user-a", { ...encRow, messageId: "msg-99" }));
});
