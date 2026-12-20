import { QUICK_REACTIONS, MORE_REACTIONS, myReaction, type Reaction } from "./reactions.ts";

export type QuickReactionPreference = { enabled: boolean; emoji: string };
export const REACTION_CHOICES = [...new Set([...QUICK_REACTIONS, ...MORE_REACTIONS])];
export const DEFAULT_QUICK_REACTION: QuickReactionPreference = { enabled: true, emoji: "❤️" };

export function normalizeQuickReaction(value: unknown): QuickReactionPreference {
  const v = value && typeof value === "object" ? value as Partial<QuickReactionPreference> : {};
  return {
    enabled: typeof v.enabled === "boolean" ? v.enabled : DEFAULT_QUICK_REACTION.enabled,
    emoji: typeof v.emoji === "string" && REACTION_CHOICES.includes(v.emoji) ? v.emoji : DEFAULT_QUICK_REACTION.emoji,
  };
}
export const quickReactionStorageKey = (account: string | null) => account
  ? "bliss.quick-reaction.v1.account:" + encodeURIComponent(account)
  : "bliss.quick-reaction.v1.preview";
export function readQuickReaction(account: string | null, storage?: Pick<Storage, "getItem">): QuickReactionPreference {
  try { return normalizeQuickReaction(JSON.parse((storage ?? localStorage).getItem(quickReactionStorageKey(account)) || "null")); }
  catch { return {...DEFAULT_QUICK_REACTION}; }
}
export function saveQuickReaction(account: string | null, preference: QuickReactionPreference, storage?: Pick<Storage, "setItem">) {
  try { (storage ?? localStorage).setItem(quickReactionStorageKey(account), JSON.stringify(normalizeQuickReaction(preference))); }
  catch { /* the preference still works in this session */ }
}
export function reactionChoices(favourite: string) {
  const emoji = normalizeQuickReaction({emoji:favourite}).emoji;
  const quick = [emoji, ...QUICK_REACTIONS.filter(e => e !== emoji)].slice(0, QUICK_REACTIONS.length);
  return {quick, more: REACTION_CHOICES.filter(e => !quick.includes(e))};
}
/** Same replace/remove contract as the explicit reaction picker. */
export const quickReactionValue = (reactions: Reaction[] | undefined, emoji: string) =>
  myReaction(reactions) === emoji ? "" : emoji;

type Tap = { message: string; x: number; y: number; time: number };
type Press = Tap & { pointer: number };
const delta = (a: Pick<Tap,"x"|"y">, b: Pick<Tap,"x"|"y">) => Math.hypot(a.x-b.x,a.y-b.y);

/** One recognizer per history, not per row. A scroll, blocked control,
 * second finger or movement cancels both taps; no timers or React renders. */
export class DoubleTapReaction {
  private first: Tap | null = null;
  private press: Press | null = null;
  cancel() { this.first = null; this.press = null; }
  down(press: Press) {
    if (this.press) this.cancel();
    if (this.first && (this.first.message !== press.message || press.time - this.first.time > 350 ||
      press.time < this.first.time || delta(this.first,press)>24)) this.first = null;
    this.press = press;
  }
  move(pointer: number, x: number, y: number) {
    if (this.press?.pointer === pointer && delta(this.press,{x,y})>10) this.cancel();
  }
  up(press: Press): string | null {
    const start=this.press;
    this.press=null;
    if (!start || start.pointer!==press.pointer || start.message!==press.message ||
      press.time<start.time || press.time-start.time>260 || delta(start,press)>12) {
      this.cancel(); return null;
    }
    const prior=this.first;
    if(prior && prior.message===press.message && press.time>=prior.time && press.time-prior.time<=400 && delta(prior,press)<=28) {
      this.cancel(); return press.message;
    }
    this.first=press;
    return null;
  }
}

export function quickReactEligible(message: {deleted?: boolean; system?: string; e2eeError?: boolean; attachment?: unknown; card?: unknown; text?: string}) {
  return !!message.text?.trim() && !message.deleted && !message.system && !message.e2eeError && !message.attachment && !message.card;
}
