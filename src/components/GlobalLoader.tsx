/** Mirrors the first-paint HTML startup shell, including its original Bliss
 * mark and indeterminate progress indicator. No simulated percentage or delay. */
export default function GlobalLoader({ loadingText = "Preparing Bliss…" }: { loadingText?: string }) {
  return (
    <div className="bliss-startup" data-bliss-startup="true" role="status" aria-live="polite">
      <div className="bliss-startup-inner">
        <img className="bliss-startup-mark" src="/favicon.svg" alt="" width={64} height={64} />
        <p className="bliss-startup-name">Bliss</p>
        <div className="bliss-startup-track" aria-hidden="true"><span /></div>
        <p className="bliss-startup-label">{loadingText}</p>
      </div>
    </div>
  );
}
