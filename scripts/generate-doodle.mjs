// Scatters the doodle icons over one seamless tile, like WhatsApp's chat background:
// irregular spacing, mixed sizes and tilts, neighbours never the same icon. Writes PLACEMENT
// into ChatWallpaper.tsx; then run scripts/native-ui-icons.cjs for the Android drawable.
// Usage: node scripts/generate-doodle.mjs
import { readFileSync, writeFileSync } from "node:fs";

const file = "src/components/appearance/ChatWallpaper.tsx";
const source = readFileSync(file, "utf8");
const icons = [...source.matchAll(/^ {2}(\w+): </gm)].map(m => m[1]);
const TILE = 360, GAP = 40, EDGE = 40;

let seed = 20261227;
const random = () => { seed = (seed + 0x6d2b79f5) | 0; let t = Math.imul(seed ^ (seed >>> 15), 1 | seed); t ^= t + Math.imul(t ^ (t >>> 7), 61 | t); return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
const wrap = d => Math.min(Math.abs(d), TILE - Math.abs(d));
const far = (a, b, gap) => Math.hypot(wrap(a.x - b.x), wrap(a.y - b.y)) >= gap;

// Poisson-disc sampling on a torus, so the tile repeats without seams.
const points = [];
for (let tries = 0; tries < 20000 && points.length < 60; tries++) {
  const p = { x: random() * TILE, y: random() * TILE };
  if (points.every(q => far(p, q, GAP))) points.push(p);
}
// Icons: shuffled bag, never the same as a close neighbour.
let bag = [];
for (const p of points) {
  const near = points.filter(q => q.icon && !far(p, q, GAP * 1.8)).map(q => q.icon);
  if (!bag.length) bag = [...icons].sort(() => random() - 0.5);
  const index = Math.max(0, bag.findIndex(icon => !near.includes(icon)));
  p.icon = bag.splice(index, 1)[0];
  p.r = Math.round(random() * 60 - 30);
  p.s = Math.round((0.85 + random() * 0.4) * 100) / 100;
}
// Icons near an edge also drawn on the other side, so they continue across the seam.
const rows = [];
for (const p of points) for (const dx of [0, -TILE, TILE]) for (const dy of [0, -TILE, TILE]) {
  const x = p.x - 12 + dx, y = p.y - 12 + dy;
  if (x > -EDGE && x < TILE && y > -EDGE && y < TILE) rows.push(`["${p.icon}", ${Math.round(x)}, ${Math.round(y)}, ${p.r}, ${p.s}]`);
}
const start = source.indexOf("const PLACEMENT");
const end = source.indexOf("];", start) + 2;
const lines = [];
for (let i = 0; i < rows.length; i += 4) lines.push("  " + rows.slice(i, i + 4).join(", ") + ",");
const block = `const PLACEMENT: [keyof typeof ICONS, number, number, number, number][] = [\n${lines.join("\n")}\n];`;
writeFileSync(file, source.slice(0, start) + block + source.slice(end));
console.log(`${points.length} icons, ${rows.length} placements`);
