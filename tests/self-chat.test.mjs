import { test } from "node:test";
import assert from "node:assert/strict";
import { isSelfChatId, validSelfRecipients } from "../src/lib/self-chat.ts";

test("self chat cannot address other accounts or downgrade to plaintext", () => {
  const keys = {self:true, encrypted:true, members:[{userId:"a",me:true}], devices:[{id:"phone",userId:"a"}, {id:"desktop",userId:"a"}]};
  const id = "self-test";
  assert.equal(isSelfChatId(id), true);
  assert.equal(validSelfRecipients(id,"a",keys), true);
  for (const invalid of [
    {...keys, self: false}, {...keys, encrypted: false},
    {...keys, members: []}, {...keys, members:[{userId:"b",me:true}]},
    {...keys, members:[...keys.members,{userId:"b",me:false}]},
    {...keys, devices:[...keys.devices,{id:"foreign",userId:"b"}]},
    {...keys, devices:[...keys.devices,keys.devices[0]]},
  ]) assert.equal(validSelfRecipients(id,"a",invalid), false);
  assert.equal(validSelfRecipients("normal-chat","a",keys), false);
  assert.equal(validSelfRecipients(id,"b",keys), false);
});
