// Actual markup checks; browser paint, focus, and network effects are tested separately.
import { test } from "node:test";
import assert from "node:assert/strict";
import { fileURLToPath } from "node:url";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { createServer } from "vite";

test("full and summary profile load states are coherent, theme-token based and noninteractive until ready", async t => {
  const server = await createServer({ root: fileURLToPath(new URL("..", import.meta.url)),
    mode: "test", server: { middlewareMode: true, hmr: false, watch: null }, appType: "custom" });
  t.after(() => server.close());
  const { ProfileLoadFeedback } = await server.ssrLoadModule("/src/components/ProfileLoadFeedback.tsx");
  const render = (phase, compact, editing = false) => renderToStaticMarkup(React.createElement(ProfileLoadFeedback,
    { state: { phase }, compact, editing, onRetry: () => {} }));
  for (const compact of [true, false]) {
    const loading = render("loading", compact);
    assert.match(loading, /data-profile-load="loading"/);
    assert.match(loading, /data-profile-layout="(summary|full)"/);
    assert.match(loading, /role="status"/);
    assert.match(loading, /motion-safe:animate-pulse/);
    assert.match(loading, /bg-muted/);
    assert.doesNotMatch(loading, /bg-white|<button|<input|<img|Edit profile|Not set/);
    const error = render("error", compact);
    assert.match(error, /Couldn’t load your profile/);
    assert.match(error, /aria-label="Retry loading profile"/);
    assert.match(error, /bg-card/);
    assert.match(error, /h-11/);
    const retrying = render("retrying", compact);
    assert.match(retrying, /aria-disabled="true"/);
    assert.match(retrying, /motion-safe:animate-spin/);
    assert.match(retrying, /Retrying profile/);
    assert.equal(render("ready", compact), "");
  }
  assert.match(render("loading", false, true), /data-editing="true"/);
});
