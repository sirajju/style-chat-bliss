/** A shared location or contact, an event, an RSVP or a status reply.
 * Inside encrypted messages it is payload field `c`. Only location and contact
 * cards may travel in plaintext chats; the N58 cards are end-to-end only. */
export type LocationCard = { type: "location"; lat: number; lng: number; acc?: number; label?: string };
export type ContactCard = { type: "contact"; name: string; phone?: string; email?: string };
export type EventCard = { type: "event"; title: string; start: number; end?: number; allDay: boolean; place?: string; note?: string };
export type RsvpAnswer = "going" | "maybe" | "no";
export type RsvpCard = { type: "rsvp"; event: string; answer: RsvpAnswer };
export type StatusKind = "text" | "image" | "video";
export type StatusCard = { type: "status"; status: string; owner: string; kind: StatusKind; preview: string; thumb?: string; emoji?: string };
export type Card = LocationCard | ContactCard | EventCard | RsvpCard | StatusCard;

/** The quick reactions under someone else's status (N58 §1). */
export const STATUS_REACTIONS = ["😂", "😮", "😍", "😢", "👏", "🔥"] as const;
export const EVENT_LIMITS = { title: 120, place: 200, note: 500 } as const;
export const STATUS_PREVIEW_MAX = 120;
/** 6 KB of JPEG is at most 8192 base64 characters. */
export const STATUS_THUMB_MAX_B64 = 8192;
export const RSVP_LABELS: Record<RsvpAnswer, string> = { going: "Going", maybe: "Maybe", no: "Can't go" };

const str = (v: unknown, max: number) => typeof v === "string" && v.trim().length <= max ? v.trim() : undefined;
const KEYS: Record<"event" | "rsvp" | "status", readonly string[]> = {
  event: ["type", "title", "start", "end", "allDay", "place", "note"],
  rsvp: ["type", "event", "answer"],
  status: ["type", "status", "owner", "kind", "preview", "thumb", "emoji"],
};
const onlyKnown = (c: Record<string, unknown>, keys: readonly string[]) => Object.keys(c).every(k => keys.includes(k));
/** Optional text: absent, or a string within the limit (an empty string counts as absent). */
const optional = (v: unknown, max: number): string | undefined | null => {
  if (v === undefined || v === null) return undefined;
  if (typeof v !== "string") return null;
  const t = v.trim();
  return t.length > max ? null : t || undefined;
};
const MESSAGE_ID = /^[A-Za-z0-9_-]{1,64}$/;
const UNIX_MAX = 32503680000; // year 3000

/** Strict check for the N58 cards: unknown fields, wrong types or oversized
 * values reject the whole card. Senders refuse to send; receivers drop the
 * card and show the message text. */
export function validateN58Card(raw: unknown): EventCard | RsvpCard | StatusCard | undefined {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return undefined;
  const c = raw as Record<string, unknown>;
  if (c.type === "event") {
    if (!onlyKnown(c, KEYS.event)) return undefined;
    const title = typeof c.title === "string" ? c.title.trim() : "";
    if (!title || title.length > EVENT_LIMITS.title) return undefined;
    if (!Number.isSafeInteger(c.start) || (c.start as number) <= 0 || (c.start as number) > UNIX_MAX) return undefined;
    const start = c.start as number;
    let end: number | undefined;
    if (c.end !== undefined && c.end !== null) {
      if (!Number.isSafeInteger(c.end) || (c.end as number) <= start || (c.end as number) > UNIX_MAX) return undefined;
      end = c.end as number;
    }
    if (c.allDay !== undefined && typeof c.allDay !== "boolean") return undefined;
    const place = optional(c.place, EVENT_LIMITS.place), note = optional(c.note, EVENT_LIMITS.note);
    if (place === null || note === null) return undefined;
    return { type: "event", title, start, ...(end ? { end } : {}), allDay: c.allDay === true, ...(place ? { place } : {}), ...(note ? { note } : {}) };
  }
  if (c.type === "rsvp") {
    if (!onlyKnown(c, KEYS.rsvp)) return undefined;
    if (typeof c.event !== "string" || !MESSAGE_ID.test(c.event)) return undefined;
    if (c.answer !== "going" && c.answer !== "maybe" && c.answer !== "no") return undefined;
    return { type: "rsvp", event: c.event, answer: c.answer };
  }
  if (c.type === "status") {
    if (!onlyKnown(c, KEYS.status)) return undefined;
    if (typeof c.status !== "string" || !c.status || c.status.length > 200) return undefined;
    if (typeof c.owner !== "string" || !c.owner || c.owner.length > 64) return undefined;
    if (c.kind !== "text" && c.kind !== "image" && c.kind !== "video") return undefined;
    if (c.preview !== undefined && (typeof c.preview !== "string" || Array.from(c.preview).length > STATUS_PREVIEW_MAX)) return undefined;
    let thumb: string | undefined;
    if (c.thumb !== undefined && c.thumb !== "") {
      if (typeof c.thumb !== "string" || c.thumb.length > STATUS_THUMB_MAX_B64 || !/^[A-Za-z0-9+/]+=*$/.test(c.thumb)) return undefined;
      thumb = c.thumb;
    }
    let emoji: string | undefined;
    if (c.emoji !== undefined && c.emoji !== "") {
      if (!(STATUS_REACTIONS as readonly unknown[]).includes(c.emoji)) return undefined;
      emoji = c.emoji as string;
    }
    return { type: "status", status: c.status, owner: c.owner, kind: c.kind, preview: (c.preview as string | undefined) ?? "", ...(thumb ? { thumb } : {}), ...(emoji ? { emoji } : {}) };
  }
  return undefined;
}

