
import React, { useState } from 'react';
import { User, Settings as SettingsIcon, Bell, Shield, Palette, Globe, HelpCircle, Info } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { ProfileContent } from './ProfileContent';
import { SettingsContent } from './SettingsContent';

export const SettingsTabs = () => {
  return (
    <Tabs defaultValue="profile" className="w-full">
      <TabsList className="grid w-full grid-cols-2 mb-6">
        <TabsTrigger value="profile" className="flex items-center space-x-2">
          <User size={16} />
          <span>Profile</span>
        </TabsTrigger>
        <TabsTrigger value="settings" className="flex items-center space-x-2">
          <SettingsIcon size={16} />
          <span>Settings</span>
        </TabsTrigger>
      </TabsList>
      
      <TabsContent value="profile">
        <ProfileContent />
      </TabsContent>
      
      <TabsContent value="settings">
        <SettingsContent />
      </TabsContent>
    </Tabs>
  );
};
