// Timers offered for disappearing messages (seconds; 0 is off).
export const TIMER_OPTIONS = [
  { seconds: 86400, label: "24 hours" },
  { seconds: 7 * 86400, label: "7 days" },
  { seconds: 90 * 86400, label: "90 days" },
  { seconds: 0, label: "Off" },
];
export const timerLabel = (seconds?: number) => TIMER_OPTIONS.find(o => o.seconds === seconds && seconds)?.label;
