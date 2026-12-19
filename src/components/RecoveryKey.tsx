import { useCallback, useEffect, useState } from "react";
import { Check, Copy, KeyRound, Loader2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useToast } from "@/hooks/use-toast";
import { recoveryKey, type RecoveryStatus } from "@/lib/e2ee-client";

const day = (t: number) => new Date(t * 1000).toLocaleDateString([], { day: "numeric", month: "short", year: "numeric" });

/** Settings › Privacy: a recovery key lets a newly linked browser read older messages. */
export function RecoveryKeySetting({ disabled = false }: { disabled?: boolean }) {
  const { toast } = useToast();
  const [status, setStatus] = useState<RecoveryStatus | null | undefined>(undefined);
  const [busy, setBusy] = useState(false);
  const [code, setCode] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [copied, setCopied] = useState(false);
  const [restoring, setRestoring] = useState(false);
  const [typed, setTyped] = useState("");
  const [error, setError] = useState("");

  const load = useCallback(() => { void recoveryKey.status().then(setStatus); }, []);
  useEffect(() => { if (!disabled) load(); }, [disabled, load]);

  const create = async (replace: boolean) => {
    const what = replace
      ? "Replace your recovery key? Messages sent before now can only be recovered with the old key, which stops working. Contacts will see that your security code changed."
      : "Create a recovery key? Contacts will see that your security code changed.";
    if (!window.confirm(what)) return;
    setBusy(true);
    try {
      const c = await recoveryKey.create();
      setSaved(false); setCopied(false); setCode(c);
      load();
    } catch (e) {
      toast({ title: "Recovery key not created", description: (e as { code?: string }).code === "TOO_MANY_DEVICES" ? "Unlink a device first (10 at most, including the recovery key)." : "Please try again.", variant: "destructive" });
    } finally {
      setBusy(false);
    }
  };

  const turnOff = async () => {
    if (!window.confirm("Turn off the recovery key? A newly linked browser won't be able to read older messages. Contacts will see that your security code changed.")) return;
    setBusy(true);
    const ok = await recoveryKey.turnOff();
    setBusy(false);
    if (!ok) toast({ title: "Couldn't turn it off", variant: "destructive" });
    load();
  };

  const restore = async () => {
    setBusy(true); setError("");
    const r = await recoveryKey.restore(typed);
    setBusy(false);
    if (r === "ok") { setRestoring(false); setTyped(""); toast({ title: "Older messages unlocked", description: "Messages and files sent since the key was made can now be read on this browser." }); load(); return; }
    setError(r === "invalid" ? "A recovery key has 24 letters and numbers." : r === "wrong" ? "That recovery key doesn't match." : r === "none" ? "This account has no recovery key." : "Couldn't check the key. Try again.");
  };

  const copy = async () => {
    try { await navigator.clipboard.writeText(code || ""); setCopied(true); } catch { setCopied(false); }
  };

  return (
    <section id="recovery-key" className="scroll-mt-4 space-y-2">
      <h3 className="text-sm font-semibold">Recovery key</h3>
      {disabled ? <p className="text-xs text-muted-foreground">Sign in to set up a recovery key.</p>
        : status === undefined ? <p className="text-xs text-muted-foreground">Loading…</p>
        : status === null ? <p className="text-xs text-muted-foreground">Couldn't load the recovery key status.</p>
        : (
          <div className="flex items-start gap-3 rounded-lg border border-border p-3">
            <span className={`grid h-9 w-9 shrink-0 place-items-center rounded-full ${status.on ? "bg-emerald-600 text-white" : "bg-muted text-muted-foreground"}`}><KeyRound className="h-4 w-4" /></span>
            <div className="min-w-0 flex-1 space-y-2">
              <div>
                <p className="text-sm font-medium">{status.on ? "On" : "Off"}</p>
                <p className="text-xs text-muted-foreground">
                  {status.on
                    ? `Made ${day(status.created)}. Messages and files sent since then can be read on a new browser with your key.${status.here ? " Used on this browser." : ""}`
                    : "Without a recovery key, a newly linked browser can't read older messages."}
                </p>
              </div>
              <div className="flex flex-wrap gap-2">
                {status.on ? <>
                  <Button size="sm" variant="outline" disabled={busy} onClick={() => { setError(""); setRestoring(true); }}>Enter key on this browser</Button>
                  <Button size="sm" variant="outline" disabled={busy} onClick={() => void create(true)}>Replace</Button>
                  <Button size="sm" variant="ghost" disabled={busy} className="text-red-600 hover:text-red-700 dark:text-red-400" onClick={() => void turnOff()}>Turn off</Button>
                </> : <Button size="sm" disabled={busy} className="bg-emerald-600 text-white hover:bg-emerald-700" onClick={() => void create(false)}>
                  {busy && <Loader2 className="mr-2 h-4 w-4 animate-spin" />}Create recovery key
                </Button>}
              </div>
            </div>
          </div>
        )}
      <p className="text-xs text-muted-foreground">The key is made on this browser and never sent to Bliss. Keep it somewhere safe: anyone with it and your password can read your messages, and it can't be shown again.</p>

      <Dialog open={!!code} onOpenChange={open => { if (!open && saved) setCode(null); }}>
        <DialogContent className="rounded-2xl" onInteractOutside={e => e.preventDefault()}>
          <DialogHeader>
            <DialogTitle>Your recovery key</DialogTitle>
            <DialogDescription>Write it down or store it in a password manager. Bliss can't show it again or recover it for you.</DialogDescription>
          </DialogHeader>
          <p aria-label="Recovery key" className="select-all rounded-xl border border-border bg-muted/60 p-4 text-center font-mono text-lg font-semibold tracking-wider break-words">{code}</p>
          <Button variant="outline" onClick={() => void copy()}>{copied ? <Check className="mr-2 h-4 w-4" /> : <Copy className="mr-2 h-4 w-4" />}{copied ? "Copied" : "Copy"}</Button>
          <label className="flex items-center gap-2 text-sm">
            <input type="checkbox" checked={saved} onChange={e => setSaved(e.target.checked)} className="h-4 w-4 accent-emerald-600" />
            I've saved my recovery key
          </label>
          <DialogFooter>
            <Button disabled={!saved} className="bg-emerald-600 text-white hover:bg-emerald-700" onClick={() => setCode(null)}>Done</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <Dialog open={restoring} onOpenChange={open => !busy && setRestoring(open)}>
        <DialogContent className="rounded-2xl">
          <DialogHeader>
            <DialogTitle>Enter recovery key</DialogTitle>
            <DialogDescription>Unlock messages and files sent before this browser was linked.</DialogDescription>
          </DialogHeader>
          <form className="space-y-2" onSubmit={e => { e.preventDefault(); void restore(); }}>
            <Input autoFocus value={typed} onChange={e => setTyped(e.target.value)} placeholder="XXXX-XXXX-XXXX-XXXX-XXXX-XXXX" aria-label="Recovery key"
              autoComplete="off" spellCheck={false} className="font-mono uppercase tracking-wider" aria-invalid={!!error} />
            {error && <p role="alert" className="text-sm text-red-600 dark:text-red-400">{error}</p>}
            <DialogFooter>
              <Button type="submit" disabled={busy || !typed.trim()} className="bg-emerald-600 text-white hover:bg-emerald-700">
                {busy && <Loader2 className="mr-2 h-4 w-4 animate-spin" />}Unlock
              </Button>
            </DialogFooter>
          </form>
        </DialogContent>
      </Dialog>
    </section>
  );
}
