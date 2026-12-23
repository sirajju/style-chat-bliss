import type { SendEffect } from "./message-fx";

/** Asks the effect layer (components/effects/SendEffects) to play an effect. */
export const EFFECT_EVENT = "bliss:send-effect";
export type EffectRequest = { effect: SendEffect; emoji?: string; preview?: boolean };
export const CANCEL_EFFECT_PREVIEW = "bliss:cancel-effect-preview";

const AUTO_KEY = "bliss.effects.auto";
const PLAYED_KEY = "bliss.effects.played";
const OPENED_KEY = "bliss.gifts.opened";

/** Whether effects play by themselves when a message first appears (default on). */
export function effectsAuto(): boolean {
  try { return localStorage.getItem(AUTO_KEY) !== "off"; } catch { return true; }
}
export function setEffectsAuto(on: boolean) {
  try { localStorage.setItem(AUTO_KEY, on ? "on" : "off"); } catch { /* storage unavailable */ }
}

export function playEffect(effect: SendEffect, emoji?: string, preview = false) {
  if (typeof window === "undefined" || window.matchMedia?.("(prefers-reduced-motion: reduce)").matches) return;
  window.dispatchEvent(new CustomEvent<EffectRequest>(EFFECT_EVENT, { detail: { effect, emoji, preview } }));
}

// Remembered per device, so each message celebrates once here and never again on scroll or reload.
function readSet(key: string): string[] {
  try { const v = JSON.parse(localStorage.getItem(key) || "[]"); return Array.isArray(v) ? v.filter(x => typeof x === "string") : []; } catch { return []; }
}
function addTo(key: string, id: string) {
  try {
    const list = readSet(key).filter(x => x !== id);
    list.push(id);
    localStorage.setItem(key, JSON.stringify(list.slice(-800)));
  } catch { /* storage unavailable */ }
}
const playedNow = new Set<string>(); // also covers storage being unavailable

export const effectPlayed = (id: string) => playedNow.has(id) || readSet(PLAYED_KEY).includes(id);

/** Records that a message's effect has played here, without playing it. */
export function markEffectPlayed(id: string) {
  playedNow.add(id);
  addTo(PLAYED_KEY, id);
}

/** The first time a message is seen on this device, its effect plays by itself. */
export function autoPlay(id: string, effect: SendEffect, emoji?: string) {
  if (effectPlayed(id)) return;
  playedNow.add(id);
  addTo(PLAYED_KEY, id);
  if (effectsAuto()) playEffect(effect, emoji);
}

export const giftOpened = (id: string) => readSet(OPENED_KEY).includes(id);
export const markGiftOpened = (id: string) => addTo(OPENED_KEY, id);
