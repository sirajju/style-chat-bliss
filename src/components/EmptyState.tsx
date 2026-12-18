import { Archive, Lock, MessageSquarePlus, Search, SearchX } from "lucide-react";
import { Button } from "@/components/ui/button";

type Props =
  | { kind: "search"; query: string; onClear?: () => void }
  | { kind: "welcome"; onStartChat?: () => void }
  | { kind: "archived" };

/** What the chat list shows when it has nothing to list. */
export const EmptyState = (props: Props) => {
  if (props.kind === "search") {
    return (
      <div className="flex flex-col items-center px-6 py-12 text-center">
        <span className="mb-4 grid h-14 w-14 place-items-center rounded-full bg-muted text-muted-foreground"><SearchX className="h-7 w-7" aria-hidden="true" /></span>
        <h3 className="font-semibold text-foreground">No chats match “{props.query}”</h3>
        <p className="mt-1.5 max-w-xs text-sm leading-relaxed text-muted-foreground">Search looks at names and the latest message in each chat.</p>
        {props.onClear && <Button variant="outline" size="sm" className="mt-4" onClick={props.onClear}>Clear search</Button>}
      </div>
    );
  }
  if (props.kind === "archived") {
    return (
      <div className="flex flex-col items-center px-6 py-12 text-center">
        <span className="mb-4 grid h-14 w-14 place-items-center rounded-full bg-muted text-muted-foreground"><Archive className="h-7 w-7" aria-hidden="true" /></span>
        <h3 className="font-semibold text-foreground">All your chats are archived</h3>
        <p className="mt-1.5 max-w-xs text-sm leading-relaxed text-muted-foreground">Open Archived above to find them, or start a new chat.</p>
      </div>
    );
  }
  return (
    <div className="mx-2 mt-4 rounded-2xl border border-emerald-200/70 bg-gradient-to-br from-emerald-50 to-teal-50 p-5 text-center dark:border-emerald-900/60 dark:from-emerald-950/40 dark:to-teal-950/30">
      <span className="mx-auto mb-3 grid h-12 w-12 place-items-center rounded-2xl bg-emerald-600 text-white shadow-md shadow-emerald-600/25"><MessageSquarePlus className="h-6 w-6" aria-hidden="true" /></span>
      <h3 className="font-semibold text-foreground">No chats yet</h3>
      <p className="mt-1.5 text-sm leading-relaxed text-muted-foreground">Find a friend by the email they signed up with and say hello.</p>
      {props.onStartChat && (
        <Button className="mt-4 w-full gap-2 bg-emerald-600 text-white hover:bg-emerald-700" onClick={props.onStartChat}>
          <Search className="h-4 w-4" aria-hidden="true" />Find a friend
        </Button>
      )}
      <p className="mt-4 flex items-center justify-center gap-1.5 text-xs text-muted-foreground"><Lock className="h-3.5 w-3.5" aria-hidden="true" />You can turn on end-to-end encryption in any chat.</p>
    </div>
  );
};
