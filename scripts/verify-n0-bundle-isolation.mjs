import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, resolve } from "node:path";

const args = process.argv.slice(2);
const expectBench = args.includes("--expect-bench");
const targetDir = resolve(args.find(a => a !== "--expect-bench") ?? "dist");

function listFiles(dir) {
  const out = [];
  for (const name of readdirSync(dir)) {
    const full = join(dir, name);
    const stat = statSync(full);
    if (stat.isDirectory()) out.push(...listFiles(full));
    else out.push({ name, full });
  }
  return out;
}

const files = listFiles(targetDir);
const benchFileRe = /(?:^|[-_.])photo-\d|benchmark-dataset|N0Benchmark/i;
const benchJsRe = /BLISS_TTFD_MS|n0-benchmark|benchmark-dataset-v1/;

const matchedFiles = files.filter(f => benchFileRe.test(f.name));
const jsFiles = files.filter(f => f.name.endsWith(".js"));
const jsHits = [];
let hasTtfdMarker = false;
for (const f of jsFiles) {
  const text = readFileSync(f.full, "utf8");
  if (text.includes("BLISS_TTFD_MS")) hasTtfdMarker = true;
  const hit = text.match(benchJsRe);
  if (hit) jsHits.push(`${f.name}:${hit[0]}`);
}

if (expectBench) {
  const photos = files.filter(f => /^photo-\d.*\.png$/i.test(f.name));
  if (photos.length !== 6) {
    console.error(`FAIL: Expected 6 benchmark PNGs in ${targetDir}, found ${photos.length}`);
    process.exit(1);
  }
  if (!matchedFiles.some(f => /benchmark-dataset/i.test(f.name))) {
    console.error(`FAIL: Missing benchmark-dataset chunk in ${targetDir}`);
    process.exit(1);
  }
  if (!matchedFiles.some(f => /N0Benchmark/i.test(f.name))) {
    console.error(`FAIL: Missing N0Benchmark chunk in ${targetDir}`);
    process.exit(1);
  }
  if (!hasTtfdMarker) {
    console.error(`FAIL: Missing BLISS_TTFD_MS marker in ${targetDir}`);
    process.exit(1);
  }
  console.log(`PASS (benchmark bundle): ${photos.length} PNGs, dataset + N0Benchmark + BLISS_TTFD_MS present in ${targetDir}`);
} else {
  if (matchedFiles.length > 0) {
    console.error(`FAIL: Benchmark files leaked into production bundle ${targetDir}: ${matchedFiles.map(f => f.name).join(", ")}`);
    process.exit(1);
  }
  if (jsHits.length > 0) {
    console.error(`FAIL: Benchmark identifiers leaked into production JS in ${targetDir}: ${jsHits.join(", ")}`);
    process.exit(1);
  }
  console.log(`PASS (production isolation): 0 benchmark files and 0 benchmark JS markers in ${targetDir}`);
}
