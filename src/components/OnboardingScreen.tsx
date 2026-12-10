import { MessagesSquare, SquarePen } from 'lucide-react';
import { Button } from '@/components/ui/button';

export function OnboardingScreen({ onStartChat }: { onStartChat: () => void }) {
  return (
    <section className="flex min-h-0 flex-1 overflow-y-auto bg-background px-6 text-center">
      <div className="m-auto max-w-sm py-8">
        <div className="mx-auto mb-5 flex h-16 w-16 items-center justify-center rounded-2xl bg-teal-100 text-teal-800 dark:bg-teal-950 dark:text-teal-200">
          <MessagesSquare className="h-8 w-8" aria-hidden="true" />
        </div>
        <h1 className="text-2xl font-semibold tracking-tight">Your conversations</h1>
        <p className="mt-2 text-sm leading-6 text-muted-foreground">
          Open a chat from the conversation list or start a new one.
        </p>
        <Button onClick={onStartChat} className="mt-6 gap-2 bg-teal-700 text-white hover:bg-teal-800">
          <SquarePen className="h-4 w-4" aria-hidden="true" />
          Start a conversation
        </Button>
      </div>
    </section>
  );
}
