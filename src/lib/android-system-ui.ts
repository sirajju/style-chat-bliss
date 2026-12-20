import { detectPlatform } from "./platform";

type SystemUi = { setColor(options: { color: string }): Promise<void> };

/** System chrome follows the neutral app surface, never a user-selected accent. */
export function syncSystemBars() {
  const root = document.documentElement;
  const surface = getComputedStyle(root).getPropertyValue("--bliss-system-bar").trim();
  const color = /^#[0-9a-fA-F]{6}$/.test(surface) ? surface : root.classList.contains("dark") ? "#0c1318" : "#ffffff";
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", color);
  if (detectPlatform() !== "android") return;
  const bridge = (window as unknown as { Capacitor?: { Plugins?: { BlissSystemUi?: SystemUi } } }).Capacitor?.Plugins?.BlissSystemUi;
  try { void bridge?.setColor({ color }).catch(() => {}); } catch { /* Older native shell */ }
}
