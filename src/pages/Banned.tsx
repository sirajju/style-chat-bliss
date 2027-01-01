import { Link } from 'react-router-dom';
import { AuthLayout } from '@/components/AuthLayout';
import { recalledGate } from '@/lib/platform-gate';

/** One page for an account that can't sign in: waiting for the owner's approval, or banned. */
const Banned = () => {
  const gate = recalledGate();
  const pending = gate.kind === 'pending';
  return (
    <AuthLayout title={pending ? 'Waiting for approval' : 'Account banned'}
      subtitle={pending ? "The owner of this Bliss server reviews new accounts." : "This account can't sign in to this Bliss server."}
      mood={pending ? 'Sleepy' : 'Plain'}>
      <div className="space-y-5 text-center">
        {pending ? (
          <p className="g-muted leading-7">
            Your request was sent to the owner. You can sign in as soon as it is approved{' '}
            — if email is set up on this server, you'll get a message when that happens.
          </p>
        ) : (
          <>
            {gate.reason && <p role="alert" className="g-error !text-base"><span className="font-medium">Reason:</span> {gate.reason}</p>}
            <p className="g-muted leading-7">
              Accounts are banned by the person who runs this server, usually after reports of behaviour that breaks the{' '}
              <Link to="/terms" className="g-link">terms</Link>.
              If you think this is a mistake, contact them directly.
            </p>
          </>
        )}
        <div className="flex flex-col gap-3">
          {pending && <Link to="/login" className="g-btn">Check again</Link>}
          <Link to="/" className="g-btn plain">Back to home</Link>
        </div>
      </div>
    </AuthLayout>
  );
};

export default Banned;
