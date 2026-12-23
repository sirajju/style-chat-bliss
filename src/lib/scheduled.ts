/** Scheduling uses local civil time for entry and UTC epoch seconds on the wire. */
export const MIN_SCHEDULE_SECONDS = 30;
export const MAX_SCHEDULE_SECONDS = 365 * 86400;

export function localDateTime(date: Date): string {
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth()+1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function scheduleTime(value: string, now = Date.now()): number | null {
  if (!/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(value)) return null;
  const date = new Date(value);
  if (!Number.isFinite(date.getTime()) || localDateTime(date) !== value) return null;
  const seconds = Math.floor(date.getTime()/1000);
  const delta = seconds - Math.floor(now/1000);
  return delta >= MIN_SCHEDULE_SECONDS && delta <= MAX_SCHEDULE_SECONDS ? seconds : null;
}
