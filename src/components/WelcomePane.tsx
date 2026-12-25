import { useEffect, useState } from "react";
import { Bell, Camera, Check, KeyRound, LifeBuoy, Lock, MessageSquarePlus, MoreVertical, Search, Sparkles, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { recoveryKey } from "@/lib/e2ee-client";
import { BlissMark } from "./BlissLogo";
import type { ActivePanel } from "@/pages/Index";
import { SETTINGS_SECTION_KEY } from "@/lib/settings-section";

const DISMISSED_KEY = "bliss:welcome-checklist-dismissed";

function greeting() {
  const h = new Date().getHours();
  return h < 5 ? "Hello" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : "Good evening";
}

type Step = { id: string; icon: typeof Camera; title: string; body: string; done: boolean; action: string; go: () => void };

/** The right-hand pane when no chat is open: a greeting, a getting-started checklist and a few tips. */
export function WelcomePane({ chatCount, onPanelChange, preview = false }: { chatCount: number; onPanelChange: (panel: ActivePanel) => void; preview?: boolean }) {
  const { fetch } = useAxios();
  const [name, setName] = useState("");
  const [hasPhoto, setHasPhoto] = useState<boolean | null>(null);
  const [recovery, setRecovery] = useState<boolean | null>(null);
  const [recoveryCode, setRecoveryCode] = useState<boolean | null>(null);
  const [notify, setNotify] = useState(() => typeof Notification !== "undefined" && Notification.permission === "granted");
  const [dismissed, setDismissed] = useState(() => localStorage.getItem(DISMISSED_KEY) === "1");

  useEffect(() => {
    if (preview) return;
    let live = true;
    void fetch("/profile").then(r => {
      if (!live || r.status !== 200) return;
      setName(String(r.data?.name || "").split(" ")[0]);
      setHasPhoto(!!r.data?.avatar);
    });
    void recoveryKey.status().then(s => { if (live && s) setRecovery(s.on); }).catch(() => undefined);
    void fetch("/security").then(r => { if (live && r.status === 200 && typeof r.data?.recoveryCode === "boolean") setRecoveryCode(r.data.recoveryCode); });
    const onFocus = () => setNotify(typeof Notification !== "undefined" && Notification.permission === "granted");
    window.addEventListener("focus", onFocus);
    return () => { live = false; window.removeEventListener("focus", onFocus); };
  }, [fetch, preview]);

  const openSettings = (section: string) => { sessionStorage.setItem(SETTINGS_SECTION_KEY, section); onPanelChange("settings"); };
  const steps: Step[] = [
    { id: "chat", icon: MessageSquarePlus, title: "Start your first chat", body: "Find a friend by the email they signed up with.", done: chatCount > 0, action: "Find a friend", go: () => onPanelChange("new-chat") },
    { id: "photo", icon: Camera, title: "Add a profile photo", body: "Help friends recognise you. You choose who can see it.", done: hasPhoto === true, action: "Add photo", go: () => onPanelChange("profile") },
    // Older servers don't report the recovery code: leave the step out rather than nag.
    ...(recoveryCode === null ? [] : [{ id: "recovery-code", icon: LifeBuoy, title: "Save a recovery code", body: "So you can reset your password without email.", done: recoveryCode, action: "Set up", go: () => openSettings("Security#recovery-code") }]),
    { id: "recovery", icon: KeyRound, title: "Save a recovery key", body: "So a new phone or browser can read your encrypted messages.", done: recovery === true, action: "Set up", go: () => openSettings("Privacy#recovery-key") },
    { id: "notify", icon: Bell, title: "Turn on notifications", body: "Know when a message arrives, even with Bliss in the background.", done: notify, action: "Turn on", go: () => openSettings("Notifications") },
  ];
  const doneCount = steps.filter(s => s.done).length;
  const showChecklist = !preview && !dismissed && doneCount < steps.length && hasPhoto !== null;
  const dismiss = () => { localStorage.setItem(DISMISSED_KEY, "1"); setDismissed(true); };

  return (
    <section className="flex min-h-0 flex-1 overflow-y-auto bg-gradient-to-br from-emerald-50/70 via-background to-teal-50/60 px-5 dark:from-emerald-950/20 dark:via-background dark:to-teal-950/20" aria-label="Welcome">
      <div className="m-auto w-full max-w-lg py-10">
        <div className="text-center">
          <BlissMark className="mx-auto h-16 w-16 drop-shadow-lg" />
          <h1 className="mt-5 text-2xl font-semibold tracking-tight sm:text-3xl">{greeting()}{name ? `, ${name}` : ""}</h1>
          <p className="mx-auto mt-2 max-w-sm text-sm leading-6 text-muted-foreground">
            {chatCount > 0 ? "Pick a conversation on the left, or start a new one." : "Welcome to Bliss. Let's get you talking to someone."}
          </p>
          <Button onClick={() => onPanelChange("new-chat")} className="mt-5 gap-2 bg-emerald-600 text-white shadow-md shadow-emerald-600/20 hover:bg-emerald-700">
            <Search className="h-4 w-4" aria-hidden="true" />{chatCount > 0 ? "New chat" : "Find a friend"}
          </Button>
        </div>

        {showChecklist && (
          <div className="mt-8 rounded-2xl border border-border/70 bg-card/90 p-4 shadow-sm backdrop-blur-sm sm:p-5">
            <div className="mb-3 flex items-start justify-between gap-3">
              <div>
                <h2 className="flex items-center gap-1.5 font-semibold"><Sparkles className="h-4 w-4 text-emerald-600" aria-hidden="true" />Get set up</h2>
                <p className="text-xs text-muted-foreground">{doneCount} of {steps.length} done</p>
              </div>
              <Button variant="ghost" size="icon" className="h-8 w-8 text-muted-foreground" aria-label="Hide checklist" onClick={dismiss}><X className="h-4 w-4" /></Button>
            </div>
            <div className="mb-4 h-1.5 overflow-hidden rounded-full bg-muted" aria-hidden="true">
              <div className="h-full rounded-full bg-emerald-600 transition-all" style={{ width: `${(100 * doneCount) / steps.length}%` }} />
            </div>
            <ul className="space-y-1">
              {steps.map(s => (
                <li key={s.id} className="flex items-center gap-3 rounded-xl p-2">
                  <span className={`grid h-9 w-9 shrink-0 place-items-center rounded-full ${s.done ? "bg-emerald-600 text-white" : "bg-emerald-100 text-emerald-700 dark:bg-emerald-900/50 dark:text-emerald-300"}`}>
                    {s.done ? <Check className="h-4 w-4" aria-hidden="true" /> : <s.icon className="h-4 w-4" aria-hidden="true" />}
                  </span>
                  <span className="min-w-0 flex-1">
                    <span className={`block text-sm font-medium ${s.done ? "text-muted-foreground line-through decoration-muted-foreground/50" : ""}`}>{s.title}</span>
                    {!s.done && <span className="block text-xs leading-5 text-muted-foreground">{s.body}</span>}
                  </span>
                  {s.done ? <span className="sr-only">Done</span> : <Button variant="outline" size="sm" className="shrink-0" onClick={s.go}>{s.action}</Button>}
                </li>
              ))}
            </ul>
          </div>
        )}

        <div className="mt-6 grid gap-3 sm:grid-cols-2">
          <div className="rounded-xl border border-border/60 bg-card/70 p-3.5 text-sm">
            <p className="flex items-center gap-1.5 font-medium"><Lock className="h-4 w-4 text-emerald-600" aria-hidden="true" />Encrypt any chat</p>
            <p className="mt-1 text-xs leading-5 text-muted-foreground">Open a chat, tap <MoreVertical className="inline h-3 w-3 -translate-y-px" aria-label="the menu button" /> and choose Encryption. Only you and them can read it.</p>
          </div>
          <div className="rounded-xl border border-border/60 bg-card/70 p-3.5 text-sm">
            <p className="flex items-center gap-1.5 font-medium"><Sparkles className="h-4 w-4 text-emerald-600" aria-hidden="true" />Make it yours</p>
            <p className="mt-1 text-xs leading-5 text-muted-foreground">Pick a theme, accent colour and wallpaper in Settings › Theme.</p>
          </div>
        </div>
      </div>
    </section>
  );
}
