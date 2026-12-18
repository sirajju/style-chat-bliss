import { Link } from 'react-router-dom';
import { Wrench } from 'lucide-react';
import { AuthLayout } from '@/components/AuthLayout';
import { Button } from '@/components/ui/button';

const Maintenance = () => (
  <AuthLayout title="Back in a moment" subtitle="Bliss is being updated. Your chats are safe.">
    <div className="space-y-5 text-center">
      <span className="mx-auto grid h-14 w-14 place-items-center rounded-full bg-amber-100 text-amber-700 dark:bg-amber-950/60 dark:text-amber-300">
        <Wrench className="h-7 w-7" aria-hidden="true" />
      </span>
      <p className="text-sm leading-6 text-muted-foreground">
        Updates usually take a minute or two. Messages sent to you while the server is down will be waiting when it's back.
      </p>
      <div className="flex flex-col gap-2 sm:flex-row">
        <Button className="flex-1 bg-emerald-600 text-white hover:bg-emerald-700" onClick={() => window.location.reload()}>Try again</Button>
        <Link to="/" className="flex-1"><Button variant="outline" className="w-full">Back to home</Button></Link>
      </div>
    </div>
  </AuthLayout>
);

export default Maintenance;
