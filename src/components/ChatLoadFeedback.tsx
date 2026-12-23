import { AlertCircle, RotateCw } from "lucide-react";
import { Button } from "@/components/ui/button";
import type { LoadState } from "@/lib/chat-load-state";

type Props = {
  state: LoadState;
  kind: "chats" | "history";
  onRetry: () => void;
  /** An optional secondary presentation must not announce a duplicate status. */
  announce?: boolean;
  compact?: boolean;
};

/** The skeleton carries no private content and is never an empty-state substitute. */
export function ChatLoadFeedback({ state, kind, onRetry, announce = true, compact = false }: Props) {
  const chats = kind === "chats";
  const label = chats ? "chats" : "messages";
  if (state.failed) {
    return (
      <div data-chat-load={state.hasSnapshot ? "stale" : "error"} data-load-kind={kind}
        className={`mx-auto w-full max-w-md rounded-xl border border-border bg-card/95 p-3 text-sm text-foreground ${compact ? "my-2" : "my-4 sm:p-4"}`}>
        <div className="flex items-start gap-2">
          <AlertCircle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-muted-foreground" />
          <div className="min-w-0 flex-1" role={announce ? "status" : undefined}>
            <p className="font-medium">{state.hasSnapshot ? `Couldn’t refresh ${label}` : `Couldn’t load ${label}`}</p>
            <p className="mt-1 text-muted-foreground">{state.hasSnapshot ? "Showing the last loaded data. Retry to update." : "Check your connection and try again."}</p>
          </div>
          <Button variant="outline" size="sm" className="h-9 shrink-0 gap-1.5" disabled={state.pending} onClick={onRetry} aria-label={`Retry loading ${label}`}>
            <RotateCw className={`h-3.5 w-3.5 ${state.pending ? "motion-safe:animate-spin" : ""}`} aria-hidden="true" />
            {state.pending ? "Retrying…" : "Retry"}
          </Button>
        </div>
      </div>
    );
  }
  if (state.hasSnapshot) return null;
  return (
    <div data-chat-load="loading" data-load-kind={kind} className="w-full px-2 py-4">
      <p role={announce ? "status" : undefined} className="mb-4 text-center text-sm text-muted-foreground">Loading {label}…</p>
      <div aria-hidden="true" className="space-y-3 motion-safe:animate-pulse">
        {Array.from({ length: chats ? 5 : 4 }, (_, index) => chats ? (
          <div key={index} className="flex items-center gap-3 rounded-xl px-2 py-2">
            <div className="h-11 w-11 shrink-0 rounded-full bg-muted" />
            <div className="min-w-0 flex-1 space-y-2">
              <div className="h-3 w-1/2 rounded-full bg-muted" />
              <div className="h-2.5 w-3/4 rounded-full bg-muted/80" />
            </div>
          </div>
        ) : (
          <div key={index} className={`flex ${index % 2 ? "justify-end" : "justify-start"}`}>
            <div className={`h-10 max-w-[75%] rounded-2xl bg-card/90 border border-border ${index % 2 ? "w-2/5" : "w-3/5"}`} />
          </div>
        ))}
      </div>
    </div>
  );
}
