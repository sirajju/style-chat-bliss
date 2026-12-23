type StatusMetadata = { author: string; created: number; own: boolean };

/** Status expires after 24 hours; only the server-authorized list is inspected. */
export function activeStatus(item: unknown, now: number): item is StatusMetadata {
  if (!item || typeof item !== "object") return false;
  const { author, created, own } = item as Partial<StatusMetadata>;
  return typeof author === "string" && !!author && typeof own === "boolean" &&
    typeof created === "number" && Number.isFinite(created) && created > now - 86400;
}
export function activePeerStatusCount(items: unknown[], now: number) {
  return new Set(items.filter(item => activeStatus(item, now) && !item.own).map(item => (item as StatusMetadata).author)).size;
}
