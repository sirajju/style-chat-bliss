import { clearNativeShares } from "@/lib/android-media-picker";
import { ImportChats } from "./ImportChats";
import { CallHistory } from "./CallHistory";
import { Phone } from "lucide-react";
import { InstallBliss } from "./InstallBliss";
import { PushSettings } from "./PushSettings";
import { BlissVault } from "./vault/BlissVault";
import { LocalSearchPanel } from "./search/LocalSearchPanel";
import { DeviceTransferPanel } from "./transfer/DeviceTransferPanel";
import { AccountSecurity } from "./AccountSecurity";
import type { useMessageAlerts } from "@/hooks/use-message-alerts";
import { clearAccountDrafts } from "@/lib/chat-drafts";
import { clearAllStickerUsage } from "@/lib/sticker-usage";
import { clearMessageStore } from "@/lib/message-store";
import { StickerSendSettings } from "./stickers/StickerSendSettings";
import { detectPlatform } from "@/lib/platform";
import { clearNativePush } from "@/lib/android-push";

import { useContext, useEffect, useRef, useState } from 'react';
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
  Lock,
  Search,
  Smartphone,
  SmilePlus,
  Sticker,
  Type,
  Users,
  HardDrive,
  RotateCcw,
} from 'lucide-react';
import { AccountsPanel } from "./accounts/AccountsPanel";
import { ChatTextSettings, PhotoQualitySetting } from "./settings/N58Settings";
import { ResetAccountPage } from "./settings/ResetAccountPage";
import { ChatBackupSetting } from './ExportChat';
import { SETTINGS_SECTION_KEY } from '@/lib/settings-section';
import { Button } from '@/components/ui/button';
import { Avatar, AvatarImage, AvatarFallback } from '@/components/ui/avatar';
import { AppearanceSettings } from './appearance/AppearanceSettings';
import { InfoPrivacySetting, PhotoPrivacySetting } from './PhotoPrivacySetting';
import { BlockedContacts } from './BlockedContacts';
import { LinkedDevices } from './LinkedDevices';
import { RecoveryKeySetting } from './RecoveryKey';
import { AppLockSettings } from './security/AppLockSettings';
import { PrivacyDashboard } from './privacy/PrivacyDashboard';
import { SelfHostingDashboard } from './server/SelfHostingDashboard';
import { PlatformConnectionCard } from './android/PlatformConnectionCard';
import { useTheme } from "@/contexts/ThemeContext";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useLocation, useNavigate } from "react-router-dom";
import type { ActivePanel } from "@/pages/Index";

import { AccountIdContext } from "@/auth/Protected";
import { chunkedVideoEnabled, setChunkedVideoEnabled } from "@/lib/video-chunks";
import { Switch } from "@/components/ui/switch";

import { useOwnProfile } from '@/hooks/use-own-profile';
import { QuickReactionSettings } from "./reactions/QuickReactionSettings";
import { DEFAULT_QUICK_REACTION, type QuickReactionPreference } from "@/lib/quick-reaction";
import { ProfileLoadFeedback } from './ProfileLoadFeedback';

interface SettingsPanelProps {
  alerts: ReturnType<typeof useMessageAlerts>;
  quickReaction?: QuickReactionPreference;
  onQuickReactionChange?: (value: QuickReactionPreference) => void;
  onBack: () => void;
  onPanelChange?: (panel: ActivePanel) => void;
}

