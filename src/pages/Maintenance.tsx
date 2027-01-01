import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { AuthLayout } from '@/components/AuthLayout';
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
    <AuthLayout title="Back in a moment" subtitle="Bliss is under maintenance. Your chats are safe." mood="Sleepy">
      <div className="space-y-5 text-center">
        {state?.message && <p role="status" className="rounded-[18px] p-4" style={{ background: 'var(--g-chip)', color: 'var(--g-onchip)' }}>{state.message}</p>}
        <p className="g-muted leading-7">
          {minutes ? `Expected back in about ${minutes} min. ` : ''}
          This page checks by itself and opens Bliss when the work is done. Messages sent to you meanwhile will be waiting.
        </p>
        <div className="flex flex-col gap-3">
          <button type="button" className="g-btn" onClick={() => window.location.replace('/chat')}>Try again</button>
          <Link to="/" className="g-btn plain">Back to home</Link>
        </div>
      </div>
    </AuthLayout>
  );
};

export default Maintenance;
