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

/** Only the first unresolved snapshot is covered by the full preparation screen.
 * Failure/retry immediately exposes the normal retry UI; background refreshes
 * never return to the startup screen. */
export function needsPreparation(state: LoadState): boolean {
  return !state.hasSnapshot && state.pending && !state.failed;
}

/** Keep confirmed rows during refreshes, but never assert an empty result on failure. */
export function canShowEmpty(state: LoadState): boolean {
  return state.hasSnapshot && !state.failed;
}

/** A stalled local key/preview preparation must not trap the whole app
 * behind its startup screen. This bounds UI waiting, not crypto work: the
 * late operation is never published by the timed-out caller. */
export function withPreparationDeadline<T>(work: Promise<T>, milliseconds = 45000): Promise<T> {
  return new Promise((resolve, reject) => {
    const deadline = setTimeout(() => reject(new Error("Chat preparation timed out")), milliseconds);
    work.then(value => { clearTimeout(deadline); resolve(value); }, error => { clearTimeout(deadline); reject(error); });
  });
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
