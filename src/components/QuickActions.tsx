import { Settings, User } from 'lucide-react';
import { SidebarMenu, SidebarMenuButton, SidebarMenuItem } from '@/components/ui/sidebar';
import type { ActivePanel } from '@/pages/Index';

interface QuickActionsProps {
  activePanel: ActivePanel;
  onPanelChange: (panel: ActivePanel) => void;
}

const actions = [
  { panel: 'settings', label: 'Settings', icon: Settings },
  { panel: 'profile', label: 'Profile', icon: User },
] as const;

export function QuickActions({ activePanel, onPanelChange }: QuickActionsProps) {
  return (
    <SidebarMenu className="grid grid-cols-2 gap-2">
      {actions.map(({ panel, label, icon: Icon }) => (
        <SidebarMenuItem key={panel}>
          <SidebarMenuButton
            isActive={activePanel === panel}
            onClick={() => onPanelChange(panel)}
            className="h-11 justify-center rounded-xl text-foreground"
          >
            <Icon />
            <span>{label}</span>
          </SidebarMenuButton>
        </SidebarMenuItem>
      ))}
    </SidebarMenu>
  );
}
