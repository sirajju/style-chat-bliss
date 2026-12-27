import { useCallback, useEffect, useRef, useState } from "react";
import { useAxios } from "@/hooks/use-axios";
import { toast } from "@/hooks/use-toast";
import { dueReminders, parseReminderList, reminderAlertKey, reminderError, reminderPath, type MessageReminder, type ReminderRef } from "@/lib/reminders";
import { withPermissionHint } from "@/lib/permission-hint";

const supported = () => typeof window !== "undefined" && window.isSecureContext && "Notification" in window;

/** Account-scoped server references, reconciled only while Bliss is open.
 * No service worker, notification push subscription or message body storage. */
export function useMessageReminders(account: string | null) {
  const { fetch } = useAxios();
  const key = "bliss.reminder-alerts." + account;
  const [desktop, setDesktop] = useState(() => {
    try { return !!account && supported() && Notification.permission === "granted" && localStorage.getItem(key) === "1"; }
    catch { return false; }
  });
  const desktopRef = useRef(desktop);
  desktopRef.current = desktop;
  const [items, setItems] = useState<MessageReminder[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [permissionPending, setPermissionPending] = useState(false);
  const alive = useRef(false);
  const sequence = useRef(0);
  const reading = useRef<Promise<MessageReminder[] | null> | null>(null);
  const writing = useRef(false);
  const changing = useRef(false);
  const delivered = useRef(new Set<string>());
  const notification = useRef<Notification | null>(null);
  const dismiss = useRef<(() => void) | null>(null);

  const alertDue = useCallback((rows: MessageReminder[]) => {
    const current = new Set(rows.map(reminderAlertKey));
    for (const k of delivered.current) if (!current.has(k)) delivered.current.delete(k);
    const due = dueReminders(rows).filter(item => !delivered.current.has(reminderAlertKey(item)));
    if (!due.length) return;
    const description = due.length === 1 ? "Open Reminders in your chat list." : due.length + " reminders are due. Open Reminders in your chat list.";
    if (document.hidden) {
      if (!desktopRef.current || !supported() || Notification.permission !== "granted") return;
      try {
        notification.current?.close();
        const n = new Notification("Bliss", { body: "You have a message reminder due.", tag: "bliss-reminders" });
        notification.current = n;
        n.onclick = () => { window.focus(); n.close(); };
      } catch { return; } // An unsupported mobile notification still appears in-app when visible.
    } else {
      dismiss.current?.();
      dismiss.current = toast({ title: "Message reminder", description }).dismiss;
    }
    due.forEach(item => delivered.current.add(reminderAlertKey(item)));
  }, []);

  const refresh = useCallback((): Promise<MessageReminder[] | null> => {
    if (!account || !alive.current || writing.current) return Promise.resolve(null);
    if (reading.current) return reading.current;
    const n = ++sequence.current;
    const work = (async () => {
      const result = await fetch("/reminders");
      if (!alive.current || n !== sequence.current) return null;
      const list = result.status === 200 ? parseReminderList(result.data) : null;
      setFailed(list === null);
      if (list === null) return null;
      setItems(list);
      alertDue(list);
      return list;
    })();
    reading.current = work;
    void work.finally(() => { if (reading.current === work) reading.current = null; });
    return work;
  }, [account, fetch, alertDue]);

  useEffect(() => {
    if (!account) return;
    alive.current = true;
    const tick = () => { if (!document.hidden || desktopRef.current) void refresh(); };
    const visible = () => { if (!document.hidden) { notification.current?.close(); tick(); } };
    void refresh();
    const timer = window.setInterval(tick, 15000);
    document.addEventListener("visibilitychange", visible);
    window.addEventListener("online", tick);
    return () => {
      alive.current = false;
      // Invalidate the latest request, not the value captured on mount.
      // eslint-disable-next-line react-hooks/exhaustive-deps
      sequence.current++;
      reading.current = null;
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", visible);
      window.removeEventListener("online", tick);
      notification.current?.close();
      dismiss.current?.();
    };
  }, [account, refresh]);

  const change = async (ref: ReminderRef, due: number, previousDue: number): Promise<string | null> => {
    if (!account || !alive.current || changing.current) return "Finish the current reminder action first.";
    changing.current = true;
    writing.current = true;
    setBusy(true);
    sequence.current++;
    reading.current = null;
    try {
      const result = await fetch(reminderPath(ref), { method: due ? "PUT" : "DELETE", data: { due, previousDue } });
      if (!alive.current) return "Your session is no longer active.";
      return result.status === 200 ? null : reminderError(result.status, result.data?.code);
    } finally {
      writing.current = false;
      if (alive.current) { await refresh(); if (alive.current) setBusy(false); }
      changing.current = false;
    }
  };

  async function toggleDesktop() {
    if (!account || permissionPending) return;
    if (desktop) {
      notification.current?.close();
      setDesktop(false);
      try { localStorage.removeItem(key); } catch { /* preference is session-only */ }
      return;
    }
    if (!supported()) { toast({title:"Browser notifications unavailable",description:"Reminders still appear in Bliss."}); return; }
    setPermissionPending(true);
    try {
      if (await withPermissionHint("notifications", () => Notification.requestPermission()) !== "granted") {
        if (alive.current) toast({title:"Notifications not allowed",description:"You can still see reminders in Bliss."});
        return;
      }
      if (!alive.current) return;
      setDesktop(true);
      try { localStorage.setItem(key,"1"); } catch { /* preference is session-only */ }
    } catch {
      if (alive.current) toast({title:"Browser notifications unavailable"});
    } finally { if (alive.current) setPermissionPending(false); }
  }

  return { items, failed, busy, refresh, change, desktop, toggleDesktop, permissionPending, desktopAvailable: supported(),
    dueCount: failed ? 0 : dueReminders(items ?? []).length };
}
