self.addEventListener("push", (event) => {
  event.waitUntil(
    self.registration.showNotification("Bliss", {
      body: "New message",
      tag: "bliss-messages",
      silent: true,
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
