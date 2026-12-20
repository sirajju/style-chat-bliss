import type { Message } from "@/pages/Index";

export type ReminderRef = { chatId: string; messageId: string };
export type MessageReminder = ReminderRef & { due: number };
export const REMINDER_LIMIT = 100;
const MAX_ID = 9223372036854775807n;

export function validReminderMessageId(id: unknown): id is string {
  return typeof id === "string" && /^[1-9]\d{0,18}$/.test(id) && BigInt(id) <= MAX_ID;
}

/** Only server-confirmed, durable message references. No content is copied. */
export function reminderEligible(message: Pick<Message,"id"|"deleted"|"system"|"expiresAt"|"attachment">): boolean {
  return validReminderMessageId(message.id) && !message.deleted && !message.system &&
    !message.expiresAt && !message.attachment?.viewOnce;
}

export function reminderKey(ref: ReminderRef): string {
  return JSON.stringify([ref.chatId, ref.messageId]);
}

export function reminderPath(ref: ReminderRef): string {
  return "/chats/" + encodeURIComponent(ref.chatId) + "/messages/" + encodeURIComponent(ref.messageId) + "/reminder";
}

export function parseReminderList(value: unknown): MessageReminder[] | null {
  if (!Array.isArray(value) || value.length > REMINDER_LIMIT) return null;
  const seen = new Set<string>();
  const items: MessageReminder[] = [];
  for (const raw of value) {
    if (!raw || typeof raw.chatId !== "string" || !raw.chatId || raw.chatId.length > 256 ||
        !validReminderMessageId(raw.messageId) || !Number.isSafeInteger(raw.due) ||
        raw.due <= 0 || raw.due > 253402300799) return null;
    // Discard any unexpected fields; private content doesn't enter this list.
    const item = { chatId: raw.chatId, messageId: raw.messageId, due: raw.due };
    const key = reminderKey(item);
    if (seen.has(key)) return null;
    seen.add(key);
    items.push(item);
  }
  return items.sort((a,b) => a.due-b.due);
}

export function dueReminders(items: MessageReminder[], now = Date.now()): MessageReminder[] {
  return items.filter(item => item.due * 1000 <= now);
}

export function reminderAlertKey(item: MessageReminder): string {
  return JSON.stringify([item.chatId, item.messageId, item.due]);
}

export function presetReminderTime(preset: "hour"|"tomorrow"|"week", now = Date.now()): Date {
  const date = new Date(now);
  if (preset === "hour") return new Date(now+3600000);
  date.setDate(date.getDate()+(preset === "tomorrow" ? 1 : 7));
  date.setHours(9,0,0,0);
  return date;
}

export function displayReminderTime(due: number): string {
  return new Date(due*1000).toLocaleString([], {
    year: "numeric", month: "short", day: "numeric", hour: "numeric", minute: "2-digit", timeZoneName: "short",
  });
}

export function reminderError(status: number, code?: string): string {
  if (status === 404) return "This message is no longer available for reminders.";
  if (status === 409) return "This reminder changed on another device. Refresh and try again.";
  if (status === 429) return "You can keep up to 100 reminders. Clear old reminders first.";
  if (code === "INVALID_REMINDER_TIME") return "Choose a future time within the next year (at least 30 seconds away).";
  return "The server did not confirm the change. Check the reminder list before trying again.";
}
