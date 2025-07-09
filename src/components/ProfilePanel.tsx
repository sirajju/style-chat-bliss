
import React from 'react';
import { ArrowLeft } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { ProfileContent } from './ProfileContent';

interface ProfilePanelProps {
  onBack: () => void;
}

export const ProfilePanel = ({ onBack }: ProfilePanelProps) => {
  return (
    <div className="flex-1 flex flex-col h-full bg-gradient-to-br from-emerald-50 via-teal-50 to-cyan-50 dark:from-emerald-950/20 dark:via-teal-950/20 dark:to-cyan-950/20">
      <div className="bg-gradient-to-r from-emerald-500 to-teal-500 p-4 text-white">
        <div className="flex items-center space-x-3">
          <Button variant="ghost" size="icon" className="text-white hover:bg-white/20" onClick={onBack}>
            <ArrowLeft size={20} />
          </Button>
          <h1 className="text-xl font-semibold">Profile</h1>
        </div>
      </div>
      
      <div className="flex-1 overflow-y-auto p-6">
        <ProfileContent />
      </div>
    </div>
  );
};
