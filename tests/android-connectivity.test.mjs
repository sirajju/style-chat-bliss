// Regression tests for Android (Capacitor) API connectivity.
// Root cause: the app at https://localhost called its server cross-origin but
// (1) the backend refused every CORS preflight and cross-site POST,
// (2) SameSite=Strict session cookies are never sent cross-site, and
// (3) parts of the frontend ignored the selected server or sent
//     credentials only same-origin. Backend behaviour: backend/app_origins_test.go.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync, statSync } from "node:fs";
import { join } from "node:path";
import { apiServerMissing, apiServerOrigin, buildTimeApiBase, resolveRuntimeApiBase } from "../src/lib/api-base.ts";
import { apiDiagnostic, apiErrorMessage, safePath } from "../src/lib/api-errors.ts";

const root = new URL("..", import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, "$1");

function asAndroid(saved, fn) {
  const store = new Map(saved ? [["bliss.server-origin", saved]] : []);
  globalThis.window = { Capacitor: { getPlatform: () => "android" } };
  globalThis.localStorage = { getItem: k => store.get(k) ?? null, setItem: (k, v) => store.set(k, v), removeItem: k => store.delete(k) };
  try { return fn(); } finally { delete globalThis.window; delete globalThis.localStorage; }
}

test("web keeps the same-origin /api contract", () => {
  assert.equal(buildTimeApiBase(), "/api");
  assert.equal(resolveRuntimeApiBase(), "/api");
  assert.equal(apiServerMissing("/api"), false);
  assert.equal(apiServerOrigin("/api"), "");
});

test("Android uses the server chosen on the device for every request", () => {
  asAndroid("https://bliss.example.ts.net", () => {
    assert.equal(resolveRuntimeApiBase(), "https://bliss.example.ts.net/api");
    assert.equal(apiServerMissing("https://bliss.example.ts.net/api"), false);
    assert.equal(apiServerOrigin("https://bliss.example.ts.net/api"), "https://bliss.example.ts.net");
  });
  // A relative base on Android would hit the bundled assets, not a server.
  asAndroid(null, () => {
    assert.equal(resolveRuntimeApiBase(), "/api");
    assert.equal(apiServerMissing("/api"), true);
  });
  // An unsafe saved value is ignored rather than used.
  asAndroid("http://192.168.1.230:8090", () => assert.equal(resolveRuntimeApiBase(), "/api"));
});

test("failures produce specific messages instead of a generic error", () => {
  const server = "https://bliss.example.ts.net";
  assert.match(apiErrorMessage({ status: 0, code: "NETWORK_ERROR", detail: "ERR_NETWORK" }, server), /Can't reach the Bliss server at bliss\.example\.ts\.net/);
  assert.match(apiErrorMessage({ status: 0, detail: "ECONNABORTED" }, server), /took too long/);
  assert.match(apiErrorMessage({ status: 403, code: "CROSS_SITE_REQUEST" }, server), /BLISS_APP_ORIGINS/);
  assert.match(apiErrorMessage({ status: 403, code: "ORIGIN_NOT_ALLOWED" }), /BLISS_APP_ORIGINS/);
  assert.match(apiErrorMessage({ status: 0, code: "SERVER_NOT_CONFIGURED" }), /Choose your Bliss server/);
  assert.match(apiErrorMessage({ status: 502 }, server), /HTTP 502/);
});

test("diagnostics carry no query strings, bodies or secrets", () => {
  assert.equal(safePath("/chats/a/attachments?name=secret.pdf#x"), "/chats/a/attachments");
  const line = apiDiagnostic("post", "/auth/login?email=a@b.c", { status: 0, detail: "ERR_NETWORK" }, "https://bliss.example.ts.net/api");
  assert.equal(line, "[bliss-api] POST /auth/login -> no response (ERR_NETWORK) server=https://bliss.example.ts.net/api");
  assert.doesNotMatch(line, /a@b\.c|password/);
});

function sources(dir) {
  return readdirSync(dir).flatMap(name => {
    const path = join(dir, name);
    return statSync(path).isDirectory() ? sources(path) : /\.(ts|tsx)$/.test(name) ? [path] : [];
  });
}

test("no networking code bypasses the shared API base or drops credentials cross-origin", () => {
  for (const file of sources(join(root, "src"))) {
    const text = readFileSync(file, "utf8");
    if (!file.endsWith("api-base.ts")) assert.doesNotMatch(text, /VITE_API_BASE_URL/, `${file} must use @/lib/api-base`);
    assert.doesNotMatch(text, /credentials:\s*["']same-origin["']/, `${file} would not send the session to a cross-origin server`);
    assert.doesNotMatch(text, /new EventSource\(\s*["'`]\/api/, `${file} hardcodes a relative event stream`);
  }
});

test("Android build: debugging only in debug builds, server cookie accepted", () => {
  const cap = JSON.parse(readFileSync(join(root, "capacitor.config.json"), "utf8"));
  // Unset means Capacitor's default: enabled for debuggable APKs only.
  assert.equal(cap.android?.webContentsDebuggingEnabled, undefined);
  assert.equal(cap.server?.androidScheme, "https");
  assert.notEqual(cap.server?.cleartext, true);
  assert.equal(cap.server?.url, undefined, "no remote code loading");
  const activity = readFileSync(join(root, "android/app/src/main/java/app/bliss/messenger/MainActivity.java"), "utf8");
  assert.match(activity, /setAcceptThirdPartyCookies\(webView, true\)/);
  assert.match(activity, /CookieManager\.getInstance\(\)\.flush\(\)/);
});
