import { useId } from "react";
import { cn } from "@/lib/utils";

/** The Bliss mark: a speech bubble with a small spark, on an emerald tile. */
export function BlissMark({ className }: { className?: string }) {
  const id = useId().replace(/:/g, "");
  return (
    <svg viewBox="0 0 32 32" className={cn("h-10 w-10 shrink-0 bliss-brand-mark", className)} role="img" aria-label="Bliss">
      <defs>
        <linearGradient id={`bg${id}`} x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="var(--bliss-brand-start)" />
          <stop offset="1" stopColor="var(--bliss-brand-end)" />
        </linearGradient>
      </defs>
      <rect width="32" height="32" rx="9" fill={`url(#bg${id})`} />
      <path d="M16 7.5c-5.1 0-9 3.4-9 7.8 0 2.3 1.1 4.3 2.9 5.7l-.8 3.4 3.8-1.9c1 .3 2 .5 3.1.5 5.1 0 9-3.4 9-7.7S21.1 7.5 16 7.5Z" fill="var(--bliss-brand-glyph)" />
      <path d="M16 11.2l1 2.6 2.6 1-2.6 1-1 2.6-1-2.6-2.6-1 2.6-1Z" fill="var(--bliss-brand-start)" />
    </svg>
  );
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
