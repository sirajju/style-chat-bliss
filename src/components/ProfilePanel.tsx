
import React from 'react';
import { ArrowLeft } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { ProfileContent } from './ProfileContent';

interface ProfilePanelProps {
  startEditing?: boolean;
  onBack: () => void;
}

export const ProfilePanel = ({ onBack, startEditing }: ProfilePanelProps) => {
  return (
    <div className="flex-1 min-w-0 flex flex-col min-h-0 overflow-hidden">
      <div className="shrink-0 px-3 pb-2 pt-4 sm:px-6">
        <div className="flex items-center gap-2">
          <Button aria-label="Back" variant="ghost" size="icon" className="bliss-island bliss-round" onClick={onBack}>
            <ArrowLeft size={20} />
          </Button>
          <h1 className="text-2xl font-bold tracking-tight">Profile</h1>
        </div>
      </div>
      
      <div className="bliss-profile-container flex-1 min-h-0 overflow-y-auto overscroll-contain px-5 py-5 sm:px-8">
        <ProfileContent startEditing={startEditing} />
      </div>
    </div>
  );
};
