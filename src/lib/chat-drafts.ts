export interface ChatDraft {
  text: string;
  replyId?: string;
}

const accountKey = "bliss.chat-drafts.v1";
const previewKey = "bliss.preview-drafts.v1";

export function clearAccountDrafts() {
  try {
    sessionStorage.removeItem(accountKey);
  } catch {
    // Storage can be disabled by the browser.
  }
}

export function readDrafts(owner: string | null) {
  const drafts = new Map<string, ChatDraft>();
  try {
    const raw = sessionStorage.getItem(owner ? accountKey : previewKey);
    if (!raw) return drafts;
    const saved = JSON.parse(raw);
    if (saved?.owner !== owner || !Array.isArray(saved.entries)) return drafts;
    for (const entry of saved.entries) {
      if (!Array.isArray(entry)) continue;
      const [id, draft] = entry;
      if (typeof id !== "string" || typeof draft?.text !== "string") continue;
      if (draft.replyId !== undefined && typeof draft.replyId !== "string") continue;
      drafts.set(id, { text: draft.text, replyId: draft.replyId });
    }
  } catch {
    // A damaged entry must not prevent the chat list from opening.
  }
  return drafts;
}

export function saveDrafts(owner: string | null, drafts: Map<string, ChatDraft>) {
  const key = owner ? accountKey : previewKey;
  try {
    if (drafts.size) {
      sessionStorage.setItem(key, JSON.stringify({ owner, entries: [...drafts] }));
    } else {
      sessionStorage.removeItem(key);
    }
  } catch {
    // Avoid restoring stale or already sent text after a quota error.
    try {
      sessionStorage.removeItem(key);
    } catch {
      // Drafts remain available in memory.
    }
  }
}
