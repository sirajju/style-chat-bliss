import { useState } from "react";
import { ArrowLeft, Loader2, UserPlus } from "lucide-react";
import { ACTIVE_SLOT, ADD_ACCOUNT_RETURN_KEY, readAccounts, switchToSlot, validSlot } from "@/lib/accounts";

/** On sign-in while other accounts stay signed in: say a new account is being
 * added and offer a way back to the account the user came from. */
export function AddAccountNotice() {
  const [accounts] = useState(readAccounts);
  const [leaving, setLeaving] = useState(false);
  if (!accounts.length || accounts.some(a => a.slot === ACTIVE_SLOT)) return null;
  let back = accounts[0];
  try {
    const saved = Number(sessionStorage.getItem(ADD_ACCOUNT_RETURN_KEY));
    back = accounts.find(a => validSlot(saved) && a.slot === saved) ?? back;
  } catch { /* first account */ }
  return (
    <div role="status" className="mb-5 flex items-center gap-3 rounded-xl border border-emerald-200 bg-emerald-50/80 px-3 py-2.5 text-sm text-emerald-900 dark:border-border dark:bg-muted/60 dark:text-foreground">
      <UserPlus className="h-4 w-4 shrink-0" aria-hidden="true" />
      <span className="min-w-0 flex-1">Adding another account. {accounts.length} signed in on this browser.</span>
      <button type="button" disabled={leaving} onClick={() => { setLeaving(true); switchToSlot(back.slot); }}
        className="inline-flex shrink-0 items-center gap-1 rounded-lg px-2 py-1 font-medium text-emerald-700 hover:bg-emerald-100 disabled:opacity-60 dark:text-emerald-300 dark:hover:bg-accent">
        {leaving ? <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />}
        <span className="max-w-[9rem] truncate">Back to {back.name || back.email}</span>
      </button>
    </div>
  );
}
