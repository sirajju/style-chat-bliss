import { CallHistory } from "./CallHistory";

/** The Calls tab: who called, when, and a button to call back. */
export function CallsPanel({ preview }: { preview: boolean }) {
  return (
    <div className="flex min-h-0 min-w-0 flex-1 flex-col overflow-hidden">
      <h1 className="shrink-0 px-5 pb-2 pt-5 text-2xl font-bold tracking-tight sm:px-8">Calls</h1>
      <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain px-3 pb-28 pt-2 sm:px-8 md:pb-8">
        <div className="mx-auto max-w-2xl">
          {preview ? <p className="bliss-group px-5 py-8 text-center text-sm text-muted-foreground">Sign in to see your calls.</p> : <CallHistory />}
        </div>
      </div>
    </div>
  );
}
