// The sums behind the speed test, apart from the page so they can be tested.

export const median = (times) => {
  const sorted = [...times].sort((a, b) => a - b), middle = sorted.length >> 1;
  return sorted.length % 2 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
};

/** The time nine out of ten requests stay under. */
export const slow = (times) => [...times].sort((a, b) => a - b)[Math.ceil(times.length * 0.9) - 1];

// Worth an extra part to look after only if people would notice it.
const CLEAR_MS = 40, CLEAR_SHARE = 0.25;
// On a shaky connection one route can look better by luck, so it also has to win this share of the rounds.
const CLEAR_WINS = 0.75;

/** "forwarder", "normal", "same", or "unsure" when too much failed. */
export function verdict({ normal, near, nearWins, normalWins, tried }) {
  if (!tried || Math.min(normal.length, near.length) < tried * 0.8) return "unsure";
  const a = median(normal), b = median(near);
  const clear = (fast, other, wins) => other - fast >= CLEAR_MS && other - fast >= other * CLEAR_SHARE && wins >= tried * CLEAR_WINS;
  return clear(b, a, nearWins) ? "forwarder" : clear(a, b, normalWins) ? "normal" : "same";
}

/**
 * Times both routes in turn, and swaps which goes first, so a change in signal hits both alike. The first request on
 * each is apart: it also opens the connection.
 */
export async function compare(time, rounds, step = () => {}) {
  const first = { normal: await time("normal"), near: await time("near") };
  const normal = [], near = [];
  let nearWins = 0, normalWins = 0;
  for (let i = 0; i < rounds; i++) {
    const pair = {};
    for (const route of i % 2 ? ["near", "normal"] : ["normal", "near"]) {
      const ms = await time(route);
      pair[route] = ms ?? Infinity;
      if (ms !== null) (route === "near" ? near : normal).push(ms);
    }
    if (pair.near < pair.normal) nearWins++;
    if (pair.normal < pair.near) normalWins++;
    step(i + 1, normal, near);
  }
  return { first, normal, near, nearWins, normalWins, tried: rounds };
}
