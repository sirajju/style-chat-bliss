import { AlertCircle, AlignLeft, Mail, MapPin, Phone, RotateCw, User } from "lucide-react";
import type { MouseEvent } from "react";
import { Button } from "@/components/ui/button";
import type { ProfileLoadState } from "@/lib/own-profile";

type Props = {
  state: ProfileLoadState;
  onRetry: (event: MouseEvent<HTMLButtonElement>) => void;
  compact?: boolean;
  editing?: boolean;
};

/** Mirrors the real identity/field hierarchy without fetching or showing private data. */
export function ProfileLoadFeedback({ state, onRetry, compact = false, editing = false }: Props) {
  if (state.phase === "ready") return null;
  const retrying = state.phase === "retrying";
  if (state.phase === "error" || retrying) {
    return (
      <div data-profile-load={state.phase} data-profile-layout={compact ? "summary" : "full"}
        className={compact ? "w-full" : "mx-auto w-full max-w-3xl"}>
        <div className="flex flex-wrap items-start gap-3 rounded-xl border border-border bg-card p-4">
          <AlertCircle aria-hidden="true" className="mt-0.5 h-5 w-5 shrink-0 text-muted-foreground" />
          <div role="status" className="min-w-[10rem] flex-1 space-y-1 text-sm">
            <p className="font-semibold text-foreground">{retrying ? "Retrying profile…" : "Couldn’t load your profile"}</p>
            <p className="text-muted-foreground">{retrying ? "Waiting for a response." : "Check your connection and try again."}</p>
          </div>
          <Button type="button" variant="outline" aria-label="Retry loading profile"
            aria-disabled={retrying} onClick={retrying ? undefined : onRetry}
            className="h-11 shrink-0 gap-2 aria-disabled:cursor-wait aria-disabled:opacity-60">
            <RotateCw aria-hidden="true" className={retrying ? "motion-safe:animate-spin" : ""} />
            {retrying ? "Retrying…" : "Retry"}
          </Button>
        </div>
      </div>
    );
  }

  if (compact) return (
    <div data-profile-load="loading" data-profile-layout="summary" className="w-full">
      <p role="status" className="sr-only">Loading profile…</p>
      <div aria-hidden="true" className="flex min-w-0 items-center gap-4 motion-safe:animate-pulse">
        <div className="h-16 w-16 shrink-0 rounded-full bg-muted" />
        <div className="min-w-0 flex-1 space-y-3">
          <div className="h-5 w-2/3 max-w-48 rounded-md bg-muted" />
          <div className="h-3 w-5/6 max-w-64 rounded-full bg-muted" />
        </div>
      </div>
    </div>
  );

  return (
    <div data-profile-load="loading" data-profile-layout="full" className="mx-auto w-full max-w-3xl space-y-4">
      <p role="status" className="sr-only">Loading profile…</p>
      <div aria-hidden="true" className="bliss-profile-form motion-safe:animate-pulse space-y-4" data-editing={editing}>
        <div className={`bliss-profile-identity flex flex-wrap items-center gap-5 border-b border-border pb-4 ${editing ? "justify-center" : ""}`}>
          <div className="h-28 w-28 shrink-0 rounded-full bg-muted sm:h-32 sm:w-32" />
          {!editing && <div className="min-w-[10rem] flex-1 space-y-3">
            <div className="h-7 w-2/3 max-w-56 rounded-md bg-muted" />
            <div className="h-10 w-28 rounded-lg bg-muted" />
          </div>}
        </div>
        <div className="bliss-profile-fields divide-y divide-border">
          {(editing ? [User, AlignLeft, Phone, MapPin, Mail] : [AlignLeft, Phone, MapPin, Mail]).map((Icon, index) => (
            <div key={index} className="flex min-w-0 gap-4 py-3">
              <Icon className="mt-0.5 h-[18px] w-[18px] shrink-0 text-muted-foreground" />
              <div className="min-w-0 flex-1 space-y-2">
                <div className="h-3 w-20 rounded-full bg-muted" />
                <div className={`${editing ? "h-10 w-full rounded-md border border-border" : "h-4 w-2/3 max-w-64 rounded-full"} bg-muted`} />
              </div>
            </div>
          ))}
        </div>
        <div className="bliss-profile-footer h-3 w-4/5 max-w-sm rounded-full bg-muted" />
      </div>
    </div>
  );
}
