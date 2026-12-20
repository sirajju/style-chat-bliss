import { detectPlatform } from "./platform";

type SystemUi = { setColor(options: { color: string }): Promise<void> };

/** CSS accent palette is authoritative; older APKs safely ignore this bridge. */
export function syncSystemBars() {
  const root = document.documentElement;
  const rgb = getComputedStyle(root).getPropertyValue(root.classList.contains("dark") ? "--teal-900" : "--teal-700").trim();
  const channels = rgb.split(/\s+/).map(Number);
  if (channels.length !== 3 || channels.some(value => !Number.isInteger(value) || value < 0 || value > 255)) return;
  const color = "#" + channels.map(value => value.toString(16).padStart(2, "0")).join("");
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", color);
  if (detectPlatform() !== "android") return;
  const bridge = (window as unknown as { Capacitor?: { Plugins?: { BlissSystemUi?: SystemUi } } }).Capacitor?.Plugins?.BlissSystemUi;
  try { void bridge?.setColor({ color }).catch(() => {}); } catch { /* Older native shell */ }
}