/** Validates a card from a decrypted payload or the server; anything else is dropped. */
export function parseCard(raw: unknown): Card | undefined {
  if (!raw || typeof raw !== "object") return undefined;
  const c = raw as Record<string, unknown>;
  if (c.type === "location") {
    const lat = Number(c.lat), lng = Number(c.lng);
    if (!Number.isFinite(lat) || !Number.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) return undefined;
    const acc = Number(c.acc);
    return { type: "location", lat, lng, acc: Number.isFinite(acc) && acc > 0 ? Math.min(acc, 100000) : undefined, label: str(c.label, 200) || undefined };
  }
  if (c.type === "contact") {
    const name = str(c.name, 100);
    const phone = str(c.phone, 40) || undefined, email = str(c.email, 254) || undefined;
    if (!name || (!phone && !email)) return undefined;
    return { type: "contact", name, phone, email };
  }
  return validateN58Card(raw);
}

/** Cards that exist only inside end-to-end encrypted messages. */
export const isN58Card = (c: Card | undefined): c is EventCard | RsvpCard | StatusCard =>
  !!c && (c.type === "event" || c.type === "rsvp" || c.type === "status");

/** Short label for chat-list previews, reply quotes and starred lists. */
export function cardLabel(c: Card): string {
  switch (c.type) {
    case "location": return "📍 " + (c.label || "Location");
    case "contact": return "👤 " + c.name;
    case "event": return "📅 " + c.title;
    case "rsvp": return RSVP_LABELS[c.answer];
    case "status": return c.emoji ? `Reacted ${c.emoji} to status` : "Replied to status";
  }
}

/** Chat-list preview for a card message: RSVPs name who answered ("Sam: Going"). */
export function cardPreview(c: Card, text: string, who: string): string {
  if (c.type === "rsvp") return `${who}: ${RSVP_LABELS[c.answer]}`;
  if (c.type === "status") return text || cardLabel(c);
  return text || cardLabel(c);
}

export const coords = (c: LocationCard) => `${c.lat.toFixed(5)}, ${c.lng.toFixed(5)}`;

/** Opens the place on OpenStreetMap (only when the user taps the link). */
export const mapsUrl = (c: LocationCard) =>
  `https://www.openstreetmap.org/?mlat=${c.lat}&mlon=${c.lng}#map=17/${c.lat}/${c.lng}`;

/** Fired by a contact card's Message button; the app opens that chat. */
export const OPEN_CHAT = "bliss:open-chat";
/** Asks the open app to send a card into a chat: detail is SendCardRequest. */
export const SEND_CARD = "bliss:send-card";
/** The listener sets `handled` synchronously and later calls `resolve`. */
export type SendCardRequest = { chatId: string; text: string; card: Card; resolve: (sent: boolean) => void; handled: boolean };
/** Asks the status list to open a status (detail: { status, owner }). */
export const OPEN_STATUS = "bliss:open-status";

