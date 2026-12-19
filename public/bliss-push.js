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
self.addEventListener("fetch", (event) => {
  const request = event.request;
  const { origin, pathname } = new URL(request.url);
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
