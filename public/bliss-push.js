// Vite supplies the exact public shell and its revision at build time.
const shell = /*SHELL*/ [];
const cacheName = "bliss-shell-" + "BUILD_REVISION";
self.addEventListener("install", (event) => {
  if (shell.length)
    event.waitUntil(
      caches.open(cacheName).then((cache) => cache.addAll(shell)),
    );
});
self.addEventListener("activate", (event) => {
  event.waitUntil(
    (async () => {
      for (const key of await caches.keys()) {
        if (key.startsWith("bliss-shell-") && key !== cacheName)
          await caches.delete(key);
      }
      await self.clients.claim();
    })(),
  );
});
// Virtual video routes are never precached and never sent to the server.
self.addEventListener("message", event => {
  if (event.data?.type === "bliss-video-probe") event.ports[0]?.postMessage("bliss-video-v2");
});
async function videoPageRead(client, token, index) {
  const channel = new MessageChannel();
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => { channel.port1.close(); reject(Error("Video page unavailable")); }, 35000);
    channel.port1.onmessage = event => {
      clearTimeout(timer); channel.port1.close();
      if (event.data?.error) reject(Error("Video authentication failed"));
      else resolve(event.data);
    };
    try { client.postMessage({ type: "bliss-video-read", token, index }, [channel.port2]); }
    catch (error) { clearTimeout(timer); channel.port1.close(); reject(error); }
  });
}
async function videoResponse(event, token) {
  if (!event.clientId || !/^[a-f0-9-]{36}$/.test(token)) return new Response(null, { status: 404 });
  const client = await self.clients.get(event.clientId);
  if (!client) return new Response(null, { status: 404 });
  try {
    const { size, mime, chunk } = await videoPageRead(client, token, -1);
    if (!Number.isSafeInteger(size) || size <= 0 || size > 25 * 1024 * 1024 ||
        chunk !== 512 * 1024 || !["video/mp4", "video/webm", "video/quicktime"].includes(mime)) throw Error("Invalid video");
    const headers = new Headers({ "Content-Type": mime, "Accept-Ranges": "bytes", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" });
    const range = event.request.headers.get("range");
    let start = 0, end = size - 1;
    if (range) {
      const match = /^bytes=(\d*)-(\d*)$/.exec(range);
      if (!match || (!match[1] && !match[2])) return new Response(null, { status: 416, headers: { "Content-Range": `bytes */${size}` } });
      if (match[1]) { start = Number(match[1]); if (match[2]) end = Math.min(end, Number(match[2])); }
      else start = Math.max(0, size - Number(match[2]));
      if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start > end || start >= size)
        return new Response(null, { status: 416, headers: { "Content-Range": `bytes */${size}` } });
      headers.set("Content-Range", `bytes ${start}-${end}/${size}`);
    }
    headers.set("Content-Length", String(end - start + 1));
    let position = start, cancelled = false;
    const body = new ReadableStream({
      async pull(controller) {
        if (cancelled) return;
        try {
          const index = Math.floor(position / chunk);
          const { buffer } = await videoPageRead(client, token, index);
          if (cancelled) return;
          if (!(buffer instanceof ArrayBuffer) || buffer.byteLength !== Math.min(chunk, size - index * chunk)) throw Error("Invalid video chunk");
          const offset = position - index * chunk;
          const length = Math.min(buffer.byteLength - offset, end - position + 1);
          controller.enqueue(new Uint8Array(buffer, offset, length));
          position += length;
          if (position > end) controller.close();
        } catch (error) { if (!cancelled) controller.error(error); }
      },
      cancel() { cancelled = true; },
    });
    return new Response(body, { status: range ? 206 : 200, headers });
  } catch { return new Response(null, { status: 404, headers: { "Cache-Control": "no-store" } }); }
}
self.addEventListener("fetch", (event) => {
  const request = event.request;
  const { origin, pathname } = new URL(request.url);
  if (request.method === "GET" && origin === self.location.origin && pathname.startsWith("/bliss-video/")) {
    event.respondWith(videoResponse(event, pathname.slice("/bliss-video/".length)));
    return;
  }
  if (
    !shell.length ||
    request.method !== "GET" ||
    origin !== self.location.origin ||
    pathname === "/api" ||
    pathname.startsWith("/api/")
  )
    return;
  if (request.mode === "navigate") {
    event.respondWith(
      fetch(request).catch(
        async () =>
          (await (await caches.open(cacheName)).match("/")) || Response.error(),
      ),
    );
  } else if (shell.includes(pathname) && pathname !== "/") {
    event.respondWith(
      caches
        .open(cacheName)
        .then(async (cache) => (await cache.match(pathname)) || fetch(request)),
    );
  }
});
self.addEventListener("push", (event) => {
  event.waitUntil(
    self.registration.showNotification("Bliss", {
      body: "New message",
      tag: "bliss-messages",
      icon: "/bliss-192.png",
      data: { path: "/chat" },
    }),
  );
});
self.addEventListener("notificationclick", (event) => {
  event.notification.close();
  event.waitUntil(
    (async () => {
      const windows = await self.clients.matchAll({
        type: "window",
        includeUncontrolled: true,
      });
      const chat = windows.find(
        (client) => new URL(client.url).pathname === "/chat",
      );
      if (chat) return chat.focus();
      return self.clients.openWindow("/chat");
    })(),
  );
});
