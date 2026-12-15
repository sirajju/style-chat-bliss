
import React, { useState } from 'react';
import { 
  Bell, 
  Shield, 
  Palette, 
  Globe, 
  HelpCircle, 
  Info,
  ChevronRight
} from 'lucide-react';
import { Switch } from '@/components/ui/switch';
import { Button } from '@/components/ui/button';

export const SettingsContent = () => {
  const [notifications, setNotifications] = useState(true);
  const [readReceipts, setReadReceipts] = useState(true);
  const [onlineStatus, setOnlineStatus] = useState(true);

  const settingSections = [
    {
      title: 'Account',
      items: [
        { icon: Shield, label: 'Privacy', description: 'Block contacts, disappearing messages' },
        { icon: Bell, label: 'Notifications', description: 'Message, group & call tones' },
      ]
    },
    {
      title: 'Appearance',
      items: [
        { icon: Palette, label: 'Theme', description: 'Light, dark, system default' },
        { icon: Globe, label: 'Language', description: 'English (device language)' },
      ]
    },
    {
      title: 'Support',
      items: [
        { icon: HelpCircle, label: 'Help', description: 'Help center, contact us, privacy policy' },
        { icon: Info, label: 'About', description: 'Version, terms of service' },
      ]
    }
  ];

  return (
    <div className="space-y-6">
      {/* Quick Settings */}
      <div className="bg-white/50 dark:bg-card rounded-xl p-4">
        <h3 className="text-lg font-semibold text-gray-900 dark:text-foreground mb-4">Quick Settings</h3>
        <div className="space-y-4">
          <div className="flex items-center justify-between">
            <div>
              <p className="font-medium text-gray-900 dark:text-foreground">Notifications</p>
              <p className="text-sm text-gray-500 dark:text-muted-foreground">Message and call alerts</p>
            </div>
            <Switch checked={notifications} onCheckedChange={setNotifications} />
          </div>
          
          <div className="flex items-center justify-between">
            <div>
              <p className="font-medium text-gray-900 dark:text-foreground">Read Receipts</p>
              <p className="text-sm text-gray-500 dark:text-muted-foreground">Send read receipts</p>
            </div>
            <Switch checked={readReceipts} onCheckedChange={setReadReceipts} />
          </div>
          
          <div className="flex items-center justify-between">
            <div>
              <p className="font-medium text-gray-900 dark:text-foreground">Online Status</p>
              <p className="text-sm text-gray-500 dark:text-muted-foreground">Show when you're online</p>
            </div>
            <Switch checked={onlineStatus} onCheckedChange={setOnlineStatus} />
          </div>
        </div>
      </div>

      {/* Settings Sections */}
      <div>
        {settingSections.map((section, sectionIndex) => (
          <div key={sectionIndex} className="bg-white/50 dark:bg-card rounded-xl p-4 mb-4">
            <h3 className="text-lg font-semibold text-gray-900 dark:text-foreground mb-4">
              {section.title}
            </h3>
            <div className="space-y-1">
              {section.items.map((item, itemIndex) => (
                <button
                  key={itemIndex}
                  className="flex items-center space-x-3 w-full p-3 rounded-xl hover:bg-gray-50 dark:hover:bg-accent transition-colors text-left"
                >
                  <div className="w-10 h-10 bg-gray-100 dark:bg-muted rounded-full flex items-center justify-center">
                    <item.icon className="text-gray-600 dark:text-muted-foreground" size={20} />
                  </div>
                  <div className="flex-1">
                    <div className="font-medium text-gray-900 dark:text-foreground">{item.label}</div>
                    <div className="text-sm text-gray-500 dark:text-muted-foreground">{item.description}</div>
                  </div>
                  <ChevronRight className="text-gray-400 dark:text-muted-foreground" size={20} />
                </button>
              ))}
            </div>
          </div>
        ))}
      </div>

      {/* Logout Button */}
      <div className="bg-white/50 dark:bg-card rounded-xl p-4">
        <Button 
          variant="destructive" 
          className="w-full py-3 bg-red-500 hover:bg-red-600"
          onClick={() => {/* Handle logout */}}
        >
          Sign Out
        </Button>
      </div>
    </div>
  );
};
