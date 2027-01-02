import { test, afterEach } from "node:test";
import assert from "node:assert/strict";
import worker from "../forwarder/worker.js";
import { compare, median, slow, verdict } from "../forwarder/site/measure.js";

const SECRET = "s".repeat(32), OPEN = { FORWARDER_SECRET: SECRET };
const near = "https://bliss-near.example.workers.dev", real = globalThis.fetch;
afterEach(() => { globalThis.fetch = real; });
function server(answer = () => Response.json({ ok: true })) {
  const calls = [];
  globalThis.fetch = async (url, init) => { calls.push({ url, ...init }); return answer(url, init); };
  return calls;
}
const ask = (path, env, init = {}) => worker.fetch(new Request(near + path, init), env);

test("without a secret only the speed test gets through, without anyone's session", async () => {
  const calls = server();
  for (const [path, init] of [["/api/auth/login", { method: "POST", body: "{}" }], ["/api/chats", {}], ["/api/health", { method: "POST" }], ["/api/health/../chats", {}]]) {
    assert.equal((await ask(path, {}, init)).status, 403, path);
  }
  assert.equal((await ask("/api/chats", { FORWARDER_SECRET: "short" })).status, 403);
  assert.equal(calls.length, 0);
  assert.deepEqual(await (await ask("/api/health", {}, { headers: { Cookie: "bliss_session=x", "X-Bliss-Client-IP": "1.1.1.1" } })).json(), { ok: true });
  assert.equal(calls[0].url, "https://chat.sirajudheen.dev/api/health");
  assert.deepEqual([...calls[0].headers], [["accept", "application/json"]]);
});

test("the visitor's address comes from Cloudflare, never from the visitor", async () => {
  const calls = server();
  await ask("/api/chats?x=1", OPEN, { headers: { "CF-Connecting-IP": "203.0.113.7", "X-Bliss-Client-IP": "1.1.1.1", "X-Bliss-Forwarder": "guess", Cookie: "bliss_session=x" } });
  const { url, headers } = calls[0];
  assert.equal(url, "https://chat.sirajudheen.dev/api/chats?x=1");
  assert.equal(headers.get("x-bliss-client-ip"), "203.0.113.7");
  assert.equal(headers.get("x-bliss-forwarder"), SECRET);
  assert.equal(headers.get("cookie"), "bliss_session=x");
  assert.equal((await ask("/api/chats", OPEN)).status, 400);
  assert.equal(calls.length, 1);
});

test("no address leads to another server", async () => {
  const calls = server();
  for (const path of ["/api//evil.example/x", "/api/@evil.example", "/api/%2e%2e/x", "/api/\\evil.example", "/api/https://evil.example"]) {
    await ask(path, { ...OPEN, ASSETS: { fetch: async () => new Response("page") } }, { headers: { "CF-Connecting-IP": "203.0.113.7" } });
  }
  assert.ok(calls.length >= 4);
  for (const { url } of calls) assert.equal(new URL(url).origin, "https://chat.sirajudheen.dev");
});

test("bodies, answers and redirects are handed on as they are; large uploads aren't", async () => {
  const headers = { "CF-Connecting-IP": "203.0.113.7" };
  let calls = server(async (_, init) => new Response(await new Response(init.body).text(), { status: 409, headers: { "Set-Cookie": "bliss_session=y", "Cache-Control": "private" } }));
  const answer = await ask("/api/x", OPEN, { method: "POST", body: "hello", headers });
  assert.equal(answer.status, 409);
  assert.equal(await answer.text(), "hello");
  assert.equal(answer.headers.get("set-cookie"), "bliss_session=y");
  assert.equal(answer.headers.get("cache-control"), "private");
  assert.equal(calls[0].redirect, "manual");
  calls = server();
  assert.equal((await ask("/api/x", OPEN, { method: "POST", body: "x", headers: { ...headers, "Content-Length": "2000000" } })).status, 413);
  assert.equal(calls.length, 0);
  globalThis.fetch = async () => { throw new Error("down"); };
  assert.equal((await ask("/api/health", {})).status, 502);
});

test("live events arrive one by one, not at the end", async () => {
  let source;
  server(() => new Response(new ReadableStream({ start(c) { source = c; } }), { headers: { "Content-Type": "text/event-stream" } }));
  const reader = (await ask("/api/events", OPEN, { headers: { "CF-Connecting-IP": "203.0.113.7" } })).body.getReader();
  for (const text of ["data: 1\n\n", "data: 2\n\n"]) {
    source.enqueue(new TextEncoder().encode(text));
    assert.equal(new TextDecoder().decode((await reader.read()).value), text);
  }
});

test("everything else is the page", async () => {
  const calls = server();
  assert.equal(await (await ask("/", { ASSETS: { fetch: async () => new Response("page") } })).text(), "page");
  assert.equal(calls.length, 0);
});

test("the sums of the speed test", () => {
  assert.equal(median([3, 1, 2]), 2);
  assert.equal(median([4, 1, 3, 2]), 2.5);
  assert.equal(slow([...Array(20).keys()]), 17);
  const all = (n) => Array(20).fill(n);
  const judge = (normal, near, tried, nearWins = tried, normalWins = tried) => verdict({ normal, near, tried, nearWins, normalWins });
  // The same middle values, but each route won about half of the rounds: luck, not a faster road.
  assert.equal(judge(all(236), all(173), 20, 11, 9), "same");
  assert.equal(judge(all(300), all(100), 20), "forwarder");
  assert.equal(judge(all(100), all(300), 20), "normal");
  assert.equal(judge(all(100), all(70), 20), "same");
  assert.equal(judge(all(1000), all(900), 20), "same");
  assert.equal(judge(all(300), all(100).slice(6), 20), "unsure");
  assert.equal(judge([], [], 20), "unsure");
});

test("the two routes take turns, and the connecting request is apart", async () => {
  const order = [];
  const result = await compare(async (route) => { order.push(route); return order.length <= 2 ? 999 : route === "near" ? 10 : null; }, 2);
  assert.deepEqual(order, ["normal", "near", "normal", "near", "near", "normal"]);
  assert.deepEqual(result, { first: { normal: 999, near: 999 }, normal: [], near: [10, 10], nearWins: 2, normalWins: 0, tried: 2 });
});