/** Sends a card through the app's normal encrypted send path. */
export function requestCardSend(chatId: string, card: Card, text = ""): Promise<boolean> {
  return new Promise(resolve => {
    const detail: SendCardRequest = { chatId, text, card, resolve, handled: false };
    window.dispatchEvent(new CustomEvent<SendCardRequest>(SEND_CARD, { detail }));
    if (!detail.handled) resolve(false);
  });
}

// ---- Events ----

/** Unix seconds for a local date ("2026-12-31") and optional time ("19:30").
 * All-day events use local midnight of that day. */
export function localEventTime(date: string, time?: string): number | undefined {
  const d = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  if (!d) return undefined;
  const t = time ? /^(\d{2}):(\d{2})$/.exec(time) : null;
  if (time && !t) return undefined;
  const at = new Date(Number(d[1]), Number(d[2]) - 1, Number(d[3]), t ? Number(t[1]) : 0, t ? Number(t[2]) : 0, 0, 0);
  const s = Math.floor(at.getTime() / 1000);
  return Number.isFinite(s) && s > 0 ? s : undefined;
}

/** Builds an event card from the attach-menu form; returns an error message instead when invalid. */
export function buildEventCard(form: { title: string; date: string; allDay: boolean; start?: string; end?: string; place?: string; note?: string }): EventCard | string {
  const title = form.title.trim();
  if (!title) return "Add a title.";
  if (title.length > EVENT_LIMITS.title) return `Keep the title under ${EVENT_LIMITS.title} characters.`;
  if ((form.place?.trim().length ?? 0) > EVENT_LIMITS.place) return `Keep the place under ${EVENT_LIMITS.place} characters.`;
  if ((form.note?.trim().length ?? 0) > EVENT_LIMITS.note) return `Keep the note under ${EVENT_LIMITS.note} characters.`;
  if (!form.allDay && !form.start) return "Choose a start time or All day.";
  const start = localEventTime(form.date, form.allDay ? undefined : form.start);
  if (!start) return "Choose a date.";
  let end: number | undefined;
  if (!form.allDay && form.end) {
    end = localEventTime(form.date, form.end);
    if (!end || end <= start) return "The end time must be after the start.";
  }
  const card = validateN58Card({ type: "event", title, start, end, allDay: form.allDay, place: form.place, note: form.note });
  return card?.type === "event" ? card : "Check the event details.";
}

/** When an event is over: its end, the end of its day (all day), or its start. */
export function eventEnded(c: EventCard, nowSeconds = Date.now() / 1000): boolean {
  const over = c.end ?? (c.allDay ? c.start + 86400 : c.start);
  return nowSeconds >= over;
}

/** Date and time in the viewer's locale. */
export function eventWhen(c: EventCard, locale?: string): string {
  const day = new Intl.DateTimeFormat(locale, { weekday: "short", day: "numeric", month: "short", year: "numeric" });
  const time = new Intl.DateTimeFormat(locale, { hour: "numeric", minute: "2-digit" });
  const start = new Date(c.start * 1000);
  if (c.allDay) return `${day.format(start)} · All day`;
  const end = c.end ? new Date(c.end * 1000) : null;
  return `${day.format(start)} · ${time.format(start)}${end ? " – " + time.format(end) : ""}`;
}

export type RsvpSummary = { going: number; maybe: number; no: number; mine?: RsvpAnswer };
type RsvpMessage = { id: string; isOwn: boolean; authorId?: string; author?: string; sentAt?: number; deleted?: boolean; card?: Card };

const later = (a: RsvpMessage, b: RsvpMessage) => {
  if (/^\d+$/.test(a.id) && /^\d+$/.test(b.id)) return BigInt(a.id) > BigInt(b.id);
  return (a.sentAt ?? 0) >= (b.sentAt ?? 0);
};

