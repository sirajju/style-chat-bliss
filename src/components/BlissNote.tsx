import { useState } from "react";
import { Button } from "@/components/ui/button";
import {
  AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription,
  AlertDialogFooter, AlertDialogHeader, AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { approvalUser, blissNoteLines, type BlissNoteKind } from "@/lib/bliss-notes";

interface BlissNoteProps {
  id: string;
  text: string;
  timestamp?: string;
  kind: BlissNoteKind;
  system: string;
  /** Owner only: approve or decline the account in an "approval:<id>" note. Resolves when the server answered. */
  onDecide?: (userId: string, approve: boolean) => Promise<boolean>;
  /** Opens the recovery settings from a "recovery-tip" note. */
  onRecoverySetup?: () => void;
}

/** A message from Bliss in its read-only chat, like the Android app's BlissNote: a card, with actions for some kinds. */
export function BlissNote({ id, text, timestamp, kind, system, onDecide, onRecoverySetup }: BlissNoteProps) {
  const { title, body } = blissNoteLines(text);
  const [busy, setBusy] = useState(false);
  const [confirmDecline, setConfirmDecline] = useState(false);
  const user = kind === "approval" ? approvalUser(system) : null;
  const decide = async (approve: boolean) => {
    if (!user || !onDecide || busy) return;
    setBusy(true);
    try { await onDecide(user, approve); } finally { setBusy(false); }
  };
  return (
    <div data-message={id} data-bliss-note={kind} className="mt-4 flex justify-start">
      <div className="w-full max-w-[22rem] rounded-2xl border border-border bg-card px-4 py-3.5 shadow-sm">
        <p className="text-sm font-semibold text-foreground">{title}</p>
        {body.map((line, i) => <p key={i} className="mt-1 text-sm leading-relaxed text-muted-foreground">{line}</p>)}
        {user && onDecide && (
          <div className="mt-3 flex gap-2">
            <Button type="button" size="sm" disabled={busy} className="bg-emerald-600 text-white hover:bg-emerald-700" onClick={() => void decide(true)}>Approve</Button>
            <Button type="button" size="sm" variant="outline" disabled={busy} className="text-destructive hover:text-destructive" onClick={() => setConfirmDecline(true)}>Decline</Button>
          </div>
        )}
        {kind === "recovery-tip" && onRecoverySetup && (
          <div className="mt-3">
            <Button type="button" size="sm" className="bg-emerald-600 text-white hover:bg-emerald-700" onClick={onRecoverySetup}>Set up</Button>
          </div>
        )}
        {timestamp && <time className="mt-2 block text-right text-[11px] text-muted-foreground">{timestamp}</time>}
      </div>
      <AlertDialog open={confirmDecline} onOpenChange={setConfirmDecline}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>Decline this account?</AlertDialogTitle>
            <AlertDialogDescription>The account is removed and can't sign in. The same email can ask to join again.</AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>Cancel</AlertDialogCancel>
            <AlertDialogAction className="bg-destructive text-destructive-foreground hover:bg-destructive/90" onClick={() => void decide(false)}>Decline</AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </div>
  );
}
