import { cn } from "@/lib/utils";

/** The Bliss mark, the same one as on the phone. */
export function BlissMark({ className }: { className?: string }) {
  return <img src="/bliss-mark.svg" alt="Bliss" className={cn("h-10 w-10 shrink-0", className)} />;
}

/** Mark plus the word "Bliss", with an optional line under it. */
export function BlissLogo({ className, markClassName, subtitle }: { className?: string; markClassName?: string; subtitle?: string }) {
  return (
    <span className={cn("inline-flex items-center gap-2.5", className)}>
      <BlissMark className={markClassName} />
      <span className="leading-tight">
        <span className="block text-xl font-bold tracking-tight text-foreground">Bliss</span>
        {subtitle && <span className="block text-xs font-medium text-muted-foreground">{subtitle}</span>}
      </span>
    </span>
  );
}
