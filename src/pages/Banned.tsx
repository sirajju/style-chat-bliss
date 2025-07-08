
import React from 'react';
import { Shield, AlertTriangle, Mail, ArrowLeft } from 'lucide-react';
import PageHeader from '@/components/shared/PageHeader';
import StatusCard from '@/components/shared/StatusCard';
import ActionButtons from '@/components/shared/ActionButtons';
import InfoCard from '@/components/shared/InfoCard';
import BackgroundDecorations from '@/components/shared/BackgroundDecorations';
import ContactInfo from '@/components/shared/ContactInfo';

const Banned = () => {
  const actionButtons = [
    {
      label: 'Back to Home',
      href: '/',
      variant: 'outline' as const,
      icon: ArrowLeft,
      className: 'border-2 border-gray-200 text-gray-700 hover:bg-gray-50 px-6 py-3'
    },
    {
      label: 'Appeal Decision',
      onClick: () => window.open('mailto:appeals@stylechat.com'),
      icon: Mail,
      className: 'bg-gradient-to-r from-blue-500 to-indigo-500 hover:from-blue-600 hover:to-indigo-600 text-white px-6 py-3'
    }
  ];

  const suspensionDetails = (
    <div className="text-red-700 text-sm mb-4">
      <p className="mb-4">
        Multiple reports of inappropriate content and behavior that violates our terms of service.
      </p>
      <div className="text-red-600 text-sm">
        <p className="font-medium mb-1">Suspension details:</p>
        <ul className="space-y-1 pl-4">
          <li>• Duration: 7 days</li>
          <li>• Effective: January 15, 2024</li>
          <li>• Case ID: #BAN-2024-001</li>
        </ul>
      </div>
    </div>
  );

  return (
    <div className="min-h-screen bg-gradient-to-br from-red-50 via-orange-50/30 to-yellow-50/50 flex items-center justify-center p-4">
      <div className="max-w-2xl w-full text-center">
        <BackgroundDecorations variant="banned" />

        <PageHeader logoVariant="emerald-teal" />

        <StatusCard
          icon={Shield}
          iconColor="from-red-500 to-orange-500"
          title="Account Suspended"
          description="Your account has been temporarily suspended due to a violation of our community guidelines."
        >
          <InfoCard
            icon={AlertTriangle}
            title="Reason for suspension:"
            content={suspensionDetails}
            variant="error"
          />
        </StatusCard>

        <ActionButtons buttons={actionButtons} />

        <ContactInfo 
          email="appeals@stylechat.com"
          className="text-gray-500 text-sm"
        >
          <div className="space-x-4">
            <a href="/terms" className="text-blue-600 hover:text-blue-700 font-medium">
              Community Guidelines
            </a>
            <span>•</span>
            <a href="mailto:appeals@stylechat.com" className="text-blue-600 hover:text-blue-700 font-medium">
              appeals@stylechat.com
            </a>
          </div>
        </ContactInfo>
      </div>
    </div>
  );
};

export default Banned;
