/** CSS-pixel thresholds; no velocity shortcut, so a small flick cannot reply. */
export const SWIPE_LOCK = 12;
export const SWIPE_REPLY_DISTANCE = 54;
export const SWIPE_MAX_OFFSET = 42;
export type SwipeDirection = -1 | 1;
export type SwipeIntent = "pending" | "cancel" | SwipeDirection;

/** Lock once; vertical and ambiguous diagonal starts belong to scrolling. */
export function swipeIntent(dx: number, dy: number): SwipeIntent {
  const x = Math.abs(dx), y = Math.abs(dy);
  if (Math.max(x, y) < SWIPE_LOCK) return "pending";
  if (x >= SWIPE_LOCK && x >= 1.5 * y) return dx > 0 ? 1 : -1;
  return "cancel";
}

export function swipeDistance(direction: SwipeDirection, dx: number, dy: number): number {
  const forward = Math.max(0, direction * dx);
  // Reversing or moving mostly vertically never arms the reply.
  return forward >= 1.5 * Math.abs(dy) ? forward : 0;
}

export function swipeOffset(direction: SwipeDirection, distance: number): number {
  return direction * Math.min(SWIPE_MAX_OFFSET, distance * 0.7);
}
