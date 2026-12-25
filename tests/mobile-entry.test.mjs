import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { skipsLanding, usesAppEntry } from "../src/lib/platform.ts";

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
  assert.equal(cap.android.adjustMarginsForEdgeToEdge, "disable");
  const native = read("android/app/src/main/java/app/bliss/messenger/MainActivity.java");
  assert.match(native, /WindowInsetsCompat\.Type\.ime\(\)/);
  assert.match(native, /Math\.max\(bars\.bottom, ime\.bottom\)/);
  assert.match(native, /WindowInsetsCompat\.CONSUMED/);
  assert.equal(cap.android.captureInput, false);
  assert.equal(cap.server.cleartext, false);
  assert.match(read("android/app/src/main/AndroidManifest.xml"), /android:windowSoftInputMode="adjustResize"/);
  const app = read("src/App.tsx");
  assert.match(app, /appEntry \? <Navigate to="\/login" replace \/> : <Landing \/>/);
  assert.match(app, /<Protected isPublic>\s*<Login \/>/);
});

test("system bars use neutral theme surfaces independent of accent", () => {
  const read = path => readFileSync(new URL("../" + path, import.meta.url), "utf8");
  const css = read("src/index.css");
  assert.match(css, /--bliss-system-bar: #ffffff;/);
  assert.match(css, /--bliss-system-bar: #0c1318;/);
  const bridge = read("src/lib/android-system-ui.ts");
  assert.match(bridge, /getPropertyValue\("--bliss-system-bar"\)/);
  assert.doesNotMatch(bridge, /--teal-|dataset\.accent/);
  assert.match(read("android/app/src/main/java/app/bliss/messenger/MainActivity.java"), /dark \? "#0c1318" : "#ffffff"/);
});

test("phone browsers see the landing page; the app and installed web app skip it", () => {
  assert.equal(skipsLanding("web", false), false);
  assert.equal(skipsLanding("android", false), true);
  assert.equal(skipsLanding("web", true), true);
});
