/**
 * Minimal ZIP writer (stored, no compression): enough for chat exports, where
 * media is already compressed. UTF-8 names; files must stay under 4 GB.
 */
export type ZipEntry = { name: string; data: Uint8Array; date?: Date };

const CRC_TABLE = (() => {
  const t = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    t[n] = c >>> 0;
  }
  return t;
})();

export function crc32(data: Uint8Array): number {
  let c = 0xffffffff;
  for (let i = 0; i < data.length; i++)
    c = CRC_TABLE[(c ^ data[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

function dosTime(d: Date): [number, number] {
  const year = Math.max(1980, d.getFullYear());
  return [
    (d.getHours() << 11) | (d.getMinutes() << 5) | (d.getSeconds() >> 1),
    ((year - 1980) << 9) | ((d.getMonth() + 1) << 5) | d.getDate(),
  ];
}

export function makeZip(entries: ZipEntry[]): Blob {
  const enc = new TextEncoder();
  const parts: BlobPart[] = [];
  const central: Uint8Array[] = [];
  let offset = 0;
  for (const e of entries) {
    const name = enc.encode(e.name);
    const crc = crc32(e.data);
    const [time, date] = dosTime(e.date ?? new Date());
    const local = new DataView(new ArrayBuffer(30));
    local.setUint32(0, 0x04034b50, true);
    local.setUint16(4, 20, true);
    local.setUint16(6, 0x0800, true); // UTF-8 names
    local.setUint16(8, 0, true); // stored
    local.setUint16(10, time, true);
    local.setUint16(12, date, true);
    local.setUint32(14, crc, true);
    local.setUint32(18, e.data.length, true);
    local.setUint32(22, e.data.length, true);
    local.setUint16(26, name.length, true);
    local.setUint16(28, 0, true);
    parts.push(local.buffer, name, e.data);

    const c = new DataView(new ArrayBuffer(46));
    c.setUint32(0, 0x02014b50, true);
    c.setUint16(4, 20, true);
    c.setUint16(6, 20, true);
    c.setUint16(8, 0x0800, true);
    c.setUint16(10, 0, true);
    c.setUint16(12, time, true);
    c.setUint16(14, date, true);
    c.setUint32(16, crc, true);
    c.setUint32(20, e.data.length, true);
    c.setUint32(24, e.data.length, true);
    c.setUint16(28, name.length, true);
    c.setUint32(42, offset, true);
    const row = new Uint8Array(46 + name.length);
    row.set(new Uint8Array(c.buffer), 0);
    row.set(name, 46);
    central.push(row);
    offset += 30 + name.length + e.data.length;
  }
  const size = central.reduce((n, r) => n + r.length, 0);
  const end = new DataView(new ArrayBuffer(22));
  end.setUint32(0, 0x06054b50, true);
  end.setUint16(8, entries.length, true);
  end.setUint16(10, entries.length, true);
  end.setUint32(12, size, true);
  end.setUint32(16, offset, true);
  return new Blob([...parts, ...central, end.buffer], {
    type: "application/zip",
  });
}

// Only accept the stored, UTF-8 ZIP subset emitted above. Never extract paths
// to a filesystem or decompress arbitrary uploads.
export async function readZip(blob: Blob) {
  const files = new Map<string, Blob>();
  const invalid = () => new Error("Invalid or unsupported Bliss ZIP");
  if (blob.size < 22 || blob.size > 600 * 1024 * 1024) throw invalid();
  const end = new DataView(await blob.slice(-22).arrayBuffer());
  const count = end.getUint16(10, true),
    size = end.getUint32(12, true),
    start = end.getUint32(16, true);
  if (
    end.getUint32(0, true) !== 0x06054b50 ||
    end.getUint32(4, true) !== 0 ||
    end.getUint16(8, true) !== count ||
    end.getUint16(20, true) !== 0 ||
    !count ||
    size > 32 * 1024 * 1024 ||
    start + size !== blob.size - 22
  )
    throw invalid();
  const directory = new DataView(
    await blob.slice(start, start + size).arrayBuffer(),
  );
  const decoder = new TextDecoder("utf-8", { fatal: true });
  let pos = 0,
    offset = 0;
  for (let i = 0; i < count; i++) {
    const word = (n: number) => directory.getUint16(pos + n, true);
    const long = (n: number) => directory.getUint32(pos + n, true);
    if (
      pos + 46 > size ||
      long(0) !== 0x02014b50 ||
      word(8) !== 0x800 ||
      word(10) !== 0 ||
      long(20) !== long(24) ||
      word(30) ||
      word(32) ||
      word(34) ||
      long(42) !== offset
    )
      throw invalid();
    const length = word(28),
      bytes = long(20);
    if (
      !length ||
      length > 1024 ||
      pos + 46 + length > size ||
      bytes > 64 * 1024 * 1024 ||
      offset + 30 + length + bytes > start
    )
      throw invalid();
    const name = decoder.decode(
      new Uint8Array(directory.buffer, pos + 46, length),
    );
    if (
      files.has(name) ||
      name.includes("\\") ||
      name.includes("\0") ||
      name.split("/").some((p) => !p || p === "." || p === "..")
    )
      throw invalid();
    const header = new DataView(
      await blob.slice(offset, offset + 30 + length).arrayBuffer(),
    );
    if (
      header.getUint32(0, true) !== 0x04034b50 ||
      header.getUint16(6, true) !== 0x800 ||
      header.getUint16(8, true) !== 0 ||
      header.getUint32(14, true) !== long(16) ||
      header.getUint32(18, true) !== bytes ||
      header.getUint32(22, true) !== bytes ||
      header.getUint16(26, true) !== length ||
      header.getUint16(28, true) ||
      decoder.decode(new Uint8Array(header.buffer, 30)) !== name
    )
      throw invalid();
    offset += 30 + length;
    const file = blob.slice(offset, offset + bytes);
    if (crc32(new Uint8Array(await file.arrayBuffer())) !== long(16))
      throw invalid();
    files.set(name, file);
    offset += bytes;
    pos += 46 + length;
  }
  if (offset !== start || pos !== size) throw invalid();
  return files;
}
