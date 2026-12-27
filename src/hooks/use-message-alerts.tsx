import { useEffect, useRef, useState } from "react";
import { isMuted } from "@/components/ChatPrefsMenu";
import type { Chat } from "@/pages/Index";
import { toast } from "@/hooks/use-toast";
import { ToastAction } from "@/components/ui/toast";
import { playNotificationSound } from "@/lib/notification-sounds";
import { detectPlatform } from "@/lib/platform";
import { formatInAppAlert } from "@/lib/message-alert-preview";
import { withPermissionHint } from "@/lib/permission-hint";
import { webPushSupported } from "@/lib/web-push";

type Mode = "off" | "app" | "desktop";
const supported = () => detectPlatform() !== "android" && window.isSecureContext && "Notification" in window;

export function useMessageAlerts(account: string | null, chats: Chat[], active: string | null, open: (chat: Chat) => void) {
  const key = "bliss.alerts." + account;
  const read = (): Mode => {
    try {
      const value = account && localStorage.getItem(key);
      if (value === "desktop" && supported() && Notification.permission === "granted") return "desktop";
      if (value === "desktop" || value === "app") return "app";
      if (value === "off") return "off";
    } catch { /* Storage may be disabled. */ }
    // On by default, like WhatsApp: browser alerts where notifications are allowed but push isn't available
    // (push replaces them where it is), otherwise in-app alerts.
    if (supported() && Notification.permission === "granted" && !webPushSupported()) return "desktop";
    return "app";
  };
  const [mode, setMode] = useState(read);
  const [pending, setPending] = useState(false);
  const previous = useRef(new Map<string, bigint>());
  const initial = useRef(chats);
  const ready = useRef(false);
  const desktopAlert = useRef<Notification>();
  const dismiss = useRef<() => void>();
  const openChat = useRef(open);
  openChat.current = open;

  function change(next: Mode) {
    setMode(next);
    try { localStorage.setItem(key, next); }
    catch { toast({ title: "Preference saved for this session only" }); }
  }
  async function enableDesktop() {
    if (!supported() || pending) return;
    setPending(true);
    try {
      if (await withPermissionHint("notifications", () => Notification.requestPermission()) !== "granted") {
        toast({ title: "Browser alerts blocked", description: "Allow notifications in site settings to enable them." });
        return;
      }
      // Some mobile browsers expose the API but require a service worker.
      const test = new Notification("Bliss", { body: "Browser alerts enabled", tag: key });
      window.setTimeout(() => test.close(), 4000);
      change("desktop");
    } catch {
      toast({ title: "Browser alerts unavailable", description: "Use in-app alerts on this device." });
    } finally { setPending(false); }
  }
  useEffect(() => {
    const sync = (event: StorageEvent) => {
      if (!event.key || event.key === key) setMode(read());
    };
    window.addEventListener("storage", sync);
    return () => window.removeEventListener("storage", sync);
  }, [key]);

  useEffect(() => {
    const original = document.title;
    const count = chats.reduce((total, chat) => total + (chat.archived || isMuted(chat) ? 0 : chat.unreadCount), 0);
    if (account) document.title = count ? '(' + count + ') Bliss' : 'Bliss';
    if (account && "setAppBadge" in navigator) {
      void (count ? navigator.setAppBadge(count) : navigator.clearAppBadge()).catch(()=>{});
    }
    return () => { document.title = original; if ("clearAppBadge" in navigator) void navigator.clearAppBadge().catch(()=>{}); };
  }, [account, chats]);

  useEffect(() => {
    const clear = () => {
      desktopAlert.current?.close();
      dismiss.current?.();
    };
    const onVisible = () => { if (!document.hidden) desktopAlert.current?.close(); };
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      document.removeEventListener("visibilitychange", onVisible);
      clear();
    };
  }, [mode, active]);

  useEffect(() => {
    if (!account || chats === initial.current) return;
    for (const chat of chats) {
      const id = BigInt(chat.lastIncomingId || 0);
      if (id <= (previous.current.get(chat.id) ?? 0n)) continue;
      previous.current.set(chat.id, id);
      if (!ready.current || !chat.unreadCount || mode === "off" || chat.archived || isMuted(chat)) continue;
      if (document.hidden && detectPlatform() === "android") continue;
      playNotificationSound(chat.id, { muted: isMuted(chat) });
      if (document.hidden) {
        if (mode !== "desktop") continue;
        try {
          const alert = new Notification("Bliss", { body: "New message", tag: key });
          desktopAlert.current = alert;
          alert.onclick = () => { window.focus(); openChat.current(chat); alert.close(); };
        } catch { setMode("app"); }
      } else if (active !== chat.id) {
        const alert = formatInAppAlert(chat);
        const created = toast({
          title: alert.title,
          description: <span className="line-clamp-2 break-words">{alert.body}</span>,
          selectLabel: `Open conversation with ${alert.title}`,
          onSelect: () => { openChat.current(chat); created.dismiss(); },
          action: <ToastAction altText={`Open chat with ${chat.name}`} onClick={() => openChat.current(chat)}>Open</ToastAction>,
        });
        dismiss.current = created.dismiss;
      }
    }
    ready.current = true;
  }, [account, chats, active, mode, key]);

  return { mode, change, enableDesktop, pending, available: supported(), signedIn: !!account };
}
