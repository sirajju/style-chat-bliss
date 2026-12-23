import { useId, type CSSProperties } from "react";
import { useTheme, type Wallpaper } from "@/contexts/ThemeContext";
import { GRADIENTS, wallpaperFor, wallpaperUrl } from "@/lib/appearance";

// One tile of the default doodle: original line drawings on a 24-unit grid,
// placed with a little rotation so the repeat is hard to spot.
const ICONS: Record<string, JSX.Element> = {
  bubble: <path d="M3 5a3 3 0 0 1 3-3h12a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3H10l-5 4v-4H6a3 3 0 0 1-3-3z" />,
  heart: <path d="M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.6-7 10-7 10z" />,
  star: <path d="M12 3l2.6 5.6 6 .7-4.5 4.1 1.2 6L12 16.4 6.7 19.4l1.2-6L3.4 9.3l6-.7z" />,
  plane: <path d="M3 11l18-8-6 18-3-7zM12 14l9-11" />,
  lock: <><rect x="5" y="11" width="14" height="10" rx="2" /><path d="M8 11V8a4 4 0 0 1 8 0v3M12 15v2" /></>,
  note: <><path d="M9 18V5l11-2v13" /><circle cx="6.5" cy="18" r="2.5" /><circle cx="17.5" cy="16" r="2.5" /></>,
  camera: <><rect x="3" y="7" width="18" height="13" rx="2" /><path d="M8 7l2-3h4l2 3" /><circle cx="12" cy="13.5" r="3.5" /></>,
  smile: <><circle cx="12" cy="12" r="9" /><path d="M8 14.5a5 5 0 0 0 8 0M9 9.5h.01M15 9.5h.01" /></>,
  moon: <path d="M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z" />,
  cup: <path d="M4 9h13v5a6 6 0 0 1-6 6h-1a6 6 0 0 1-6-6zM17 11h1.5a2.5 2.5 0 0 1 0 5H17M8 3c0 1.5 1 1.5 1 3M12 3c0 1.5 1 1.5 1 3" />,
  mail: <><rect x="3" y="5" width="18" height="14" rx="2" /><path d="M3 7l9 6 9-6" /></>,
  sparkle: <path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5L18 18M18 6l-2.5 2.5M8.5 15.5L6 18" />,
  leaf: <path d="M5 19c0-9 6-14 15-14 0 9-5 15-14 15M5 19c3-4 6-7 10-9" />,
  cloud: <path d="M7 18a4 4 0 0 1-.5-8A6 6 0 0 1 18 9a4.5 4.5 0 0 1-.5 9z" />,
  typing: <><rect x="2" y="7" width="20" height="10" rx="5" /><path d="M7.5 12h.01M12 12h.01M16.5 12h.01" /></>,
  pin: <path d="M12 21s-6-5.5-6-11a6 6 0 0 1 12 0c0 5.5-6 11-6 11zM12 12.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5z" />,
};

const PLACEMENT: [keyof typeof ICONS, number, number, number][] = [
  ["bubble", 14, 14, -12], ["heart", 80, 8, 10], ["star", 142, 20, -6], ["plane", 202, 12, 18],
  ["lock", 20, 76, 8], ["note", 88, 68, -15], ["camera", 150, 82, 12], ["smile", 206, 72, -8],
  ["moon", 10, 142, 15], ["cup", 72, 132, -5], ["mail", 136, 142, 20], ["sparkle", 198, 134, 0],
  ["leaf", 32, 200, -18], ["cloud", 98, 194, 6], ["typing", 160, 204, -10], ["pin", 214, 190, 14],
];

export function DoodlePattern({ className = "" }: { className?: string }) {
  const id = useId().replace(/:/g, "");
  return (
    <svg aria-hidden="true" className={`absolute inset-0 h-full w-full ${className}`}>
      <defs>
        <pattern id={`doodle-${id}`} width="240" height="240" patternUnits="userSpaceOnUse">
          <g fill="none" stroke="currentColor" strokeWidth="1.4" strokeLinecap="round" strokeLinejoin="round">
            {PLACEMENT.map(([icon, x, y, r], i) => (
              <g key={i} transform={`translate(${x} ${y}) rotate(${r} 12 12)`}>{ICONS[icon]}</g>
            ))}
          </g>
        </pattern>
      </defs>
      <rect width="100%" height="100%" fill={`url(#doodle-${id})`} />
    </svg>
  );
}

/** Wallpaper layers for a chat (or a preview of `spec`), placed behind the messages. */
export function ChatWallpaper({ chatId, spec }: { chatId?: string; spec?: Wallpaper }) {
  const { appearance, dark } = useTheme();
  const w = spec ?? wallpaperFor(appearance.chatWallpapers, appearance.wallpaper, chatId);
  let background: CSSProperties = {};
  if (w.kind === "color" && w.value) background = { backgroundColor: w.value };
  if (w.kind === "gradient" && w.value && GRADIENTS[w.value]) background = { backgroundImage: GRADIENTS[w.value] };
  if (w.kind === "image" && w.value) background = { backgroundImage: `url("${wallpaperUrl(w.value)}")`, backgroundSize: "cover", backgroundPosition: "center" };
  return (
    <div aria-hidden="true" className="pointer-events-none absolute inset-0 overflow-hidden">
      {w.kind === "doodle" ? (
        <div className="absolute inset-0 bg-teal-50/60 text-teal-900/[0.055] dark:bg-[hsl(194_24%_7%)] dark:text-teal-200/[0.045]">
          <DoodlePattern />
        </div>
      ) : w.kind === "none" ? (
        <div className="absolute inset-0 bg-background" />
      ) : (
        <div className="absolute inset-0 bg-muted" style={background} />
      )}
      {dark && w.dim > 0 && w.kind !== "none" && <div className="absolute inset-0 bg-black" style={{ opacity: w.dim / 100 }} />}
    </div>
  );
}
