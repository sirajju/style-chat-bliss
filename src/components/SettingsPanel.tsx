import { ImportChats } from "./ImportChats";
import { CallHistory } from "./CallHistory";
import { Phone } from "lucide-react";
import { InstallBliss } from "./InstallBliss";
import { PushSettings } from "./PushSettings";
import { AccountSecurity } from "./AccountSecurity";
import type { useMessageAlerts } from "@/hooks/use-message-alerts";
import { clearAccountDrafts } from "@/lib/chat-drafts";

import { useEffect, useState } from 'react';
import { 
  ArrowLeft, 
  User, 
  Bell, 
  Shield, 
  Palette, 
  Globe, 
  HelpCircle, 
  Info,
  ChevronRight,
  Edit,
  FileArchive,
} from 'lucide-react';
import { ChatBackupSetting } from './ExportChat';
import { SETTINGS_SECTION_KEY } from '@/lib/settings-section';
import { Button } from '@/components/ui/button';
import { Avatar, AvatarImage, AvatarFallback } from '@/components/ui/avatar';
import { AppearanceSettings } from './appearance/AppearanceSettings';
import { InfoPrivacySetting, PhotoPrivacySetting } from './PhotoPrivacySetting';
import { BlockedContacts } from './BlockedContacts';
import { LinkedDevices } from './LinkedDevices';
import { RecoveryKeySetting } from './RecoveryKey';
import { useTheme } from "@/contexts/ThemeContext";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { Dialog, DialogContent, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useLocation, useNavigate } from "react-router-dom";
import type { ActivePanel } from "@/pages/Index";

import { Switch } from "@/components/ui/switch";

type ProfileSummary = { avatar: string; name: string; about: string };

interface SettingsPanelProps {
  alerts: ReturnType<typeof useMessageAlerts>;
  onBack: () => void;
  onPanelChange?: (panel: ActivePanel) => void;
}

