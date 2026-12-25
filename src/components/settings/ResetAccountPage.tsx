import { useContext, useState } from "react";
import { AlertTriangle, ArrowLeft, Loader2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useAxios } from "@/hooks/use-axios";
import { AccountIdContext } from "@/auth/Protected";
import { RESET_CONFIRM_WORD, finishAccountReset, resetOutcome, resetReady } from "@/lib/account-reset";

const DELETED = [
  "Your chats: they leave your list and their messages are hidden for you (the other person keeps their copy)",
  "Your status updates and status media",
  "Saved stickers and your sticker packs",
  "Bliss Vault notes, starred messages, pins and reminders",
  "Scheduled messages and anything waiting in the outbox",
  "Chat settings, wallpapers, appearance and blocked contacts",
  "Call history, reactions you made and reports you filed",
  "Your encryption recovery key and key backups",
  "Your profile photo and about text",
  "Offline history, media and sticker caches, drafts and recent stickers on this browser",
];
const KEPT = ["Your name, email and password", "Passkeys and your recovery code", "Your linked devices and sessions: you stay signed in"];

/** Settings › Account › Reset account: keep the sign-in, wipe everything else. */
export function ResetAccountPage({ onBack }: { onBack: () => void }) {
  const accountId = useContext(AccountIdContext);
  const { fetch } = useAxios();
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<{ message: string; field?: "password" | "confirm" } | null>(null);
  const submit = async () => {
    if (busy || !resetReady(password, confirm)) return;
    setBusy(true); setError(null);
    const r = await fetch("/account/reset", { method: "POST", data: { password, confirm: confirm.trim() }, timeout: 60000 });
    const outcome = resetOutcome(r.status, typeof r.data?.code === "string" ? r.data.code : undefined);
    if (outcome.ok) { await finishAccountReset(accountId ? String(accountId) : null); return; }
    const failed = outcome as { message: string; field?: "password" | "confirm" };
    setBusy(false);
    setError(failed);
    if (failed.field === "password") setPassword("");
  };
  return (
    <div className="flex min-h-0 min-w-0 flex-1 flex-col overflow-hidden bg-background">
      <div className="bliss-panel-header shrink-0 px-4 py-3">
        <div className="flex items-center gap-3">
          <Button variant="ghost" size="icon" className="rounded-lg text-muted-foreground" aria-label="Back" disabled={busy} onClick={onBack}><ArrowLeft size={20} /></Button>
          <h1 className="text-xl font-semibold">Reset account</h1>
        </div>
      </div>
      <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain">
        <form className="mx-auto w-full max-w-xl space-y-5 px-4 py-5" onSubmit={e => { e.preventDefault(); void submit(); }}>
          <div className="flex gap-3 rounded-xl border border-red-200 bg-red-50 p-3 text-sm text-red-900 dark:border-red-900/60 dark:bg-red-950/30 dark:text-red-200">
            <AlertTriangle className="mt-0.5 h-5 w-5 shrink-0" aria-hidden="true" />
            <p>Start over with an empty account. This can't be undone. Messages you sent stay with the people you sent them to.</p>
          </div>
          <section>
            <h2 className="mb-2 text-sm font-semibold">What will be deleted</h2>
            <ul className="list-disc space-y-1 pl-5 text-sm text-muted-foreground">{DELETED.map(item => <li key={item}>{item}</li>)}</ul>
          </section>
          <section>
            <h2 className="mb-2 text-sm font-semibold">What stays</h2>
            <ul className="list-disc space-y-1 pl-5 text-sm text-muted-foreground">{KEPT.map(item => <li key={item}>{item}</li>)}</ul>
          </section>
          <label className="block space-y-1 text-sm font-medium">
            <span>Password</span>
            <Input type="password" autoComplete="current-password" value={password} disabled={busy} aria-invalid={error?.field === "password"}
              onChange={e => { setPassword(e.target.value); setError(null); }} />
          </label>
          <label className="block space-y-1 text-sm font-medium">
            <span>Type <span className="font-mono font-bold">{RESET_CONFIRM_WORD}</span> to confirm</span>
            <Input value={confirm} autoComplete="off" autoCapitalize="characters" spellCheck={false} disabled={busy} aria-invalid={error?.field === "confirm"}
              onChange={e => { setConfirm(e.target.value); setError(null); }} />
          </label>
          {error && <p role="alert" className="text-sm text-destructive">{error.message}</p>}
          <Button type="submit" variant="destructive" className="bliss-danger-button w-full gap-2 py-3" disabled={busy || !resetReady(password, confirm)}>
            {busy && <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />}{busy ? "Resetting…" : "Reset account"}
          </Button>
        </form>
      </div>
    </div>
  );
}
