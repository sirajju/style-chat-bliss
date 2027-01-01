import type { ReactNode } from "react";
import { Lock } from "lucide-react";

type Props = {
  loadingText?: string;
  /** 0..1: a real download's progress (WhatsApp Web style), shown with its percentage. */
  progress?: number;
  /** Shown instead of the progress bar, e.g. a failure with its actions. */
  children?: ReactNode;
};

/** Mirrors the first-paint HTML startup shell, including its original Bliss
 * mark and indeterminate progress indicator. No simulated percentage or delay:
 * a percentage appears only for a measured download. */
export default function GlobalLoader({ loadingText = "Preparing Bliss…", progress, children }: Props) {
  const measured = typeof progress === "number" && Number.isFinite(progress);
  const percent = measured ? Math.max(0, Math.min(100, Math.floor(progress * 100))) : 0;
  return (
    <div className="bliss-startup" data-bliss-startup="true" role="status" aria-live="polite">
      <div className="bliss-startup-inner">
        <img className="bliss-startup-mark" src="/bliss-mark.svg" alt="" width={64} height={64} />
        {measured || children ? <p className="bliss-startup-label" style={{ fontSize: 17, color: "var(--bliss-start-fg)" }}>
          {loadingText}{measured && <span style={{ marginLeft: 8, fontVariantNumeric: "tabular-nums", color: "var(--bliss-start-muted)" }}>{percent}%</span>}
        </p> : <p className="bliss-startup-name">Bliss</p>}
        {children ?? (measured
          ? <div className="bliss-startup-track" role="progressbar" aria-label={loadingText} aria-valuemin={0} aria-valuemax={100} aria-valuenow={percent}>
              <span style={{ width: `${percent}%`, animation: "none", transform: "none", transition: "width .3s ease-out" }} />
            </div>
          : <div className="bliss-startup-track" aria-hidden="true"><span /></div>)}
        {measured || children
          ? <p className="bliss-startup-label" style={{ fontSize: 12, display: "inline-flex", alignItems: "center", gap: 4 }}><Lock size={11} aria-hidden="true" />End-to-end encrypted</p>
          : <p className="bliss-startup-label">{loadingText}</p>}
      </div>
    </div>
  );
}
