/** Benchmark-only checks, deliberately independent of the rendered child count. */
export function verifySequence<T>(expected: readonly T[], actual: readonly T[], label: string): void {
  if (expected.length !== actual.length) throw new Error(`${label}: expected ${expected.length}, found ${actual.length}`);
  const mismatch = expected.findIndex((value, i) => value !== actual[i]);
  if (mismatch !== -1) throw new Error(`${label}: mismatch at ${mismatch}`);
}

/** Bound every readiness phase, even a decode() promise that never settles. */
export function withinDeadline<T>(work: Promise<T>, milliseconds: number, signal?: AbortSignal): Promise<T> {
  return new Promise((resolve, reject) => {
    const onAbort = () => finish(() => reject(new Error("readiness cancelled")));
    const timer = setTimeout(() => finish(() => reject(new Error("readiness deadline exceeded"))), milliseconds);
    const finish = (settle: () => void) => {
      clearTimeout(timer);
      signal?.removeEventListener("abort", onAbort);
      settle();
    };
    signal?.addEventListener("abort", onAbort, { once: true });
    work.then(value => finish(() => resolve(value)), err => finish(() => reject(err)));
    if (signal?.aborted) onAbort();
    else if (milliseconds <= 0) finish(() => reject(new Error("readiness deadline exceeded")));
  });
}
