/** Local calendar day from the real server timestamp (seconds, not a display
 * time such as "9:30 AM"). Missing/invalid metadata is never guessed. */
export function messageDay(seconds?: number): string | null {
  if (typeof seconds !== "number" || !Number.isFinite(seconds) || seconds <= 0) return null;
  const date = new Date(seconds * 1000);
  if (!Number.isFinite(date.getTime())) return null;
  return localDay(date);
}

export function localDay(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth()+1).padStart(2,"0")}-${String(date.getDate()).padStart(2,"0")}`;
}

export function chatDateLabel(day: string, now: Date = new Date(), locale?: string): string {
  if (day === localDay(now)) return "Today";
  const yesterday = new Date(now);
  // Use calendar arithmetic, not 24-hour elapsed time (DST boundaries).
  yesterday.setDate(yesterday.getDate()-1);
  if (day === localDay(yesterday)) return "Yesterday";
  const [year, month, date] = day.split("-").map(Number);
  const value = new Date(year, month-1, date, 12);
  return value.toLocaleDateString(locale, { day: "numeric", month: "long", ...(year !== now.getFullYear() ? { year:"numeric" } : {}) });
}

export type DayRow = { day: string; top: number; bottom: number };
/** First intersecting dated row at the top of the message viewport, even
 * when that row started above the viewport. Excludes rows merely touching
 * the edge and gaps with no message. */
export function intersectingDay(length: number, rowAt: (index: number) => DayRow, top: number, bottom: number): string | null {
  if (bottom <= top) return null;
  let low = 0, high = length;
  while (low < high) {
    const middle = (low + high) >>> 1;
    if (rowAt(middle).bottom <= top) low = middle + 1;
    else high = middle;
  }
  if (low >= length) return null;
  const row = rowAt(low);
  return row.top < bottom && row.bottom > top ? row.day : null;
}
