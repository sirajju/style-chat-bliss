export type ChatViewportMetrics = {
  layoutHeight: number; visualHeight: number; offsetTop: number; scale: number;
  baselineHeight: number; touch: boolean; editable: boolean; previouslyOpen?: boolean;
};

/** Only resize for a touch keyboard, not desktop zoom or browser toolbar movement. */
export function chatKeyboardViewport(m: ChatViewportMetrics) {
  const open = m.touch && (m.editable || m.previouslyOpen) && Math.abs(m.scale - 1) < 0.02 &&
    Math.max(m.layoutHeight, m.baselineHeight) - m.visualHeight >= 120;
  return open ? { height: Math.round(m.visualHeight), top: Math.max(0, Math.round(m.offsetTop)) } : null;
}
