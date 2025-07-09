
import React from 'react';
import { Settings, ArrowLeft } from 'lucide-react';
import { Button } from '@/components/ui/button';
import PageHeader from '@/components/shared/PageHeader';
import StatusCard from '@/components/shared/StatusCard';
import ActionButtons from '@/components/shared/ActionButtons';
import InfoCard from '@/components/shared/InfoCard';
import BackgroundDecorations from '@/components/shared/BackgroundDecorations';
import ContactInfo from '@/components/shared/ContactInfo';
import MaintenanceTimer from '@/components/MaintenanceTimer';

const Maintenance = () => {
  const actionButtons = [
    {
      label: 'Back to Home',
      href: '/',
      variant: 'outline' as const,
      icon: ArrowLeft,
      className: 'border-2 border-emerald-200 text-emerald-700 hover:bg-emerald-50 px-6 py-3'
    },
    {
      label: 'Check Again',
      onClick: () => window.location.reload(),
      className: 'bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white px-6 py-3'
    }
  ];

  const maintenanceItems = (
    <ul className="text-emerald-700 dark:text-emerald-300 text-sm space-y-1 text-left max-w-md mx-auto">
      <li>• Performance improvements</li>
      <li>• Security updates</li>
      <li>• New feature deployments</li>
      <li>• Database optimizations</li>
    </ul>
  );

  const handleTimerEnd = () => {
    console.log('Maintenance timer ended');
    // You can add logic here to check if maintenance is actually complete
  };

  return (
    <div className="min-h-screen bg-gradient-to-br from-slate-50 via-emerald-50/30 to-teal-50/50 dark:from-slate-900 dark:via-emerald-950/30 dark:to-teal-950/50 flex items-center justify-center p-4">
      <div className="max-w-2xl w-full text-center">
        <BackgroundDecorations variant="maintenance" />

        <PageHeader logoVariant="emerald-teal" />

        <StatusCard
          icon={Settings}
          iconColor="from-orange-500 to-amber-500"
          title="Under Maintenance"
          description="We're currently performing scheduled maintenance to improve your experience. We'll be back online soon!"
        >
          <MaintenanceTimer 
            initialMinutes={30}
            onTimerEnd={handleTimerEnd}
            className="mb-8"
          />

          <InfoCard
            icon={Settings}
            title="What we're working on:"
            content={maintenanceItems}
            variant="success"
          />
        </StatusCard>

        <ActionButtons buttons={actionButtons} />

        <ContactInfo 
          email="support@stylechat.com"
          className="mt-8 text-muted-foreground text-sm"
        />
      </div>
    </div>
  );
};

export default Maintenance;
