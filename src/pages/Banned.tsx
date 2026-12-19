import { Link } from 'react-router-dom';
import { ShieldAlert } from 'lucide-react';
import { AuthLayout } from '@/components/AuthLayout';
import { Button } from '@/components/ui/button';

const Banned = () => (
  <AuthLayout title="Account suspended" subtitle="This account can't sign in to this Bliss server right now.">
    <div className="space-y-5 text-center">
      <span className="mx-auto grid h-14 w-14 place-items-center rounded-full bg-red-100 text-red-700 dark:bg-red-950/60 dark:text-red-300">
        <ShieldAlert className="h-7 w-7" aria-hidden="true" />
      </span>
      <p className="text-sm leading-6 text-muted-foreground">
        Accounts are suspended by the person who runs this server, usually after reports of behaviour that breaks the{' '}
        <Link to="/terms" className="font-medium text-emerald-700 underline-offset-2 hover:underline dark:text-emerald-400">terms</Link>.
        If you think this is a mistake, contact them directly.
      </p>
      <Link to="/"><Button variant="outline" className="w-full">Back to home</Button></Link>
    </div>
  </AuthLayout>
);

export default Banned;
