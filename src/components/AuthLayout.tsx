import React from 'react';
import { Link } from 'react-router-dom';
import { Lock } from 'lucide-react';
import { BlissMark } from './BlissLogo';
import { useIsMobile } from '@/hooks/use-mobile';
import { usesAppEntry } from '@/lib/platform';

interface AuthLayoutProps {
  children: React.ReactNode;
  title: string;
  subtitle?: string;
}

export const AuthLayout = ({ children, title, subtitle }: AuthLayoutProps) => {
  const appEntry = usesAppEntry(useIsMobile());
  const brand = <><BlissMark className="h-8 w-8" />Bliss</>;
  const brandClass = "mx-auto mb-6 flex w-fit items-center gap-2 rounded-lg text-lg font-bold tracking-tight text-foreground";
  return (
    <div className={`min-h-[100dvh] flex flex-col items-center p-4 ${appEntry ? "bg-background py-6" : "justify-center bg-gradient-to-br from-emerald-50 via-teal-50 to-cyan-50 dark:from-background dark:via-background dark:to-card"}`}>
      <div className="my-auto w-full min-w-0 max-w-md">
        {appEntry ? <div className={brandClass}>{brand}</div> : <Link to="/" className={brandClass + " focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-500"}>{brand}</Link>}
        <div className={appEntry ? "min-w-0 px-1 sm:px-6" : "bg-white/80 dark:bg-card backdrop-blur-md rounded-3xl shadow-xl border border-white/40 dark:border-border/60 p-6 sm:p-8"}>
          <div className="text-center mb-7">
            <h1 className="text-2xl sm:text-3xl font-bold text-gray-800 dark:text-foreground mb-2">{title}</h1>
            {subtitle && (
              <p className="text-gray-600 dark:text-muted-foreground text-sm">{subtitle}</p>
            )}
          </div>
          {children}
        </div>
        <p className="mt-6 flex items-center justify-center gap-1.5 text-xs text-muted-foreground">
          <Lock className="h-3.5 w-3.5" aria-hidden="true" />
          Private messaging on a server you trust.
        </p>
      </div>
    </div>
  );
};
