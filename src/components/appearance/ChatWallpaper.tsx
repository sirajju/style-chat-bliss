import { useId, type CSSProperties } from "react";
import { useTheme, type Wallpaper } from "@/contexts/ThemeContext";
import { GRADIENTS, wallpaperFor, wallpaperUrl } from "@/lib/appearance";

// One tile of the default doodle: original line drawings on a 24-unit grid, scattered over a seamless
// 360-unit tile with mixed sizes and tilts (scripts/generate-doodle.mjs writes PLACEMENT).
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
  phone: <path d="M6 3h3l2 5-2.5 1.5a11 11 0 0 0 5 5L15 12l5 2v3a2 2 0 0 1-2 2A16 16 0 0 1 4 5a2 2 0 0 1 2-2z" />,
  gift: <path d="M4 10h16v10H4zM3 7h18v3H3zM12 7v13M12 7c-1-3-5-4-5-1.5S10 7 12 7c2 0 5-.5 5-2.5S13 4 12 7" />,
  sun: <path d="M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 2v2M12 20v2M2 12h2M20 12h2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" />,
  headphones: <path d="M4 15v-3a8 8 0 0 1 16 0v3M4 15a2 2 0 0 1 2-2h1v7H6a2 2 0 0 1-2-2zM20 15a2 2 0 0 0-2-2h-1v7h1a2 2 0 0 0 2-2z" />,
  balloon: <path d="M12 3a6 6 0 0 1 6 6c0 4-3.5 7-6 7s-6-3-6-7a6 6 0 0 1 6-6zM12 16l-1 2h2zM12 18c0 2-2 2-1 4" />,
  umbrella: <path d="M3 12a9 9 0 0 1 18 0zM12 12v7a2 2 0 0 1-4 0" />,
  cat: <path d="M5 9V4l4 3h6l4-3v5a7 7 0 0 1-14 0zM9.5 11h.01M14.5 11h.01M10.5 14.5h3" />,
  pizza: <path d="M12 21 3 6a14 14 0 0 1 18 0zM5.5 9.5a11 11 0 0 1 13 0M10 12h.01M13 15h.01M14 11h.01" />,
  clock: <path d="M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 7v5l3 2" />,
  flower: <path d="M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM12 9c0-3 1-5 3-5 1 2 0 4-3 5zM12 9c0-3-1-5-3-5-1 2 0 4 3 5zM15 13c3 0 5 1 5 3-2 1-4 0-5-3zM9 13c-3 0-5 1-5 3 2 1 4 0 5-3zM12 15v6" />,
};

const PLACEMENT: [keyof typeof ICONS, number, number, number, number][] = [
  ["lock", 143, 103, 4, 1.03], ["plane", 220, 337, -15, 1.16], ["plane", 220, -23, -15, 1.16], ["leaf", 240, 109, -1, 1],
  ["cloud", 341, 30, 28, 1.1], ["cloud", -19, 30, 28, 1.1], ["mail", 97, 145, -16, 1.08], ["smile", 238, 199, 2, 1.11],
  ["typing", 96, 287, -7, 1.22], ["flower", 61, 88, 28, 0.97], ["sparkle", 313, 287, 22, 1.06], ["clock", 324, -12, 22, 0.92],
  ["clock", 324, 348, 22, 0.92], ["clock", -36, -12, 22, 0.92], ["clock", -36, 348, 22, 0.92], ["balloon", 14, -1, -7, 0.92],
  ["balloon", 14, 359, -7, 0.92], ["umbrella", 254, 47, 9, 0.88], ["gift", 210, 140, -1, 1.07], ["bubble", 165, 165, -18, 1.04],
  ["sun", 116, 32, 22, 1.13], ["moon", 210, 248, 2, 1.01], ["star", 10, 171, 23, 0.91], ["phone", 128, 228, 13, 1.12],
  ["pin", 329, 249, -18, 1.15], ["pin", -31, 249, -18, 1.15], ["cat", 6, 111, 24, 1.19], ["heart", 307, 122, 26, 1.18],
  ["headphones", 285, 162, 28, 1.07], ["cup", 131, 340, 13, 1.13], ["cup", 131, -20, 13, 1.13], ["note", 179, 77, -28, 1.04],
  ["camera", 171, 289, 2, 0.94], ["pizza", 1, 304, -27, 1.05], ["mail", 212, 49, 15, 0.9], ["gift", 64, 315, 23, 0.97],
  ["bubble", 62, 25, 13, 1.25], ["umbrella", 252, 311, -12, 0.97], ["sun", 23, 46, -24, 1.18], ["leaf", 35, 277, 1, 0.87],
  ["smile", 279, 11, 25, 1.22], ["phone", 322, 202, -9, 1.11], ["phone", -38, 202, -9, 1.11], ["typing", 77, 201, -15, 1.07],
  ["cup", 26, 217, -1, 1.13], ["note", 289, 245, 22, 1.03], ["balloon", 172, 30, -25, 1.09], ["moon", 291, 74, 20, 1.01],
  ["plane", 333, 87, -23, 1.07], ["plane", -27, 87, -23, 1.07], ["sparkle", 202, 181, -7, 1.09], ["pin", 117, 187, -5, 1.14],
  ["star", 84, 242, -22, 1.03], ["pizza", 41, 139, 15, 1.24], ["flower", 178, 343, 1, 0.86], ["flower", 178, -17, 1, 0.86],
  ["clock", 211, 296, -24, 1.03], ["cloud", 101, 89, -2, 0.98], ["heart", 134, 273, 18, 1.15], ["lock", 83, -10, -6, 1.06],
  ["lock", 83, 350, -6, 1.06], ["headphones", 169, 224, 15, 1.05], ["camera", 255, 271, 12, 0.99], ["cat", 288, 329, 26, 1.19],
  ["cat", 288, -31, 26, 1.19], ["moon", 329, 159, -25, 1.12], ["moon", -31, 159, -25, 1.12],
];

export function DoodlePattern({ className = "" }: { className?: string }) {
  const id = useId().replace(/:/g, "");
  return (
    <svg aria-hidden="true" className={`absolute inset-0 h-full w-full ${className}`}>
      <defs>
        <pattern id={`doodle-${id}`} width="360" height="360" patternUnits="userSpaceOnUse">
          <g fill="none" stroke="currentColor" strokeLinecap="round" strokeLinejoin="round">
            {PLACEMENT.map(([icon, x, y, r, size], i) => (
              <g key={i} strokeWidth={(1.5 / size).toFixed(2)} transform={`translate(${x} ${y}) rotate(${r} 12 12) translate(12 12) scale(${size}) translate(-12 -12)`}>{ICONS[icon]}</g>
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
        <div className="absolute inset-0 bg-[#efeae2] text-[#54402c]/[0.09] dark:bg-[#0b141a] dark:text-white/[0.075]">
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
