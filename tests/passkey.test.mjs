import { test } from "node:test";
import assert from "node:assert/strict";
import {
  base64UrlToBytes,
  bytesToBase64Url,
  hasRegisteredPasskeyHint,
  passkeyHintKey,
  setRegisteredPasskeyHint,
} from "../src/lib/passkey.ts";

test("base64url round-trips arbitrary binary payloads without padding", () => {
  const input = new Uint8Array([0, 1, 62, 63, 250, 251, 252, 253, 254, 255]);
  const encoded = bytesToBase64Url(input);
  assert.ok(!encoded.includes("+") && !encoded.includes("/") && !encoded.includes("="));
  assert.deepEqual(base64UrlToBytes(encoded), input);
});

test("passkey hint keys are normalized per server origin", () => {
  assert.equal(passkeyHintKey("HTTPS://Chat.Example.com/"), "bliss.passkey.hint:https://chat.example.com");
  const store = new Map();
  const prev = globalThis.localStorage;
  globalThis.localStorage = {
    getItem: (k) => store.get(k) ?? null,
    setItem: (k, v) => { store.set(k, String(v)); },
    removeItem: (k) => { store.delete(k); },
  };
  try {
    assert.equal(hasRegisteredPasskeyHint("https://chat.example.com"), false);
    setRegisteredPasskeyHint("https://chat.example.com", true);
    assert.equal(hasRegisteredPasskeyHint("https://chat.example.com/"), true);
    setRegisteredPasskeyHint("https://chat.example.com", false);
    assert.equal(hasRegisteredPasskeyHint("https://chat.example.com"), false);
  } finally {
    globalThis.localStorage = prev;
  }
});
