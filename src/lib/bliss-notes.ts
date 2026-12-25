// Messages Bliss posts in its read-only system chat, and the recovery reminder
// shared by the chat list banner and the "recovery-tip" note. Pure, so node tests can load it.

/** The 403 code the server answers with for any write into the Bliss chat. */
export const READ_ONLY_CHAT = "READ_ONLY_CHAT";
export const READ_ONLY_CHAT_MESSAGE = "Only Bliss can send messages.";

export function isReadOnlyChat(status: number, data: unknown): boolean {
  return status === 403 && !!data && typeof data === "object" && (data as { code?: unknown }).code === READ_ONLY_CHAT;
}

export type BlissNoteKind = "approval" | "approval-done" | "recovery-tip" | "notice";

const USER_ID = /^[A-Za-z0-9_-]{1,80}$/;

/** The account an owner's "approval:<userId>" request is about, or null for anything else. */
export function approvalUser(kind?: string | null): string | null {
  if (!kind || !kind.startsWith("approval:")) return null;
  const id = kind.slice("approval:".length);
  return USER_ID.test(id) ? id : null;
}

/** Which Bliss card a system message is, or null when it renders as an ordinary system line. */
export function blissNoteKind(kind?: string | null): BlissNoteKind | null {
  if (!kind) return null;
  if (kind === "recovery-tip" || kind === "notice") return kind;
  if (approvalUser(kind)) return "approval";
  if (kind.startsWith("approval-done:")) return "approval-done";
  return null;
}

/** A note's first line is its title; the other non-empty lines are its body. */
export function blissNoteLines(text: string): { title: string; body: string[] } {
  const lines = text.trim().split(/\r?\n/);
  return { title: lines[0] ?? "", body: lines.slice(1).map(l => l.trim()).filter(Boolean) };
}

export type RecoveryStatus = { recoveryCode?: unknown; recoveryKey?: unknown };

/** Remind only when the server says one of the two ways back in is missing (older servers send neither field). */
export function needsRecovery(status: RecoveryStatus | null | undefined): boolean {
  return !!status && (status.recoveryCode === false || status.recoveryKey === false);
}

/** The settings section to open: the account recovery code first, then the recovery key. */
export function recoverySetupSection(status: RecoveryStatus | null | undefined): string {
  if (status && status.recoveryCode !== false && status.recoveryKey === false) return "Privacy#recovery-key";
  return "Security#recovery-code";
}

export const RECOVERY_SNOOZE_MS = 7 * 24 * 60 * 60 * 1000;
export const recoverySnoozeKey = (accountId: string) => `bliss:recovery-reminder-snooze:${accountId}`;

type KeyValue = Pick<Storage, "getItem" | "setItem">;

/** "Later" hides the reminder for a week, per account. */
export function recoverySnoozed(storage: KeyValue, accountId: string, now = Date.now()): boolean {
  let until = 0;
  try { until = Number(storage.getItem(recoverySnoozeKey(accountId))) || 0; } catch { /* storage blocked */ }
  // A time far in the future (clock changes, tampering) must not hide it for longer than a week.
  return until > now && until - now <= RECOVERY_SNOOZE_MS;
}

export function snoozeRecovery(storage: KeyValue, accountId: string, now = Date.now()): void {
  try { storage.setItem(recoverySnoozeKey(accountId), String(now + RECOVERY_SNOOZE_MS)); } catch { /* storage blocked */ }
}

export const RECOVERY_REMINDER_TEXT = "Keep a way back in: save a recovery code and a recovery key so you never lose access.";
