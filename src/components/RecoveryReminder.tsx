import { useCallback, useContext, useEffect, useState } from "react";
import { KeyRound } from "lucide-react";
import { Button } from "@/components/ui/button";
import { AccountIdContext } from "@/auth/Protected";
import { useAxios } from "@/hooks/use-axios";
import type { ActivePanel } from "@/pages/Index";
import { SETTINGS_SECTION_KEY } from "@/lib/settings-section";
import { needsRecovery, RECOVERY_REMINDER_TEXT, recoverySetupSection, recoverySnoozed, snoozeRecovery, type RecoveryStatus } from "@/lib/bliss-notes";

/** Opens Settings at whichever way back in is still missing: the recovery code first, then the recovery key. */
export function useRecoverySetup(onPanelChange: (panel: ActivePanel) => void, known?: RecoveryStatus | null) {
  const { fetch } = useAxios();
  return useCallback(async () => {
    let status = known;
    if (!status) {
      const r = await fetch("/security");
      status = r.status === 200 ? r.data as RecoveryStatus : null;
    }
    sessionStorage.setItem(SETTINGS_SECTION_KEY, recoverySetupSection(status));
    onPanelChange("settings");
  }, [fetch, known, onPanelChange]);
}

/** A dismissible reminder above the chat list while the account has no recovery code or no recovery key. */
export function RecoveryReminder({ active, onPanelChange }: { active: boolean; onPanelChange: (panel: ActivePanel) => void }) {
  const accountId = useContext(AccountIdContext);
  const { fetch } = useAxios();
  const [status, setStatus] = useState<RecoveryStatus | null>(null);
  const [snoozed, setSnoozed] = useState(() => !accountId || recoverySnoozed(localStorage, accountId));
  const setUp = useRecoverySetup(onPanelChange, status);

  // Look again whenever the chat list comes back, so finishing setup in Settings hides it.
  useEffect(() => {
    if (!accountId || !active) return;
    setSnoozed(recoverySnoozed(localStorage, accountId));
    const controller = new AbortController();
    void fetch("/security", { signal: controller.signal }).then(r => {
      if (!controller.signal.aborted && r.status === 200) setStatus(r.data as RecoveryStatus);
    });
    return () => controller.abort();
  }, [accountId, active, fetch]);

  if (!accountId || snoozed || !needsRecovery(status)) return null;
  return (
    <div role="region" aria-label="Recovery reminder" data-recovery-reminder className="mb-2 rounded-xl border border-amber-200/80 bg-amber-50/90 p-3 text-sm dark:border-border dark:bg-card">
      <div className="flex items-start gap-2.5">
        <span className="grid h-8 w-8 shrink-0 place-items-center rounded-full bg-amber-100 text-amber-800 dark:bg-amber-900/40 dark:text-amber-300"><KeyRound className="h-4 w-4" aria-hidden="true" /></span>
        <p className="min-w-0 flex-1 leading-5 text-amber-950 dark:text-foreground">{RECOVERY_REMINDER_TEXT}</p>
      </div>
      <div className="mt-2 flex justify-end gap-2">
        <Button type="button" variant="ghost" size="sm" onClick={() => { snoozeRecovery(localStorage, accountId); setSnoozed(true); }}>Later</Button>
        <Button type="button" size="sm" className="bg-emerald-600 text-white hover:bg-emerald-700" onClick={() => void setUp()}>Set up</Button>
      </div>
    </div>
  );
}
