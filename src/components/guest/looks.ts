import { useSyncExternalStore } from "react";
import type { CSSProperties } from "react";

/** The Android app's styles with their colour themes (Styles.kt and Paints.kt), for the pages seen before signing in. */
type Paint = { bright: string; deep: string; text: string; on: string; tint: string; page: string };
const lime: Paint = { bright: "#CFE14F", deep: "#8BA033", text: "#5F7016", on: "#2F3A10", tint: "#EDF3C9", page: "#F4F6F4" };
const ocean: Paint = { bright: "#8ECFF6", deep: "#3A86C2", text: "#1D6296", on: "#0B2A3F", tint: "#DCEEFA", page: "#F1F5F8" };

export type GuestLook = { id: string; about: string; sky: string; night: string; paint: Paint };
export const guestLooks: GuestLook[] = [
  { id: "Garden", about: "Sprouts on a hill", sky: "#CDEBF3", night: "#17303A", paint: lime },
  { id: "Cats", about: "Cats on a shelf", sky: "#FFE2BD", night: "#3A2A1C", paint: { bright: "#F7C76E", deep: "#BF8420", text: "#85590D", on: "#3D2803", tint: "#FAEDD0", page: "#F8F5EF" } },
  { id: "Rainy", about: "A frog in the rain", sky: "#B9D9E4", night: "#1B333D", paint: ocean },
  { id: "Space", about: "An astronaut out for a walk", sky: "#CFC0F2", night: "#241C42", paint: { bright: "#CDB6F5", deep: "#8868C8", text: "#6A47AB", on: "#2A174C", tint: "#EDE6FA", page: "#F6F4F9" } },
  { id: "Snacks", about: "Chai and a samosa", sky: "#FFD3C2", night: "#3D241B", paint: { bright: "#FBAE92", deep: "#D5623D", text: "#A34320", on: "#45180B", tint: "#FCE6DD", page: "#F9F5F3" } },
  { id: "Ocean", about: "An octopus and friends", sky: "#B5E2EA", night: "#12323F", paint: ocean },
  { id: "Forest", about: "A fox in the woods", sky: "#DCE9C9", night: "#1A2C2A", paint: { bright: "#8FE3C6", deep: "#2F9A7C", text: "#17705A", on: "#07302A", tint: "#D9F3EA", page: "#F0F6F3" } },
  { id: "Festival", about: "Whatever there is to celebrate", sky: "#F9D3DF", night: "#33203A", paint: { bright: "#F8ABC0", deep: "#CC587B", text: "#A5365A", on: "#481022", tint: "#FBE4EA", page: "#F9F4F5" } },
];

/** Festival follows the year, as in the app: lamps in autumn, snow in winter, otherwise a party. */
export function artName(id: string, month = new Date().getMonth() + 1): string {
  return id !== "Festival" ? id : [12, 1, 2].includes(month) ? "FestivalSnow" : [9, 10, 11].includes(month) ? "Festival" : "FestivalParty";
}

export const lookVars = ({ sky, night, paint }: GuestLook) => ({
  "--g-day": sky, "--g-night": night, "--g-bright": paint.bright, "--g-deep": paint.deep, "--g-text": paint.text, "--g-on": paint.on, "--g-tint": paint.tint, "--g-page": paint.page,
}) as CSSProperties;

// The look picked on the landing page stays for sign-in, until the tab is closed.
const KEY = "bliss:guest-look";
const listeners = new Set<() => void>();
let current: string | null = null;
function read() {
  if (current === null) {
    try { current = sessionStorage.getItem(KEY); } catch { /* private mode: the first look */ }
    if (!guestLooks.some(l => l.id === current)) current = guestLooks[0].id;
  }
  return current as string;
}
export function pickLook(id: string) {
  current = id;
  try { sessionStorage.setItem(KEY, id); } catch { /* only for this page then */ }
  listeners.forEach(l => l());
}
const watch = (l: () => void) => { listeners.add(l); return () => { listeners.delete(l); }; };
export function useGuestLook(): GuestLook {
  const id = useSyncExternalStore(watch, read);
  return guestLooks.find(l => l.id === id) ?? guestLooks[0];
}

const watchDark = (l: () => void) => {
  const seen = new MutationObserver(l);
  seen.observe(document.documentElement, { attributes: true, attributeFilter: ["class"] });
  return () => seen.disconnect();
};
export const useDark = () => useSyncExternalStore(watchDark, () => document.documentElement.classList.contains("dark"));
