import { useEffect, useState } from "react";
import { Bell, Camera, Mic } from "lucide-react";
import { onPermissionHint, type PermissionKind } from "@/lib/permission-hint";

const copy: Record<PermissionKind, { title: string; body: string }> = {
  notifications: { title: "Allow notifications", body: "Click Allow in the box your browser shows, so Bliss can alert you to new messages and calls." },
  camera: { title: "Allow your camera", body: "Click Allow in the box your browser shows, so the other person can see you." },
  microphone: { title: "Allow your microphone", body: "Click Allow in the box your browser shows, so the other person can hear you." },
  media: { title: "Allow camera and microphone", body: "Click Allow in the box your browser shows, so you can see and hear each other." },
};

/** WhatsApp Web's permission overlay: the page dims and an arrow points at the browser's own prompt. */
export function PermissionHint() {
  const [kind, setKind] = useState<PermissionKind | null>(null);
  useEffect(() => onPermissionHint(setKind), []);
  if (!kind) return null;
  // Phones and tablets put the prompt elsewhere (a sheet or the middle): no arrow there.
  const desktop = window.matchMedia("(pointer: fine)").matches && window.innerWidth >= 640;
  const Icon = kind === "notifications" ? Bell : kind === "microphone" ? Mic : Camera;
  const { title, body } = copy[kind];
  return (
    <div role="dialog" aria-modal="true" aria-label={title} className="fixed inset-0 z-[200] bg-black/70 animate-in fade-in duration-200">
      {desktop && (
        <svg aria-hidden="true" className="absolute left-[150px] top-2 h-32 w-32 text-white motion-safe:animate-pulse" viewBox="-4 -4 124 124" fill="none">
          <path d="M100 112 C 96 70, 70 36, 18 16" stroke="currentColor" strokeWidth="5" strokeLinecap="round" />
          <path d="M16 46 L 14 14 L 46 12" stroke="currentColor" strokeWidth="5" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      )}
      <div className={`absolute flex max-w-sm gap-4 rounded-2xl bg-card p-5 text-card-foreground shadow-2xl ${desktop ? "left-[220px] top-40" : "inset-x-4 top-1/3 mx-auto"}`}>
        <span className="grid h-12 w-12 shrink-0 place-items-center rounded-full bg-emerald-500/15 text-emerald-600 dark:text-emerald-400">
          <Icon className="h-6 w-6" aria-hidden="true" />
        </span>
        <div className="space-y-1">
          <p className="text-lg font-semibold">{title}</p>
          <p className="text-sm text-muted-foreground">{body}</p>
        </div>
      </div>
    </div>
  );
}
