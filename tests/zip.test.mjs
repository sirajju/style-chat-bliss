import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { crc32, makeZip } from "../src/lib/zip.ts";

test("crc32 matches the standard check value", () => {
  assert.equal(crc32(new TextEncoder().encode("123456789")), 0xcbf43926);
  assert.equal(crc32(new Uint8Array()), 0);
});

test("makeZip writes an archive other tools can read", async () => {
  const enc = new TextEncoder();
  const binary = new Uint8Array(70000).map((_, i) => (i * 31) & 0xff);
  const blob = makeZip([
    { name: "chat.txt", data: enc.encode("[2026-12-18 04:23] Asha: hello 👋\n"), date: new Date(2026, 11, 18, 4, 23) },
    { name: "Ben Thomas/media/00001-photo é.jpg", data: binary },
    { name: "empty.json", data: new Uint8Array() },
  ]);
  const dir = mkdtempSync(join(tmpdir(), "zip-"));
  const file = join(dir, "t.zip");
  writeFileSync(file, Buffer.from(await blob.arrayBuffer()));
  const out = execFileSync("python3", ["-c", `
import zipfile, sys, hashlib
z = zipfile.ZipFile(sys.argv[1])
assert z.testzip() is None
for i in z.infolist():
    print(i.filename, i.file_size, hashlib.sha256(z.read(i)).hexdigest()[:12], i.date_time[:5])
`, file], { encoding: "utf8" });
  const lines = out.trim().split("\n");
  assert.equal(lines.length, 3);
  assert.match(lines[0], /^chat\.txt \d+ \w+ \(2026, 12, 18, 4, 23\)$/);
  assert.match(lines[1], /^Ben Thomas\/media\/00001-photo é\.jpg 70000 /);
  assert.match(lines[2], /^empty\.json 0 /);
});

import {readZip} from "../src/lib/zip.ts";
test("import checks file contents and refuses unsafe paths",async()=>{
 const data=new TextEncoder().encode("hello");
 const blob=makeZip([{name:"chat.json",data}]);
 const files=await readZip(blob);
 assert.equal(await files.get("chat.json").text(),"hello");
 const bytes=new Uint8Array(await blob.arrayBuffer());
 bytes[39]^=1;
 await assert.rejects(readZip(new Blob([bytes])));
 for(const name of ["../chat.json","/etc/x","media/../x","a\\b"]){
   await assert.rejects(readZip(makeZip([{name,data}])));
 }
 await assert.rejects(readZip(makeZip([{name:"x",data},{name:"x",data}])));
});
