import { useEffect, useRef, useState } from "react";
import { useAxios } from "@/hooks/use-axios";

// One polling loop and one serialized writer per mounted conversation.
export function useChatTyping(chatId: string | undefined, enabled: boolean) {
  const { fetch } = useAxios();
  const [peerTyping, setPeerTyping] = useState(false);
  // "typing" or "recording" (a voice note), like WhatsApp's "recording audio…".
  const [peerActivity, setPeerActivity] = useState("");
  const activity = useRef<(active: boolean, kind?: "typing" | "recording") => void>(() => {});
  useEffect(() => {
    setPeerTyping(false);
    setPeerActivity("");
    if (!enabled || !chatId) return;
    const path = "/chats/" + encodeURIComponent(chatId) + "/typing";
    let disposed = false, reading = false, writing = false;
    let desired = false, sent = false, lastSent = 0, kind: "typing" | "recording" = "typing", sentKind = "typing";
    let idle: ReturnType<typeof setTimeout> | undefined;
    const write = async () => {
      if (writing || (desired === sent && kind === sentKind && (!desired || Date.now() - lastSent < 2000))) return;
      writing = true;
      const value = desired, valueKind = kind;
      try {
        // Plain typing sends only { typing } so older servers keep accepting it.
        const data = value && valueKind === "recording" ? { typing: value, activity: valueKind } : { typing: value };
        const result = await fetch(path, { method: "PUT", data, timeout: 4000 });
        if (result.status === 200) { sent = value; sentKind = valueKind; lastSent = Date.now(); }
      } finally {
        writing = false;
        // A stop requested during an active write must follow it, even on unmount.
        if (value !== desired) { sent = value; void write(); }
      }
    };
    const stop = () => { clearTimeout(idle); desired = false; void write(); };
    activity.current = (active, next = "typing") => {
      if (disposed || document.hidden || !active) { stop(); return; }
      desired = true;
      kind = next;
      clearTimeout(idle);
      idle = setTimeout(stop, 3000);
      void write();
    };
    const poll = async () => {
      if (disposed || document.hidden || reading) return;
      reading = true;
      try {
        const result = await fetch(path, { timeout: 4000 });
        if (!disposed && !document.hidden) {
          const on = result.status === 200 && result.data?.typing === true;
          setPeerTyping(on);
          setPeerActivity(on ? (result.data?.activity === "recording" ? "recording" : "typing") : "");
        }
      } finally { reading = false; }
    };
    const visibility = () => {
      if (document.hidden) { stop(); setPeerTyping(false); setPeerActivity(""); }
      else void poll();
    };
    document.addEventListener("visibilitychange", visibility);
    const timer = setInterval(poll, 2000);
    void poll();
    return () => {
      disposed = true;
      activity.current = () => {};
      stop();
      clearInterval(timer);
      document.removeEventListener("visibilitychange", visibility);
    };
  }, [chatId, enabled, fetch]);
  return { peerTyping, peerActivity, onTyping: (active: boolean, kind?: "typing" | "recording") => activity.current(active, kind) };
}
