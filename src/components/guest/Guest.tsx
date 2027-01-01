import "./guest.css";
import type { ReactNode } from "react";
import { guestArt } from "./guest-art";
import { artName, lookVars, useDark, useGuestLook, type GuestLook } from "./looks";

export type Mood = "Plain" | "Happy" | "Sleepy" | "Wow";

/** The page behind everything a guest sees: the colours of the Android app in the chosen look. */
export function GuestPage({ children, className = "" }: { children: ReactNode; className?: string }) {
  return <div className={"guest " + className} style={lookVars(useGuestLook())}>{children}</div>;
}

/** The app's scene. Wide: it goes on to the left as its own mirror image, so the land never ends. */
export function Scene({ look, wide = false, className = "" }: { look: GuestLook; wide?: boolean; className?: string }) {
  const art = guestArt[artName(look.id) + (useDark() ? "Night" : "Day")];
  // Each half is cut at the middle, so a shelf doesn't show its end there.
  const half = `<g clip-path="url(#g-half)">${art}</g>`;
  const html = wide ? `<clipPath id="g-half"><path d="M-1-900H400V300H-1z"/></clipPath><g transform="scale(-1 1)">${half}</g>${half}` : art;
  return <svg aria-hidden="true" className={"g-scene " + className} viewBox={wide ? "-346 0 692 140" : "0 0 346 140"} dangerouslySetInnerHTML={{ __html: html }} />;
}

/** One character. It stands on the lower edge of its box. */
export function Friend({ look, mood = "Plain", wave = false, className = "" }: { look: GuestLook; mood?: Mood; wave?: boolean; className?: string }) {
  const name = artName(look.id);
  const arm = wave && guestArt[name + "Arm"] ? `<g class="wave">${guestArt[name + "Arm"]}</g>` : "";
  return <svg aria-hidden="true" className={"g-friend " + className} viewBox={name === "Rainy" ? "-36 -96 112 98" : "-46 -88 92 90"}
    dangerouslySetInnerHTML={{ __html: guestArt[name + "Friend"] + guestArt[name + mood] + arm }} />;
}

/** A profile picture with what the look adds to it. */
export function Face({ look, letters, tone, size = 44 }: { look: GuestLook; letters: string; tone: string; size?: number }) {
  const name = look.id;
  const part = (p: string) => (guestArt[name + p] ?? "").replace(/@/g, tone);
  return <svg aria-hidden="true" viewBox="-29 -38 58 62" width={size} height={size * 62 / 58} className="shrink-0 overflow-visible"
    dangerouslySetInnerHTML={{ __html: `${part("Under")}<circle r="23" fill="${tone}"/><text y="5.5" text-anchor="middle" font-size="15" font-weight="700" fill="#5d4a63">${letters}</text>${part("Over")}` }} />;
}

export function Brand({ size = 40, className = "" }: { size?: number; className?: string }) {
  return <span className={"inline-flex items-center gap-2.5 font-bold tracking-tight " + className} style={{ fontSize: size * 0.58 }}>
    <img src="/bliss-mark.svg" alt="" width={size} height={size} />Bliss
  </span>;
}
