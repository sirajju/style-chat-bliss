/** A shared location or contact. Inside encrypted messages it is payload field `c`. */
export type LocationCard = { type: "location"; lat: number; lng: number; acc?: number; label?: string };
export type ContactCard = { type: "contact"; name: string; phone?: string; email?: string };
export type Card = LocationCard | ContactCard;

const str = (v: unknown, max: number) => typeof v === "string" && v.trim().length <= max ? v.trim() : undefined;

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
  return undefined;
}

export function cardLabel(c: Card): string {
  return c.type === "location" ? "📍 " + (c.label || "Location") : "👤 " + c.name;
}

export const coords = (c: LocationCard) => `${c.lat.toFixed(5)}, ${c.lng.toFixed(5)}`;

/** Opens the place on OpenStreetMap (only when the user taps the link). */
export const mapsUrl = (c: LocationCard) =>
  `https://www.openstreetmap.org/?mlat=${c.lat}&mlon=${c.lng}#map=17/${c.lat}/${c.lng}`;

/** Fired by a contact card's Message button; the app opens that chat. */
export const OPEN_CHAT = "bliss:open-chat";