export const SettingsPanel = ({ alerts, onBack, onPanelChange }: SettingsPanelProps) => {
  const {theme, setTheme} = useTheme();
  const {toast} = useToast();
  const {fetch, loading} = useAxios<ProfileSummary>();
  const navigate = useNavigate();
  // The welcome checklist can ask for a section (Privacy, Notifications) to open straight away.
  // "Privacy#recovery-key" opens Privacy and scrolls to that part of it.
  const [wanted] = useState(() => {
    const value = sessionStorage.getItem(SETTINGS_SECTION_KEY);
    sessionStorage.removeItem(SETTINGS_SECTION_KEY);
    const [name, anchor] = (value || "").split("#");
    return { name: name || null, anchor };
  });
  const [section, setSection] = useState<string | null>(wanted.name);
  useEffect(() => {
    if (!wanted.anchor) return;
    const timer = setTimeout(() => document.getElementById(wanted.anchor)?.scrollIntoView({ block: "start", behavior: "smooth" }), 400);
    return () => clearTimeout(timer);
  }, [wanted]);
  const preview = useLocation().pathname === '/preview';
  const [profile, setProfile] = useState<ProfileSummary | null>(null);
  const [profileError, setProfileError] = useState(false);
  const [profileRetry, setProfileRetry] = useState(0);

  useEffect(() => {
    if (preview) return;
    const controller = new AbortController();
    setProfileError(false);
    void fetch('/profile', { signal: controller.signal }).then(result => {
      if (controller.signal.aborted) return;
      if (result.status === 200) setProfile(result.data as ProfileSummary);
      else setProfileError(true);
    });
    return () => controller.abort();
  }, [fetch, preview, profileRetry]);

  const {fetch: fetchPrivacy, loading: privacyLoading} = useAxios<{showPresence: boolean}>();
  const [showPresence, setShowPresence] = useState<boolean | null>(null);
  const [privacyError, setPrivacyError] = useState(false);
  const [privacyRetry, setPrivacyRetry] = useState(0);
  useEffect(() => {
    if (preview) return;
    const controller = new AbortController();
    setPrivacyError(false);
    void fetchPrivacy('/privacy', {signal: controller.signal}).then(result => {
      if (controller.signal.aborted) return;
      if (result.status === 200 && typeof result.data.showPresence === 'boolean') setShowPresence(result.data.showPresence);
      else setPrivacyError(true);
    });
    return () => controller.abort();
  }, [fetchPrivacy, preview, privacyRetry]);
  const savePresence = async (value: boolean) => {
    const result = await fetchPrivacy('/privacy', {method: 'PUT', data: {showPresence: value}});
    if (result.status === 200 && typeof result.data.showPresence === 'boolean') setShowPresence(result.data.showPresence);
    else toast({title: 'Privacy setting could not be saved', variant: 'destructive'});
  };

  const {fetch: fetchReceipts, loading: receiptsLoading} = useAxios<{enabled: boolean}>();
  const [receipts, setReceipts] = useState<boolean | null>(null);
  const [receiptsError, setReceiptsError] = useState(false);
  const [receiptsRetry, setReceiptsRetry] = useState(0);
  useEffect(() => {
    if (preview) return;
    const controller = new AbortController();
    setReceiptsError(false);
    void fetchReceipts('/privacy/read-receipts', {signal: controller.signal}).then(result => {
      if (controller.signal.aborted) return;
      if (result.status === 200 && typeof result.data.enabled === 'boolean') setReceipts(result.data.enabled);
      else setReceiptsError(true);
    });
    return () => controller.abort();
  }, [fetchReceipts, preview, receiptsRetry]);
  const saveReceipts = async (enabled: boolean) => {
    const result = await fetchReceipts('/privacy/read-receipts', {method: 'PUT', data: {enabled}});
    if (result.status === 200 && typeof result.data.enabled === 'boolean') setReceipts(result.data.enabled);
    else {
      setReceipts(null);
      setReceiptsError(true);
      toast({title: 'Read receipt setting could not be confirmed', variant: 'destructive'});
    }
  };

  const initials = profile?.name.trim().split(/\s+/).slice(0, 2)
    .map(word => Array.from(word)[0]).join('').toUpperCase();

  const settingSections = [
    {
      title: 'Account',
      items: [
        { icon: User, label: 'Profile', description: 'Name, about, phone number' },
        { icon: Shield, label: 'Security', description: 'Verify email and save a recovery code' },
        { icon: Shield, label: 'Privacy', description: 'Profile photo, blocked contacts, devices, recovery key' },
        { icon: Bell, label: 'Notifications', description: 'In-app alerts, browser alerts and Web Push' },
      ]
    },
    {
      title: 'Chats',
      items: [
        { icon: Phone, label: 'Call history', description: 'Recent audio and video calls' },
        { icon: FileArchive, label: 'Chat backup', description: 'Export or import a Bliss ZIP' },
      ]
    },
    {
      title: 'Appearance',
      items: [
        { icon: Palette, label: 'Theme', description: 'Mode, colour, wallpaper, text size' },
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
    <div className="flex-1 min-h-0 flex flex-col overflow-hidden bg-white/70 dark:bg-background/70 backdrop-blur-md">
      {/* Header */}
      <div className="shrink-0 bg-gradient-to-r from-emerald-500 to-teal-500 p-4 text-white">
        <div className="flex items-center space-x-3">
          <Button variant="ghost" size="icon" className="text-white hover:bg-white/20" onClick={onBack}>
            <ArrowLeft size={20} />
          </Button>
          <h1 className="text-xl font-semibold">Settings</h1>
        </div>
      </div>

      <div className="flex-1 min-h-0 overflow-y-auto overscroll-contain">
        {/* Profile Section */}
        <div className="p-6 border-b border-gray-100 dark:border-border">
          <div className="flex items-center space-x-4">
            <Avatar className="w-16 h-16 shrink-0">
              <AvatarImage src={profile?.avatar} alt="Your profile photo" />
              <AvatarFallback>{preview ? <User size={24} /> : initials || <User size={24} />}</AvatarFallback>
            </Avatar>
            <div className="flex-1 min-w-0">
              {preview ? <p className="text-muted-foreground">Sign in to view your profile.</p> : profile ? (
                <>
                  <div className="flex items-center space-x-2">
                    <h2 className="text-xl font-semibold break-words min-w-0 text-gray-900 dark:text-foreground">{profile.name}</h2>
                    <button type="button" aria-label="Edit profile" onClick={() => onPanelChange?.("profile")} className="shrink-0 p-1 hover:bg-gray-100 dark:hover:bg-accent rounded">
                      <Edit className="text-gray-400 dark:text-muted-foreground" size={16} />
                    </button>
                  </div>
                  {profile.about && <p className="text-gray-500 dark:text-muted-foreground break-words">{profile.about}</p>}
                </>
              ) : (
                <div role="status">
                  <p className="text-muted-foreground">{profileError ? 'Unable to load your profile.' : 'Loading profile…'}</p>
                  {profileError && <Button variant="outline" size="sm" onClick={() => setProfileRetry(n => n + 1)}>Retry</Button>}
                </div>
              )}
            </div>
          </div>
        </div>

        <InstallBliss/>
        {/* Quick Settings */}
        <div className="p-4 border-b border-gray-100 dark:border-border">
          <h3 className="text-sm font-medium text-gray-500 dark:text-muted-foreground uppercase tracking-wide mb-3">
            Quick Settings
          </h3>
          <div className="space-y-4">
            <div className="flex items-center justify-between gap-3">
              <div>
                <p className="font-medium">Message alerts</p>
                <p className="text-sm text-muted-foreground">Show the sender’s name in Bliss while viewing other chats.</p>
              </div>
              <Switch aria-label="Message alerts" disabled={!alerts.signedIn || alerts.pending}
                checked={alerts.mode !== "off"} onCheckedChange={on => alerts.change(on ? "app" : "off")} />
            </div>
            <div className="flex items-center justify-between gap-3">
              <div className="min-w-0">
                <p className="font-medium">Read receipts</p>
                <p className="text-sm text-muted-foreground">Let senders see when you read messages. Your unread counts still update when disabled.</p>
              </div>
              {receipts !== null && !preview ? <Switch aria-label="Read receipts" checked={receipts} disabled={receiptsLoading} onCheckedChange={saveReceipts} /> : <span role="status" className="text-sm text-muted-foreground">{preview ? 'Sign in to configure' : receiptsError ? 'Unavailable' : 'Loading…'}</span>}
            </div>
            {receiptsError && <Button variant="outline" size="sm" disabled={receiptsLoading} onClick={() => setReceiptsRetry(n => n + 1)}>Retry read receipts</Button>}
          </div>
        </div>

        <div className="p-4 border-b border-gray-100 dark:border-border">
          <div className="flex items-center justify-between gap-3">
            <div>
              <p className="font-medium">Show connection status</p>
              <p className="text-sm text-muted-foreground">Allow chat contacts to see whether your app is connected. Typing and read receipts are separate.</p>
            </div>
            {showPresence !== null && !preview ? <Switch aria-label="Show connection status" checked={showPresence} disabled={privacyLoading} onCheckedChange={savePresence} /> : <span role="status" className="text-sm text-muted-foreground">{preview ? 'Sign in to configure' : privacyError ? 'Unavailable' : 'Loading…'}</span>}
          </div>
          {privacyError && <Button variant="outline" size="sm" onClick={() => setPrivacyRetry(n => n + 1)}>Retry</Button>}
        </div>

        {/* Settings Sections */}
        <div className="pb-6">
          {settingSections.map((section, sectionIndex) => (
            <div key={sectionIndex} className="p-4">
              <h3 className="text-sm font-medium text-gray-500 dark:text-muted-foreground uppercase tracking-wide mb-3">
                {section.title}
              </h3>
              <div className="space-y-1">
                {section.items.map((item, itemIndex) => (
                  <button
                    key={itemIndex}
                    onClick={() => item.label === "Profile" ? onPanelChange?.("profile") : setSection(item.label)}
                    className="flex items-center space-x-3 w-full p-3 rounded-xl hover:bg-gray-50 dark:hover:bg-muted transition-colors text-left"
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
        <div className="p-4 border-t border-gray-100 dark:border-border">
          <Button 
            variant="destructive" 
            className="w-full py-3 bg-red-500 hover:bg-red-600"
            disabled={loading} onClick={async () => {const {status} = await fetch("/auth/logout", {method:"POST"}); if(status===200) { clearAccountDrafts(); navigate("/login", {replace:true}); } else toast({title:"Sign out failed",variant:"destructive"});}}
          >
            Sign Out
          </Button>
        </div>
      </div>
      <Dialog open={!!section} onOpenChange={open => !open && setSection(null)}>
        <DialogContent className="max-h-[90dvh] w-[calc(100%-1.5rem)] rounded-2xl overflow-y-auto p-4 sm:p-6"><DialogHeader><DialogTitle>{section}</DialogTitle></DialogHeader>
          {section === "Security" ? (preview ? "Sign in to manage security" : <AccountSecurity/>) : section === "Notifications" ? <div className="space-y-5">
            <div className="flex items-center justify-between gap-3">
              <span>Message alerts</span>
              <Switch aria-label="Message alerts" checked={alerts.mode !== "off"} disabled={!alerts.signedIn || alerts.pending}
                onCheckedChange={on => alerts.change(on ? "app" : "off")} />
            </div>
            <div className="flex items-center justify-between gap-3">
              <span>Browser alerts</span>
              <Switch aria-label="Browser alerts" checked={alerts.mode === "desktop"}
                disabled={!alerts.signedIn || !alerts.available || alerts.pending}
                onCheckedChange={on => on ? void alerts.enableDesktop() : alerts.change("app")} />
            </div>
            {alerts.signedIn && <PushSettings onEnabled={()=>alerts.change("app")}/>}
            <p className="text-sm text-muted-foreground">
              {!alerts.signedIn ? "Sign in to manage alerts." : !alerts.available ? "Browser alerts require a supported browser on HTTPS or localhost." :
              "Browser alerts also enable in-app alerts. Keep Bliss open in a background tab to receive them. Sender names and message text stay hidden outside Bliss."}
            </p>
          </div> :
          section === "Call history" ? (preview?"Sign in to see calls":<CallHistory/>) :
          section === "Theme" ? <AppearanceSettings signedIn={!preview} /> :
          section === "Chat backup" ? <><ChatBackupSetting disabled={preview} /><ImportChats/></> :
          section === "Privacy" ? <div className="space-y-4"><PhotoPrivacySetting disabled={preview} /><InfoPrivacySetting disabled={preview} /><BlockedContacts disabled={preview} /><LinkedDevices disabled={preview} /><RecoveryKeySetting disabled={preview} /><p className="text-sm text-muted-foreground">Use Show connection status and Read receipts in Settings to manage visibility. Typing is separate. Turning read receipts back on does not immediately publish earlier reads, but later read receipts may imply them.</p></div> :
          section === "Help" || section === "About" ? <div className="space-y-2"><Button variant="outline" onClick={() => navigate("/privacy")}>Privacy Policy</Button><Button variant="outline" onClick={() => navigate("/terms")}>Terms of Service</Button></div> :
          <p className="text-sm text-muted-foreground">{section === "Language" ? "English is currently supported." : "These preferences are not available yet."}</p>}
        </DialogContent>
      </Dialog>
    </div>
  );
};
