import { Link } from 'react-router-dom';
import { Clock, ShieldAlert } from 'lucide-react';
import { AuthLayout } from '@/components/AuthLayout';
import { Button } from '@/components/ui/button';
import { recalledGate } from '@/lib/platform-gate';

/** One page for an account that can't sign in: waiting for the owner's approval, or banned. */
const Banned = () => {
  const gate = recalledGate();
  const pending = gate.kind === 'pending';
  return (
    <AuthLayout title={pending ? 'Waiting for approval' : 'Account banned'}
      subtitle={pending ? "The owner of this Bliss server reviews new accounts." : "This account can't sign in to this Bliss server."}>
      <div className="space-y-5 text-center">
        <span className={pending
          ? "mx-auto grid h-14 w-14 place-items-center rounded-full bg-amber-100 text-amber-700 dark:bg-amber-950/60 dark:text-amber-300"
          : "mx-auto grid h-14 w-14 place-items-center rounded-full bg-red-100 text-red-700 dark:bg-red-950/60 dark:text-red-300"}>
          {pending ? <Clock className="h-7 w-7" aria-hidden="true" /> : <ShieldAlert className="h-7 w-7" aria-hidden="true" />}
        </span>
        {pending ? (
          <p className="text-sm leading-6 text-muted-foreground">
            Your request was sent to the owner. You can sign in as soon as it is approved{' '}
            — if email is set up on this server, you'll get a message when that happens.
          </p>
        ) : (
          <>
            {gate.reason && <p role="alert" className="rounded-lg bg-muted p-3 text-sm text-foreground"><span className="font-medium">Reason:</span> {gate.reason}</p>}
            <p className="text-sm leading-6 text-muted-foreground">
              Accounts are banned by the person who runs this server, usually after reports of behaviour that breaks the{' '}
              <Link to="/terms" className="font-medium text-emerald-700 underline-offset-2 hover:underline dark:text-emerald-400">terms</Link>.
              If you think this is a mistake, contact them directly.
            </p>
          </>
        )}
        <div className="flex flex-col gap-2 sm:flex-row">
          {pending && <Link to="/login" className="flex-1"><Button className="w-full bg-emerald-600 text-white hover:bg-emerald-700">Check again</Button></Link>}
          <Link to="/" className="flex-1"><Button variant="outline" className="w-full">Back to home</Button></Link>
        </div>
      </div>
    </AuthLayout>
  );
};

export default Banned;
