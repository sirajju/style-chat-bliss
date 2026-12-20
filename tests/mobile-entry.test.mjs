import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { usesAppEntry } from "../src/lib/platform.ts";

test("mobile and native launch directly into the authenticated app flow", () => {
  assert.equal(usesAppEntry(true, "web", false), true);
  assert.equal(usesAppEntry(false, "android", false), true);
  assert.equal(usesAppEntry(true, "android", false), true);
  assert.equal(usesAppEntry(false, "web", true), true);
  assert.equal(usesAppEntry(false, "web", false), false);
});

test("native entry and keyboard configuration remain app-oriented", () => {
  const read = path => readFileSync(new URL("../" + path, import.meta.url), "utf8");
  const cap = JSON.parse(read("capacitor.config.json"));
  assert.equal(cap.android.adjustMarginsForEdgeToEdge, "auto");
  assert.equal(cap.android.captureInput, false);
  assert.equal(cap.server.cleartext, false);
  assert.match(read("android/app/src/main/AndroidManifest.xml"), /android:windowSoftInputMode="adjustResize"/);
  const app = read("src/App.tsx");
  assert.match(app, /appEntry \? <Navigate to="\/login" replace \/> : <Landing \/>/);
  assert.match(app, /<Protected isPublic>\s*<Login \/>/);
});
