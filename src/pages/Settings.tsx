
import React from 'react';
import { Link } from 'react-router-dom';
import { ArrowLeft } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { SettingsTabs } from '@/components/SettingsTabs';

const Settings = () => {
  return (
    <div className="min-h-screen bg-gradient-to-br from-emerald-50 dark:from-background via-teal-50 dark:via-background to-cyan-50 dark:to-card">
      <div className="max-w-2xl mx-auto bg-white/70 dark:bg-card backdrop-blur-md shadow-2xl min-h-screen">
        {/* Header */}
        <div className="bg-gradient-to-r from-emerald-500 to-teal-500 p-4 text-white">
          <div className="flex items-center space-x-3">
            <Link to="/chat">
              <Button variant="ghost" size="icon" className="text-white hover:bg-white/20">
                <ArrowLeft size={20} />
              </Button>
            </Link>
            <h1 className="text-xl font-semibold">Settings & Profile</h1>
          </div>
        </div>

        {/* Content */}
        <div className="p-6">
          <SettingsTabs />
        </div>
      </div>
    </div>
  );
};

export default Settings;
