import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';

import { normalizeEmojiPack, type EmojiPack } from '@/lib/emoji/packs';

import { syncSystemBars } from "@/lib/android-system-ui";

const EMOJI_PACK_KEY = 'bliss.emoji-pack';

type Theme = 'dark' | 'light' | 'system';
export type Accent = 'emerald' | 'blue' | 'violet' | 'rose' | 'amber' | 'slate';
export type FontSize = 'small' | 'medium' | 'large';
export interface Wallpaper {
  kind: 'doodle' | 'color' | 'gradient' | 'image' | 'none';
  value?: string;
  /** 0–80: how much to darken the wallpaper in dark mode. */
  dim: number;
}
export interface Appearance {
  theme: Theme;
  accent: Accent;
  fontSize: FontSize;
  wallpaper: Wallpaper;
  chatWallpapers?: Record<string, Wallpaper>;
}

const DEFAULTS: Appearance = { theme: 'system', accent: 'emerald', fontSize: 'medium', wallpaper: { kind: 'doodle', dim: 30 } };
const STORAGE_KEY = 'bliss.appearance';
import { API_BASE } from '@/lib/api-base';

type ThemeProviderProps = {
  children: React.ReactNode;
  defaultTheme?: Theme;
  storageKey?: string;
};

type ThemeProviderState = {
  theme: Theme;
  setTheme: (theme: Theme) => void;
  appearance: Appearance;
  /** Change settings; saved on this device at once and to the account shortly after. */
  updateAppearance: (patch: Partial<Appearance>) => void;
  /** Load the account's settings (call once signed in). */
  refreshAppearance: () => Promise<void>;
  /** The resolved dark mode. */
  dark: boolean;
  emojiPack: EmojiPack;
  setEmojiPack: (pack: EmojiPack) => void;
};

const ThemeProviderContext = createContext<ThemeProviderState | undefined>(undefined);

const isTheme = (value: unknown): value is Theme => value === "light" || value === "dark" || value === "system";

function readLocal(legacyKey: string): Appearance {
  let saved: Partial<Appearance> | null = null;
  try {
    const value = JSON.parse(localStorage.getItem(STORAGE_KEY) || "null");
    if (value && typeof value === "object" && !Array.isArray(value)) saved = value;
  } catch { /* corrupt or inaccessible storage */ }
  let mode: Theme = "system";
  if (isTheme(saved?.theme)) mode = saved.theme;
  else {
    try {
      const legacy = localStorage.getItem(legacyKey);
      if (isTheme(legacy)) mode = legacy;
    } catch { /* fall back to system, as the pre-paint shell does */ }
  }
  return { ...DEFAULTS, ...saved, theme: mode, wallpaper: { ...DEFAULTS.wallpaper, ...saved?.wallpaper } };
}

export function ThemeProvider({ children, storageKey = 'vite-ui-theme', ...props }: ThemeProviderProps) {
  const [appearance, setAppearance] = useState<Appearance>(() => readLocal(storageKey));
  const [emojiPack, setPack] = useState<EmojiPack>(() => {
    try { return normalizeEmojiPack(localStorage.getItem(EMOJI_PACK_KEY)); }
    catch { return normalizeEmojiPack(null); }
  });
  const setEmojiPack = useCallback((pack: EmojiPack) => {
    setPack(pack);
    try { localStorage.setItem(EMOJI_PACK_KEY, pack); } catch { /* session preference still works */ }
  }, []);
  const [systemDark, setSystemDark] = useState(() => window.matchMedia('(prefers-color-scheme: dark)').matches);
  const synced = useRef(false); // the account's settings have been loaded
  const saveTimer = useRef<number>();

  useEffect(() => {
    const preference = window.matchMedia('(prefers-color-scheme: dark)');
    const change = () => setSystemDark(preference.matches);
    preference.addEventListener('change', change);
    return () => preference.removeEventListener('change', change);
  }, []);

  const dark = appearance.theme === 'system' ? systemDark : appearance.theme === 'dark';
  useEffect(() => {
    const root = window.document.documentElement;
    root.classList.toggle('dark', dark);
    root.classList.toggle('light', !dark);
    root.dataset.accent = appearance.accent;
    root.dataset.chatText = appearance.fontSize;
    syncSystemBars();
  }, [dark, appearance.accent, appearance.fontSize]);

  useEffect(() => {
    // The OS may restore bar appearance when returning from a native activity.
    window.addEventListener("bliss:android-resume", syncSystemBars);
    return () => window.removeEventListener("bliss:android-resume", syncSystemBars);
  }, []);

  const persist = useCallback((next: Appearance) => {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
      localStorage.setItem(storageKey, next.theme);
    } catch { /* appearance still works for this session */ }
    if (!synced.current) return;
    window.clearTimeout(saveTimer.current);
    saveTimer.current = window.setTimeout(() => {
      void window.fetch(API_BASE + '/appearance', {
        method: 'PUT', credentials: 'include', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(next),
      }).catch(() => { /* kept on this device; retried on the next change */ });
    }, 400);
  }, [storageKey]);

  const updateAppearance = useCallback((patch: Partial<Appearance>) => {
    setAppearance(prev => {
      const next = { ...prev, ...patch };
      persist(next);
      return next;
    });
  }, [persist]);

  const refreshAppearance = useCallback(async () => {
    try {
      const response = await window.fetch(API_BASE + '/appearance', { credentials: 'include' });
      if (!response.ok) return;
      const remote = { ...DEFAULTS, ...(await response.json()) } as Appearance;
      synced.current = true;
      setAppearance(remote);
      localStorage.setItem(STORAGE_KEY, JSON.stringify(remote));
    } catch { /* offline: keep this device's settings */ }
  }, []);

  const value = useMemo<ThemeProviderState>(() => ({
    theme: appearance.theme,
    setTheme: (theme: Theme) => updateAppearance({ theme }),
    appearance, updateAppearance, refreshAppearance, dark, emojiPack, setEmojiPack,
  }), [appearance, updateAppearance, refreshAppearance, dark, emojiPack, setEmojiPack]);

  return (
    <ThemeProviderContext.Provider {...props} value={value}>
      {children}
    </ThemeProviderContext.Provider>
  );
}

export const useTheme = () => {
  const context = useContext(ThemeProviderContext);
  if (context === undefined) throw new Error('useTheme must be used within a ThemeProvider');
  return context;
};
