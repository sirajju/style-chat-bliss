import type { SendEffect } from "./message-fx";

/** Asks the effect layer (components/effects/SendEffects) to play an effect. */
export const EFFECT_EVENT = "bliss:send-effect";
export type EffectRequest = { effect: SendEffect; emoji?: string };

export function playEffect(effect: SendEffect, emoji?: string) {
  if (typeof window === "undefined" || window.matchMedia?.("(prefers-reduced-motion: reduce)").matches) return;
  window.dispatchEvent(new CustomEvent<EffectRequest>(EFFECT_EVENT, { detail: { effect, emoji } }));
}

/** Ids already celebrated in this tab, so scrolling back never replays them. */
const played = new Set<string>();
/** Plays a message's effect once, when it is new enough to be "just sent". */
export function playOnce(id: string, effect: SendEffect, sentAt?: number, emoji?: string) {
  if (played.has(id)) return;
  played.add(id);
  if (sentAt && Date.now() / 1000 - sentAt < 45) playEffect(effect, emoji);
}