/** Counts RSVPs per event; the latest answer per person per event wins. */
export function aggregateRsvps(messages: readonly RsvpMessage[]): Map<string, RsvpSummary> {
  const latest = new Map<string, Map<string, RsvpMessage>>();
  for (const m of messages) {
    if (m.deleted || m.card?.type !== "rsvp") continue;
    const who = m.isOwn ? "me" : m.authorId || m.author || "peer";
    const byPerson = latest.get(m.card.event) ?? new Map<string, RsvpMessage>();
    const previous = byPerson.get(who);
    if (!previous || later(m, previous)) byPerson.set(who, m);
    latest.set(m.card.event, byPerson);
  }
  const out = new Map<string, RsvpSummary>();
  for (const [event, byPerson] of latest) {
    const summary: RsvpSummary = { going: 0, maybe: 0, no: 0 };
    for (const [who, m] of byPerson) {
      const answer = (m.card as RsvpCard).answer;
      summary[answer]++;
      if (who === "me") summary.mine = answer;
    }
    out.set(event, summary);
  }
  return out;
}

/** "2 going · 1 maybe" (empty when nobody answered). */
export function rsvpCounts(s: RsvpSummary | undefined): string {
  if (!s) return "";
  return [s.going && `${s.going} going`, s.maybe && `${s.maybe} maybe`, s.no && `${s.no} can't go`].filter(Boolean).join(" · ");
}

const icsText = (s: string) => s.replace(/\\/g, "\\\\").replace(/;/g, "\\;").replace(/,/g, "\\,").replace(/\r?\n/g, "\\n");
const pad = (n: number) => String(n).padStart(2, "0");
const icsUtc = (s: number) => { const d = new Date(s * 1000); return `${d.getUTCFullYear()}${pad(d.getUTCMonth() + 1)}${pad(d.getUTCDate())}T${pad(d.getUTCHours())}${pad(d.getUTCMinutes())}${pad(d.getUTCSeconds())}Z`; };
const icsDate = (d: Date) => `${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}`;
/** Folds content lines at 75 octets (RFC 5545 §3.1). */
function fold(line: string): string {
  const bytes = new TextEncoder();
  if (bytes.encode(line).length <= 75) return line;
  const out: string[] = [];
  let current = "";
  for (const ch of line) {
    if (bytes.encode(current + ch).length > (out.length ? 74 : 75)) { out.push(current); current = ""; }
    current += ch;
  }
  out.push(current);
  return out.join("\r\n ");
}

/** An iCalendar file for "Add to calendar". */
export function eventIcs(c: EventCard, uid: string, nowSeconds = Math.floor(Date.now() / 1000)): string {
  const lines = ["BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Bliss//Chat event//EN", "CALSCALE:GREGORIAN", "BEGIN:VEVENT",
    `UID:${uid.replace(/[^A-Za-z0-9@._-]/g, "")}@bliss`, `DTSTAMP:${icsUtc(nowSeconds)}`];
  if (c.allDay) {
    const start = new Date(c.start * 1000);
    const last = new Date((c.end ?? c.start) * 1000);
    const after = new Date(last.getFullYear(), last.getMonth(), last.getDate() + 1);
    lines.push(`DTSTART;VALUE=DATE:${icsDate(start)}`, `DTEND;VALUE=DATE:${icsDate(after)}`);
  } else {
    lines.push(`DTSTART:${icsUtc(c.start)}`);
    if (c.end) lines.push(`DTEND:${icsUtc(c.end)}`);
  }
  lines.push(`SUMMARY:${icsText(c.title)}`);
  if (c.place) lines.push(`LOCATION:${icsText(c.place)}`);
  if (c.note) lines.push(`DESCRIPTION:${icsText(c.note)}`);
  lines.push("END:VEVENT", "END:VCALENDAR");
  return lines.map(fold).join("\r\n") + "\r\n";
}

/** A safe file name for the .ics download. */
export const icsFileName = (c: EventCard) => (c.title.replace(/[^\p{L}\p{N} _-]+/gu, "").trim().slice(0, 60) || "event") + ".ics";

// ---- Status replies ----

/** The server has no status id: a status is its author plus its creation time
 * (posting replaces the previous one). */
export const statusId = (owner: string, created: number) => `${owner}:${created}`;

export function statusReplyCard(input: { owner: string; created: number; kind: StatusKind; preview?: string; thumb?: string; emoji?: string }): StatusCard | undefined {
  const preview = Array.from((input.preview ?? "").replace(/\s+/g, " ").trim()).slice(0, STATUS_PREVIEW_MAX).join("");
  const card = validateN58Card({ type: "status", status: statusId(input.owner, input.created), owner: input.owner, kind: input.kind, preview, thumb: input.thumb, emoji: input.emoji });
  return card?.type === "status" ? card : undefined;
}
