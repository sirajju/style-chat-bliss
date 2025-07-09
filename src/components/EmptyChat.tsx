
export function EmptyChat() {
  return (
    <div className="flex-1 flex items-center justify-center bg-gradient-to-br from-background via-muted/20 to-accent/20">
      <div className="text-center">
        <div className="w-24 h-24 bg-gradient-to-br from-emerald-100 to-teal-100 dark:from-emerald-900/50 dark:to-teal-900/50 rounded-full flex items-center justify-center mx-auto mb-4">
          <svg className="w-12 h-12 text-emerald-600 dark:text-emerald-400" fill="currentColor" viewBox="0 0 24 24">
            <path d="M20 2H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h4l4 4 4-4h4c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2z"/>
          </svg>
        </div>
        <h3 className="text-xl font-semibold text-foreground mb-2">Welcome to StyleChat</h3>
        <p className="text-muted-foreground">Select a chat to start messaging</p>
      </div>
    </div>
  );
}
