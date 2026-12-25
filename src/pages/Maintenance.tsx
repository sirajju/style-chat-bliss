import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Wrench } from 'lucide-react';
import { AuthLayout } from '@/components/AuthLayout';
import { Button } from '@/components/ui/button';
import { API_BASE } from '@/lib/api-base';

type State = { message: string; until: number } | null | undefined;

/** Shown while the owner has maintenance mode on. It checks quietly and returns to the app when it ends. */
const Maintenance = () => {
  const [state, setState] = useState<State>(undefined);
  const [now, setNow] = useState(() => Math.floor(Date.now() / 1000));
  useEffect(() => {
    let active = true;
    const check = async () => {
      try {
        const response = await fetch(`${API_BASE}/platform`, { credentials: 'include', cache: 'no-store' });
        if (!response.ok) return;
        const body = await response.json();
        if (!active) return;
        setNow(Math.floor(Date.now() / 1000));
        if (!body.maintenance) { window.location.replace('/chat'); return; }
        setState({ message: String(body.maintenance.message ?? ''), until: Number(body.maintenance.until ?? 0) });
      } catch { /* the server is down or restarting: keep the page and try again */ }
    };
    void check();
    const timer = window.setInterval(check, 20000);
    return () => { active = false; window.clearInterval(timer); };
  }, []);
  const minutes = state && state.until > now ? Math.max(1, Math.ceil((state.until - now) / 60)) : 0;
  return (
    <AuthLayout title="Back in a moment" subtitle="Bliss is under maintenance. Your chats are safe.">
      <div className="space-y-5 text-center">
        <span className="mx-auto grid h-14 w-14 place-items-center rounded-full bg-amber-100 text-amber-700 dark:bg-amber-950/60 dark:text-amber-300">
          <Wrench className="h-7 w-7" aria-hidden="true" />
        </span>
        {state?.message && <p role="status" className="rounded-lg bg-muted p-3 text-sm text-foreground">{state.message}</p>}
        <p className="text-sm leading-6 text-muted-foreground">
          {minutes ? `Expected back in about ${minutes} min. ` : ''}
          This page checks by itself and opens Bliss when the work is done. Messages sent to you meanwhile will be waiting.
        </p>
        <div className="flex flex-col gap-2 sm:flex-row">
          <Button className="flex-1 bg-emerald-600 text-white hover:bg-emerald-700" onClick={() => window.location.replace('/chat')}>Try again</Button>
          <Link to="/" className="flex-1"><Button variant="outline" className="w-full">Back to home</Button></Link>
        </div>
      </div>
    </AuthLayout>
  );
};

export default Maintenance;
