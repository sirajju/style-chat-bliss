import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { openRecovery, decryptWithRecovery, unb64 } from "../src/lib/e2ee.ts";
import { decryptBytes } from "../src/lib/e2ee-files.ts";

const p = Object.fromEntries(readFileSync(new URL("../shared/protocol/crypto-test-vectors/historical-recovery-v1.properties", import.meta.url), "utf8")
  .split(/\r?\n/).filter(line => line && !line.startsWith("#")).map(line => {
    const eq = line.indexOf("="); return [line.slice(0,eq),line.slice(eq+1)];
  }));
const prop = (prefix,key) => p[prefix+"."+key];
const sealed = prefix => ({
  v:Number(prop(prefix,"v")), iter:Number(prop(prefix,"iter")), salt:prop(prefix,"salt"),
  iv:prop(prefix,"iv"), ct:prop(prefix,"ct"),
});
const envelope = prefix => ({
  v:Number(prop(prefix,"v")),s:prop(prefix,"s"),epk:prop(prefix,"epk"),iv:prop(prefix,"iv"),ct:prop(prefix,"ct"),sig:prop(prefix,"sig"),
  k:prop(prefix,"k").split(",").map(item => { const [d,iv,w]=item.split(".");return {d,iv,w}; }),
});
const devices = new Map([[p["sender.id"], {id:p["sender.id"],userId:"fixture-sender",enc:"",sig:p["sender.sig"],revoked:true}]]);
const expected = name => JSON.parse(new TextDecoder().decode(unb64(prop(name,"expected"))));

test("synthetic historical recovery fixture matches the current web protocol", async () => {
  assert.equal(p.version,"1");
  const open = async prefix => {
    const opened = await openRecovery(p.owner,prop(prefix,"code"),sealed(prefix));
    assert.equal(opened.pub,prop(prefix,"enc"));
    return {deviceId:prop(prefix,"id"),enc:opened.enc};
  };
  const original=await open("recovery"), rotated=await open("rotated");
  const decrypt = (row,key,chat=p.chat) => decryptWithRecovery(chat,p.owner,key,envelope(row),devices);
  const covered=await decrypt("covered",original);
  assert.equal(covered.ok,true);
  assert.deepEqual(covered.payload,expected("covered"));
  const after=await decrypt("after",rotated);
  assert.equal(after.ok,true);
  assert.deepEqual(after.payload,expected("after"));
  for (const [row,key] of [["before",original],["covered",rotated],["after",original]]) {
    assert.deepEqual(await decrypt(row,key),{ok:false,reason:"not-for-device"});
  }
  assert.deepEqual(await decrypt("covered",original,"wrong-chat"),{ok:false,reason:"bad-signature"});
  await assert.rejects(openRecovery("wrong-owner",prop("recovery","code"),sealed("recovery")));
  const code=prop("recovery","code");
  await assert.rejects(openRecovery(p.owner,(code.startsWith("0")?"1":"0")+code.slice(1),sealed("recovery")));
  const cipher=Buffer.from(p["media.cipher"],"base64");
  assert.deepEqual(Buffer.from(await decryptBytes(cipher,covered.payload.f)),Buffer.from(p["media.expected"],"base64"));
  cipher[cipher.length-1]^=1;
  await assert.rejects(decryptBytes(cipher,covered.payload.f));
});