export const SettingsPanel = ({ alerts, onBack, onPanelChange, quickReaction = DEFAULT_QUICK_REACTION, onQuickReactionChange = () => {} }: SettingsPanelProps) => {
  const {theme, setTheme} = useTheme();
  const native = detectPlatform() === "android";
  const accountId = useContext(AccountIdContext);
  const [chunkedVideo, setChunkedVideo] = useState(() => chunkedVideoEnabled(accountId));
  const {toast} = useToast();
  const {fetch: logout, loading: loggingOut} = useAxios();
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
  const [resetPage, setResetPage] = useState(false);
  const sectionTrigger = useRef<HTMLButtonElement | null>(null);
  useEffect(() => {
    if (!wanted.anchor) return;
    const timer = setTimeout(() => document.getElementById(wanted.anchor)?.scrollIntoView({ block: "start", behavior: "smooth" }), 400);
    return () => clearTimeout(timer);
  }, [wanted]);
  const preview = useLocation().pathname === '/preview';
  const { state: profileState, profile, signedIn: profileSignedIn, retry: retryProfile, readyFocus } = useOwnProfile<HTMLHeadingElement>(preview);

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
        { icon: Shield, label: 'Security', description: 'Passkeys, verify email and save a recovery code' },
        { icon: Lock, label: 'Bliss Vault', description: 'Zero-knowledge encrypted private notes' },
        { icon: Shield, label: 'Privacy', description: 'Profile photo, blocked contacts, devices, recovery key' },
        { icon: Bell, label: 'Notifications', description: native ? 'In-app alerts and Android notifications' : 'In-app alerts, browser alerts and Web Push' },
        ...(!native ? [{ icon: Users, label: 'Accounts', description: 'Add, switch or sign out of accounts on this browser' }] : []),
        { icon: RotateCcw, label: 'Reset account', description: 'Delete your chats and data but stay signed in', danger: true },
      ]
    },
    {
      title: 'Chats',
      items: [
        { icon: SmilePlus, label: 'Reactions', description: 'Double-tap and favourite emoji' },
        { icon: Sticker, label: 'Stickers & GIFs', description: 'Confirm before sending, recent stickers' },
        { icon: Type, label: 'Text size', description: 'Size of message text on this device' },
        { icon: Type, label: 'Chat font', description: 'System, Rounded, Serif or Monospace' },
        { icon: HardDrive, label: 'Storage and data', description: 'Photo upload quality' },
        { icon: Search, label: 'Local search', description: 'Search your encrypted message index' },
        { icon: Smartphone, label: 'Device transfer', description: 'Encrypted pairing bundle to another device' },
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

  const signOut = async () => {const {status} = await logout("/auth/logout", {method:"POST"}); if(status===200) { await Promise.all([clearNativePush(), clearNativeShares(), accountId ? clearMessageStore(String(accountId)) : undefined]); clearAccountDrafts(); clearAllStickerUsage(); navigate("/login", {replace:true}); } else toast({title:"Sign out failed",variant:"destructive"});};
  if (resetPage && !preview) return <ResetAccountPage onBack={() => setResetPage(false)} />;

  return (
    <div className="flex-1 min-h-0 flex flex-col overflow-hidden bg-background min-w-0">
      {/* Header */}
      <div className="bliss-panel-header shrink-0 px-4 py-3">
        <div className="flex items-center space-x-3">
          <Button variant="ghost" size="icon" className="rounded-lg text-muted-foreground" aria-label="Back" onClick={onBack}>
            <ArrowLeft size={20} />
          </Button>
          <h1 className="text-xl font-semibold">Settings</h1>
        </div>
      </div>

      <div className="flex-1 min-h-0 overflow-y-auto overscroll-contain"><div className="mx-auto w-full max-w-3xl px-2 sm:px-5">
        {/* Profile Section */}
        <div className="p-4 sm:p-6 border-b border-border">
          {profileSignedIn && !profile ? <ProfileLoadFeedback state={profileState} onRetry={retryProfile} compact /> : (
            <div className="flex items-center gap-4">
              <Avatar className="w-16 h-16 shrink-0">
                <AvatarImage src={profile?.avatar} alt="Your profile photo" />
                <AvatarFallback>{initials || <User size={24} />}</AvatarFallback>
              </Avatar>
              <div className="flex-1 min-w-0">
                {!profile ? <p className="text-muted-foreground">Sign in to view your profile.</p> : (
                  <>
                    <div className="flex items-center gap-2">
                      <h2 ref={readyFocus} tabIndex={-1} className="text-xl font-semibold [overflow-wrap:anywhere] min-w-0 text-foreground">{profile.name}</h2>
                      <Button type="button" variant="ghost" size="icon" aria-label="Edit profile"
                        onClick={() => onPanelChange?.("profile")} className="h-11 w-11 shrink-0 text-muted-foreground">
                        <Edit size={18} />
                      </Button>
                    </div>
                    {profile.about && <p className="text-muted-foreground [overflow-wrap:anywhere]">{profile.about}</p>}
                  </>
                )}
              </div>
            </div>
          )}
        </div>

        <InstallBliss/>
        {/* Quick Settings */}
        <div className="p-4 border-b border-border">
          <h3 className="text-sm font-semibold text-muted-foreground mb-3">
            Quick Settings
          </h3>
          <div className="divide-y divide-border" >
            <div className="flex items-center justify-between gap-3 py-3">
              <div>
                <p className="font-medium">Message alerts</p>
                <p className="text-sm text-muted-foreground">Show the sender and a message preview in Bliss while viewing other chats.</p>
              </div>
              <Switch className="bliss-settings-switch" aria-label="Message alerts" disabled={!alerts.signedIn || alerts.pending}
                checked={alerts.mode !== "off"} onCheckedChange={on => alerts.change(on ? "app" : "off")} />
            </div>
            <div className="flex items-center justify-between gap-3 py-3">
              <div className="min-w-0">
                <p className="font-medium">Read receipts</p>
                <p className="text-sm text-muted-foreground">Let senders see when you read messages. Your unread counts still update when disabled.</p>
              </div>
              {receipts !== null && !preview ? <Switch className="bliss-settings-switch" aria-label="Read receipts" checked={receipts} disabled={receiptsLoading} onCheckedChange={saveReceipts} /> : <span role="status" className="text-sm text-muted-foreground">{preview ? 'Sign in to configure' : receiptsError ? 'Unavailable' : 'Loading…'}</span>}
            </div>
            {receiptsError && <Button variant="outline" size="sm" disabled={receiptsLoading} onClick={() => setReceiptsRetry(n => n + 1)}>Retry read receipts</Button>}
            {!preview && accountId && <div className="flex items-center justify-between gap-3 py-3">
              <div className="min-w-0">
                <p className="font-medium">Progressive encrypted video (experimental)</p>
                <p className="text-sm text-muted-foreground">New encrypted videos can play and seek before downloading completely. Recipients must use an updated Bliss client. Applies on this device only.</p>
              </div>
              <Switch className="bliss-settings-switch" aria-label="Progressive encrypted video" checked={chunkedVideo} onCheckedChange={enabled => {
                if (setChunkedVideoEnabled(accountId, enabled)) setChunkedVideo(enabled);
                else toast({ title: "Video preference couldn't be saved", variant: "destructive" });
              }} />
            </div>}
          </div>
        </div>

        <div className="p-4 border-b border-border">
          <div className="flex items-center justify-between gap-3 py-3">
            <div>
              <p className="font-medium">Show connection status</p>
              <p className="text-sm text-muted-foreground">Allow chat contacts to see whether your app is connected. Typing and read receipts are separate.</p>
            </div>
            {showPresence !== null && !preview ? <Switch className="bliss-settings-switch" aria-label="Show connection status" checked={showPresence} disabled={privacyLoading} onCheckedChange={savePresence} /> : <span role="status" className="text-sm text-muted-foreground">{preview ? 'Sign in to configure' : privacyError ? 'Unavailable' : 'Loading…'}</span>}
          </div>
          {privacyError && <Button variant="outline" size="sm" onClick={() => setPrivacyRetry(n => n + 1)}>Retry</Button>}
        </div>

        {/* Settings Sections */}
        <div className="pb-6">
          {settingSections.map((section, sectionIndex) => (
            <div key={sectionIndex} className="p-4">
              <h3 className="text-sm font-semibold text-muted-foreground mb-3">
                {section.title}
              </h3>
              <div className="space-y-1">
                {section.items.map((item, itemIndex) => (
                  <button
                    key={itemIndex}
                    onClick={event => {
                      if (item.label === "Profile") onPanelChange?.("profile");
                      else if (item.label === "Reset account") { if (preview) toast({ title: "Sign in to reset your account" }); else setResetPage(true); }
                      else { sectionTrigger.current = event.currentTarget; setSection(item.label); }
                    }}
                    className="bliss-row-focus flex w-full items-center gap-3 rounded-lg px-2 py-3 text-left transition-colors hover:bg-accent"
                  >
                    <div className={`grid h-10 w-10 shrink-0 place-items-center rounded-lg ${"danger" in item && item.danger ? "bg-red-100 text-red-600 dark:bg-red-950/50 dark:text-red-300" : "bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]"}`}>
                      <item.icon className="shrink-0" size={20} />
                    </div>
                    <div className="min-w-0 flex-1">
                      <div className={`font-medium ${"danger" in item && item.danger ? "text-red-600 dark:text-red-400" : "text-foreground"}`}>{item.label}</div>
                      <div className="text-sm text-muted-foreground">{item.description}</div>
                    </div>
                    <ChevronRight className="shrink-0 text-muted-foreground" size={20} />
                  </button>
                ))}
              </div>
            </div>
          ))}
        </div>

        {/* Logout Button */}
        <div className="p-4 border-t border-border">
          <Button 
            variant="destructive" 
            className="bliss-danger-button w-full py-3"
            disabled={loggingOut} onClick={() => void signOut()}
          >
            Sign Out
          </Button>
        </div>
      </div></div>
      <Dialog open={!!section} onOpenChange={open => !open && setSection(null)}>
        <DialogContent data-bliss-dialog-purpose="settings-section" onCloseAutoFocus={event => {
          if (document.querySelector('[data-bliss-dialog-purpose="settings-section"][data-state="open"]')) { event.preventDefault(); return; }
          if (sectionTrigger.current?.isConnected) { event.preventDefault(); sectionTrigger.current.focus({ preventScroll: true }); }
          sectionTrigger.current = null;
        }} closeClassName={section === "Theme" ? "right-3 top-3 grid h-10 w-10 place-items-center rounded-lg opacity-100 hover:bg-muted" : undefined}
        className={`w-[calc(100%-1.5rem)] rounded-2xl ${section === "Theme" ? "max-h-[94dvh] flex max-w-[56rem] flex-col gap-0 overflow-hidden p-0" : "max-h-[90dvh] overflow-y-auto p-4 sm:p-6"}`}>
          <DialogHeader className={`shrink-0 pr-12 text-left ${section === "Theme" ? "border-b border-border px-5 py-4 sm:px-6" : ""}`}><DialogTitle>{section}</DialogTitle>{section === "Theme" && <DialogDescription>Personalize your chat. Changes appear instantly.</DialogDescription>}{section === "Reactions" && <DialogDescription className="sr-only">Customize the direct-chat reaction shortcut.</DialogDescription>}</DialogHeader>
          {section === "Security" ? (preview ? "Sign in to manage security" : <AccountSecurity/>) :
         section === "Bliss Vault" ? (preview || !accountId ? <p className="text-sm text-muted-foreground">Sign in to use Bliss Vault.</p> : <BlissVault ownerId={accountId} />) :
         section === "Local search" ? (preview || !accountId ? <p className="text-sm text-muted-foreground">Sign in to search your encrypted index.</p> : <LocalSearchPanel ownerId={String(accountId)} onNavigate={() => setSection(null)} />) :
         section === "Device transfer" ? (preview || !accountId ? <p className="text-sm text-muted-foreground">Sign in to transfer between devices.</p> : <DeviceTransferPanel ownerId={String(accountId)} />) :
         section === "Notifications" ? <div className="space-y-5">
            <div className="flex items-center justify-between gap-3 py-3">
              <span>Message alerts</span>
              <Switch className="bliss-settings-switch" aria-label="Message alerts" checked={alerts.mode !== "off"} disabled={!alerts.signedIn || alerts.pending}
                onCheckedChange={on => alerts.change(on ? "app" : "off")} />
            </div>
            {!native && <div className="flex items-center justify-between gap-3 py-3">
              <span>Browser alerts</span>
              <Switch className="bliss-settings-switch" aria-label="Browser alerts" checked={alerts.mode === "desktop"}
                disabled={!alerts.signedIn || !alerts.available || alerts.pending}
                onCheckedChange={on => on ? void alerts.enableDesktop() : alerts.change("app")} />
            </div>}
            {alerts.signedIn && <PushSettings onEnabled={()=>alerts.change("app")}/>}
            <p className="text-sm text-muted-foreground">
              {!alerts.signedIn ? "Sign in to manage alerts." : native ? "In-app alerts and Android background alerts can be managed separately. Muted or archived chats do not generate push alerts." : !alerts.available ? "Browser alerts require a supported browser on HTTPS or localhost." :
              "Browser alerts also enable in-app alerts. Keep Bliss open in a background tab to receive them. Sender names and message text stay hidden outside Bliss."}
            </p>
          </div> :
          section === "Call history" ? (preview?"Sign in to see calls":<CallHistory/>) :
          section === "Accounts" ? (preview ? <p className="text-sm text-muted-foreground">Sign in to manage accounts.</p> : <AccountsPanel onSignOutActive={signOut} />) :
          section === "Text size" || section === "Chat font" ? <ChatTextSettings /> :
          section === "Storage and data" ? <PhotoQualitySetting /> :
          section === "Stickers & GIFs" ? <StickerSendSettings accountId={accountId ? String(accountId) : null} disabled={preview} /> :
          section === "Reactions" ? <QuickReactionSettings preference={quickReaction} onChange={onQuickReactionChange} /> :
          section === "Theme" ? <div className="min-h-0 overflow-y-auto overscroll-contain px-4 py-4 sm:px-6 sm:py-5"><AppearanceSettings signedIn={!preview} /></div> :
          section === "Chat backup" ? <><ChatBackupSetting disabled={preview} /><ImportChats/></> :
          section === "Privacy" ? <div className="space-y-4"><PrivacyDashboard accountId={accountId ? String(accountId) : null} disabled={preview} /><AppLockSettings accountId={accountId ? String(accountId) : null} disabled={preview} /><PhotoPrivacySetting disabled={preview} /><InfoPrivacySetting disabled={preview} /><BlockedContacts disabled={preview} /><LinkedDevices disabled={preview} /><RecoveryKeySetting disabled={preview} /><p className="text-sm text-muted-foreground">Use Show connection status and Read receipts in Settings to manage visibility. Typing is separate. Turning read receipts back on does not immediately publish earlier reads, but later read receipts may imply them.</p></div> :
          section === "Help" || section === "About" ? <div className="space-y-4">{section === "About" && <><SelfHostingDashboard disabled={preview} /><PlatformConnectionCard /></>}<div className="flex flex-wrap gap-2"><Button variant="outline" onClick={() => navigate("/privacy")}>Privacy Policy</Button><Button variant="outline" onClick={() => navigate("/terms")}>Terms of Service</Button></div></div> :
          <p className="text-sm text-muted-foreground">{section === "Language" ? "English is currently supported." : "These preferences are not available yet."}</p>}
        </DialogContent>
      </Dialog>
    </div>
  );
};
