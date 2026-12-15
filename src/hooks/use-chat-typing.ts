import { useEffect, useRef, useState } from "react";
import { useAxios } from "@/hooks/use-axios";

// One polling loop and one serialized writer per mounted conversation.
export function useChatTyping(chatId: string | undefined, enabled: boolean) {
  const { fetch } = useAxios();
  const [peerTyping, setPeerTyping] = useState(false);
  const activity = useRef<(active: boolean) => void>(() => {});
  useEffect(() => {
    setPeerTyping(false);
    if (!enabled || !chatId) return;
    const path = "/chats/" + encodeURIComponent(chatId) + "/typing";
    let disposed = false, reading = false, writing = false;
    let desired = false, sent = false, lastSent = 0;
    let idle: ReturnType<typeof setTimeout> | undefined;
    const write = async () => {
      if (writing || (desired === sent && (!desired || Date.now() - lastSent < 2000))) return;
      writing = true;
      const value = desired;
      try {
        const result = await fetch(path, { method: "PUT", data: { typing: value }, timeout: 4000 });
        if (result.status === 200) { sent = value; lastSent = Date.now(); }
      } finally {
        writing = false;
        // A stop requested during an active write must follow it, even on unmount.
        if (value !== desired) { sent = value; void write(); }
      }
    };
    const stop = () => { clearTimeout(idle); desired = false; void write(); };
    activity.current = active => {
      if (disposed || document.hidden || !active) { stop(); return; }
      desired = true;
      clearTimeout(idle);
      idle = setTimeout(stop, 3000);
      void write();
    };
    const poll = async () => {
      if (disposed || document.hidden || reading) return;
      reading = true;
      try {
        const result = await fetch(path, { timeout: 4000 });
        if (!disposed && !document.hidden) setPeerTyping(result.status === 200 && result.data?.typing === true);
      } finally { reading = false; }
    };
    const visibility = () => {
      if (document.hidden) { stop(); setPeerTyping(false); }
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
  return { peerTyping, onTyping: (active: boolean) => activity.current(active) };
}
