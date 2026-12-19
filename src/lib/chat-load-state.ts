/** An empty snapshot is meaningful only after a successful response/decryption. */
export type LoadState = Readonly<{ hasSnapshot: boolean; pending: boolean; failed: boolean }>;
export const initialLoad: LoadState = { hasSnapshot: false, pending: true, failed: false };
export const readyLoad: LoadState = { hasSnapshot: true, pending: false, failed: false };

export function beginLoad(previous: LoadState): LoadState {
  return previous.pending ? previous : { ...previous, pending: true };
}

export function failLoad(previous: LoadState): LoadState {
  return { hasSnapshot: previous.hasSnapshot, pending: false, failed: true };
}

/** Keep confirmed rows during refreshes, but never assert an empty result on failure. */
export function canShowEmpty(state: LoadState): boolean {
  return state.hasSnapshot && !state.failed;
}

/** A stale response must never overwrite a more recent request for the same resource. */
export function createLatestRequests() {
  let sequence = 0;
  const latest = new Map<string, number>();
  return {
    begin(key: string) {
      const token = ++sequence;
      latest.set(key, token);
      return token;
    },
    current(key: string, token: number) { return latest.get(key) === token; },
    cancel(key: string) { latest.delete(key); },
    invalidate() { latest.clear(); },
  };
}
