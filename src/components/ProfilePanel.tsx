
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
    <div className="flex-1 min-w-0 flex flex-col min-h-0 overflow-hidden bg-background">
      <div className="bliss-panel-header shrink-0 px-4 py-3">
        <div className="flex items-center space-x-3">
          <Button aria-label="Back" variant="ghost" size="icon" className="rounded-lg text-muted-foreground" onClick={onBack}>
            <ArrowLeft size={20} />
          </Button>
          <h1 className="text-xl font-semibold">Profile</h1>
        </div>
      </div>
      
      <div className="bliss-profile-container flex-1 min-h-0 overflow-y-auto overscroll-contain px-5 py-5 sm:px-8">
        <ProfileContent startEditing={startEditing} />
      </div>
    </div>
  );
};
