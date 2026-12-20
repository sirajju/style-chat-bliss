import { mkdirSync, writeFileSync } from "node:fs";
import { resolve, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import { deflateSync } from "node:zlib";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const mediaDir = resolve(root, "shared", "assets", "benchmark-media");
const outFile = resolve(root, "shared", "protocol", "benchmark-dataset-v1.json");
mkdirSync(mediaDir, { recursive: true });

// Minimal pure-Node PNG writer (no external deps) producing realistic non-trivial 640x480 RGB images.
const crcTable = new Uint32Array(256);
for (let i = 0; i < 256; i++) {
  let c = i;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  crcTable[i] = c >>> 0;
}
function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) c = crcTable[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}
function chunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const tag = Buffer.from(type, "ascii");
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(Buffer.concat([tag, data])), 0);
  return Buffer.concat([len, tag, data, crc]);
}

function makeTestPng(index, width = 640, height = 480) {
  const palettes = [
    [[12, 95, 82], [20, 184, 166], [236, 253, 245]],
    [[15, 37, 55], [59, 130, 246], [224, 242, 254]],
    [[46, 16, 101], [139, 92, 246], [245, 243, 255]],
    [[76, 5, 25], [244, 63, 94], [255, 241, 242]],
    [[69, 26, 3], [245, 158, 11], [255, 251, 235]],
    [[15, 23, 42], [100, 116, 139], [241, 245, 249]],
  ];
  const [c0, c1, c2] = palettes[index % palettes.length];
  const raw = Buffer.alloc((width * 3 + 1) * height);
  // Deterministic LCG noise so PNG does not collapse to a tiny solid-color stream.
  let seed = (0x12345678 + index * 9973) >>> 0;
  for (let y = 0; y < height; y++) {
    const rowStart = y * (width * 3 + 1);
    raw[rowStart] = 0; // filter: None
    const fy = y / height;
    for (let x = 0; x < width; x++) {
      const fx = x / width;
      const dx = fx - (0.3 + 0.08 * index);
      const dy = fy - (0.35 + 0.06 * (index % 3));
      const ring = Math.sin(Math.sqrt(dx * dx + dy * dy) * 28) * 0.5 + 0.5;
      seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
      const noise = ((seed >>> 24) & 15) - 8;
      const t = Math.min(1, Math.max(0, fx * 0.5 + fy * 0.35 + ring * 0.15));
      const a = t < 0.5 ? c0 : c1;
      const b = t < 0.5 ? c1 : c2;
      const lt = t < 0.5 ? t * 2 : (t - 0.5) * 2;
      const p = rowStart + 1 + x * 3;
      raw[p] = Math.min(255, Math.max(0, Math.round(a[0] + (b[0] - a[0]) * lt + noise)));
      raw[p + 1] = Math.min(255, Math.max(0, Math.round(a[1] + (b[1] - a[1]) * lt + noise)));
      raw[p + 2] = Math.min(255, Math.max(0, Math.round(a[2] + (b[2] - a[2]) * lt + noise)));
    }
  }
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 2; // RGB
  ihdr[10] = 0;
  ihdr[11] = 0;
  ihdr[12] = 0;
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  return Buffer.concat([sig, chunk("IHDR", ihdr), chunk("IDAT", deflateSync(raw, { level: 6 })), chunk("IEND", Buffer.alloc(0))]);
}

const mediaFiles = [];
for (let i = 0; i < 6; i++) {
  const name = `photo-${i}.png`;
  const data = makeTestPng(i, 640, 480);
  writeFileSync(resolve(mediaDir, name), data);
  mediaFiles.push({ name, width: 640, height: 480, bytes: data.length });
}

// Deterministic 500-message workload matching Bliss sprite packs (Twemoji + modern Noto 17.0 fallback) and real images.
const samples = [
  "Hey! Testing real Bliss emoji sprites and decoded media 😁👍",
  "Twemoji pack with ZWJ sequence check 👩‍💻 and heart ❤️🔥",
  "😀🔥✨",
  "Modern Unicode 17 Noto fallback check 🫠🫡🩷",
  "Scroll performance across 500 messages — real bitmaps, real sprites, LRU cache 🚀📱",
  "Compact right-aligned latest-message pill stays wrap_content ✅",
  "Photo attachment decoded from bundled asset",
];

const messages = [];
for (let idx = 0; idx < 500; idx++) {
  const day = idx < 180 ? "Dec 18, 2026" : idx < 360 ? "Dec 19, 2026" : "Today";
  const hour = 9 + (Math.floor(idx / 30) % 12);
  const min = (idx * 7) % 60;
  const isOwn = idx % 3 !== 0;
  const hasMedia = idx % 7 === 6;
  const sample = samples[idx % samples.length];
  messages.push({
    id: idx + 1,
    text: hasMedia ? `Field test frame #${idx + 1} 📸` : `${sample} (#${idx + 1})`,
    isOwn,
    time: `${String(hour).padStart(2, "0")}:${String(min).padStart(2, "0")}`,
    day,
    status: idx > 495 ? "sent" : "read",
    media: hasMedia ? mediaFiles[Math.floor(idx / 7) % mediaFiles.length].name : null,
  });
}

const dataset = {
  version: 1,
  sourceRef: "4707b93",
  description: "Deterministic 500-message N0 benchmark dataset with Twemoji/Noto/Unicode-17 modern emojis and 6 real 640x480 PNG media assets.",
  mediaFiles,
  messageCount: messages.length,
  mediaMessageCount: messages.filter((m) => m.media !== null).length,
  messages,
};
writeFileSync(outFile, JSON.stringify(dataset), "utf8");
console.log(`Generated ${dataset.messageCount} messages (${dataset.mediaMessageCount} media) + ${mediaFiles.length} PNGs:`);
for (const f of mediaFiles) console.log(`  ${f.name}: ${f.bytes} bytes`);
