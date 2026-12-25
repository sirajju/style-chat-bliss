import { readZip } from "./zip";
import { cardLabel, parseCard } from "./cards";

export async function readArchive(blob: Blob) {
  const files = await readZip(blob);
  const chats = [];
  for (const [path, file] of files) {
    if (!/^([^/]+\/)?chat\.json$/.test(path)) continue;
    const data = JSON.parse(await file.text());
    if (
      data?.app !== "Bliss" ||
      data.version !== 1 ||
      typeof data.chat?.name !== "string" ||
      !Array.isArray(data.messages) ||
      data.messages.length > 50000
    )
      throw Error();
    const folder = path.slice(0, -9);
    const messages = data.messages.map((m: Record<string, unknown>) => {
      if (typeof m?.time !== "string" || !Number.isFinite(Date.parse(m.time)))
        throw Error();
      const card = parseCard(m.card);
      const details =
        card?.type === "contact"
          ? [card.name, card.email, card.phone].filter(Boolean).join(" · ")
          : card?.type === "location"
            ? [card.label, card.lat, card.lng]
                .filter((v) => v != null)
                .join(" · ")
            : card
              ? cardLabel(card)
              : "";
      const attachment =
        typeof m.file === "string" && /^media\/[^/]+$/.test(m.file)
          ? m.file
          : "";
      const text =
        typeof m.text === "string"
          ? m.text
          : typeof m.system === "string"
            ? m.system
            : "";
      return {
        time: m.time,
        sender: typeof m.sender === "string" ? m.sender : "",
        text: m.deleted
          ? "Deleted message"
          : [text, details].filter(Boolean).join("\n") ||
            (!attachment ? "Media omitted" : ""),
        name: attachment.slice(6),
        blob: attachment ? files.get(folder + attachment) : undefined,
      };
    });
    chats.push({
      name: data.chat.name as string,
      messages: messages as {
        time: string;
        sender: string;
        text: string;
        name: string;
        blob?: Blob;
      }[],
    });
  }
  if (!chats.length) throw Error();
  return chats;
}

type Archive = { salt: Uint8Array; iv: Uint8Array; data: ArrayBuffer };
async function derive(password: string, salt: Uint8Array) {
  const raw = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(password),
    "PBKDF2",
    false,
    ["deriveKey"],
  );
  return crypto.subtle.deriveKey(
    { name: "PBKDF2", iterations: 600000, hash: "SHA-256", salt },
    raw,
    { name: "AES-GCM", length: 256 },
    false,
    ["encrypt", "decrypt"],
  );
}
export async function seal(file: Blob, password: string): Promise<Archive> {
  const salt = crypto.getRandomValues(new Uint8Array(16)),
    iv = crypto.getRandomValues(new Uint8Array(12));
  const key = await derive(password, salt);
  return {
    salt,
    iv,
    data: await crypto.subtle.encrypt(
      { name: "AES-GCM", iv },
      key,
      await file.arrayBuffer(),
    ),
  };
}
export async function unlock(archive: Archive, password: string) {
  const key = await derive(password, archive.salt);
  return readArchive(
    new Blob([
      await crypto.subtle.decrypt(
        { name: "AES-GCM", iv: archive.iv },
        key,
        archive.data,
      ),
    ]),
  );
}
export async function archiveStore(
  owner: string,
  action: "get" | "save" | "delete" | "exists",
  value?: Archive,
) {
  return new Promise<Archive | undefined | number>((resolve, reject) => {
    const req = indexedDB.open("bliss-imports", 1);
    req.onupgradeneeded = () => req.result.createObjectStore("archives");
    req.onerror = () => reject(req.error);
    req.onsuccess = () => {
      const db = req.result;
      const tx = db.transaction(
        "archives",
        action === "get" || action === "exists" ? "readonly" : "readwrite",
      );
      const store = tx.objectStore("archives");
      const op =
        action === "save"
          ? store.put(value, owner)
          : action === "delete"
            ? store.delete(owner)
            : action === "exists"
              ? store.count(owner)
              : store.get(owner);
      tx.oncomplete = () => {
        db.close();
        resolve(
          action === "save" || action === "delete" ? undefined : op.result,
        );
      };
      tx.onabort = () => {
        db.close();
        reject(tx.error);
      };
    };
  });
}
