import { Monitor, Moon, Sun } from "lucide-react";
import type { Appearance } from "@/contexts/ThemeContext";

export const THEME_MODES = [
  { id: "light", label: "Light", icon: Sun },
  { id: "dark", label: "Dark", icon: Moon },
  { id: "system", label: "System", icon: Monitor },
] as const satisfies readonly { id: Appearance["theme"]; label: string; icon: typeof Sun }[];
