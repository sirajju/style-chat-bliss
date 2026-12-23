import { test } from "node:test";
import assert from "node:assert/strict";
import { attachmentOutcome, captionBytes, isVisualFile, MAX_ATTACHMENT_BYTES, MAX_CAPTION_BYTES, moveAttachment, plainCaptionHeaders, settleAttachment, validAttachment, validCaption } from "../src/lib/attachment-drafts.ts";
import { attachmentCaption } from "../src/lib/media.ts";

test("media picker validation and UTF-8 caption bounds", () => {
  assert.equal(isVisualFile({type:"image/png"}), true);
  assert.equal(isVisualFile({type:"video/webm"}), true);
  assert.equal(isVisualFile({type:"audio/webm"}), false);
  assert.equal(validAttachment({size:0}), false);
  assert.equal(validAttachment({size:MAX_ATTACHMENT_BYTES}), true);
  assert.equal(validAttachment({size:MAX_ATTACHMENT_BYTES+1}), false);
  const caption = "Photo 👋\nSecond line";
  assert.equal(Buffer.from(plainCaptionHeaders(" "+caption+" ")["X-Bliss-Caption"], "base64url").toString("utf8"), caption);
  assert.deepEqual(plainCaptionHeaders("  "), {});
  assert.equal(captionBytes("😀"), 4);
  assert.equal(validCaption("😀".repeat(MAX_CAPTION_BYTES / 4)), true);
  assert.equal(validCaption("😀".repeat(MAX_CAPTION_BYTES / 4+1)), false);
  assert.equal(validCaption("a\0b"), false);
  assert.throws(() => plainCaptionHeaders("x".repeat(MAX_CAPTION_BYTES + 1)));
});

test("reorder, preserve captions per file, remove only acknowledged sends", () => {
  const first={id:1,file:new File(["a"],"a.png"),caption:"one"};
  const second={id:2,file:new File(["b"],"b.png"),caption:"two"};
  const third={id:3,file:new File(["c"],"c.png"),caption:"three"};
  const original=[first,second,third];
  const ordered=moveAttachment(original,2,0);
  assert.deepEqual(ordered.map(x=>[x.id,x.caption]),[[3,"three"],[1,"one"],[2,"two"]]);
  assert.deepEqual(original,[first,second,third]);
  let remaining=settleAttachment(ordered,3,"sent");
  remaining=settleAttachment(remaining,1,"failed");
  assert.deepEqual(remaining.map(x=>[x.id,x.outcome]),[[1,"failed"],[2,undefined]]);
  remaining=settleAttachment(remaining,1,"uncertain");
  assert.equal(remaining[0].outcome,"uncertain");
  assert.equal(remaining[0].caption,"one");
  assert.equal(remaining.length,2);
});

test("unconfirmed commits are not safe to retry", () => {
  assert.equal(attachmentOutcome(201),"sent");
  for(const code of [400,403,413,429]) assert.equal(attachmentOutcome(code),"failed");
  for(const code of [0,408,499,500,503]) assert.equal(attachmentOutcome(code),"uncertain");
  for(const code of ["ABORTED_BEFORE_SEND","E2EE_PREPARATION_FAILED","FILE_UNAVAILABLE"]) assert.equal(attachmentOutcome(0,code),"failed");
});

test("caption rendering does not display legacy labels or view-once content", () => {
  const photo={attachment:{name:"photo.png",mime:"image/png",inline:true},text:"Attachment: photo.png"};
  assert.equal(attachmentCaption(photo),"");
  assert.equal(attachmentCaption({...photo,text:"Attachment: a real caption"}),"Attachment: a real caption");
  assert.equal(attachmentCaption({...photo,encrypted:true,text:"Attachment: photo.png"}),"Attachment: photo.png");
  assert.equal(attachmentCaption({...photo,text:"hello",attachment:{...photo.attachment,viewOnce:true}}),"");
  assert.equal(attachmentCaption({...photo,text:"hello",attachment:{...photo.attachment,kind:"sticker"}}),"");
  assert.equal(attachmentCaption({...photo,text:"hello",deleted:true}),"");
});
