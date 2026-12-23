import { Button } from "@/components/ui/button";
import {
  DropdownMenu, DropdownMenuContent, DropdownMenuLabel,
  DropdownMenuRadioGroup, DropdownMenuRadioItem, DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useTheme } from "@/contexts/ThemeContext";
import { THEME_MODES } from "@/lib/theme-modes";

export function ThemeToggle() {
  const { theme, setTheme } = useTheme();
  const selected = THEME_MODES.find(mode => mode.id === theme) ?? THEME_MODES[2];
  const Icon = selected.icon;
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="icon" className="h-10 w-10 rounded-lg text-muted-foreground"
          aria-label={`Theme: ${selected.label}`} title={`Theme: ${selected.label}`}>
          <Icon className="h-5 w-5" aria-hidden="true" />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" collisionPadding={8} className="bliss-menu w-48 rounded-xl p-1.5 shadow-lg">
        <DropdownMenuLabel className="px-2 text-xs font-semibold text-muted-foreground">Theme</DropdownMenuLabel>
        <DropdownMenuRadioGroup value={theme} onValueChange={value => {
          const mode = THEME_MODES.find(m => m.id === value);
          if (mode) setTheme(mode.id);
        }}>
          {THEME_MODES.map(mode => (
            <DropdownMenuRadioItem key={mode.id} value={mode.id} className="bliss-menu-row pl-8">
              <mode.icon className="h-4 w-4" aria-hidden="true" />{mode.label}
            </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
