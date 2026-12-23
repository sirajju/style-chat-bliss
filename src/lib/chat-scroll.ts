/** Measure against the viewport the reader would have without the temporary
 * jump-control row. Counting that row as unread distance would make toggling
 * the row change the very condition that controls its visibility. */
export function chatScrollPosition(scrollHeight: number, scrollTop: number, clientHeight: number, controlHeight = 0) {
  const remaining = Math.max(0, scrollHeight - scrollTop - clientHeight - controlHeight);
  return {
    remaining,
    nearBottom: remaining < 96,
    // A small hysteresis band absorbs fractional zoom, integer clientHeight
    // and the brief resize while the control row enters/leaves the layout.
    showLatest: remaining >= (controlHeight > 0 ? 80 : 96),
    atEnd: remaining <= 1, // CSS-pixel rounding, including fractional zoom.
  };
}
