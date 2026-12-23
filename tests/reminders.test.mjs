import {test} from "node:test";
import assert from "node:assert/strict";
import { reminderEligible, validReminderMessageId, parseReminderList, reminderKey, reminderAlertKey, reminderPath, dueReminders, presetReminderTime, reminderError } from "../src/lib/reminders.ts";
import {localDateTime,scheduleTime} from "../src/lib/scheduled.ts";

test("only confirmed durable message ids are eligible, without touching message content",()=>{
  const base={id:"12",text:"private"};
  assert.equal(reminderEligible(base),true);
  assert.equal(reminderEligible({...base,attachment:{name:"photo",viewOnce:false}}),true);
  for(const extra of [{id:"pending"},{id:"0"},{id:"01"},{id:"9223372036854775808"},{deleted:true},{system:"call:1"},{expiresAt:9999999999},{attachment:{viewOnce:true}},{attachment:{viewOnce:true,opened:true}}]) {
    assert.equal(reminderEligible({...base,...extra}),false,JSON.stringify(extra));
  }
  assert.ok(validReminderMessageId("9223372036854775807"));
});
test("validated server lists are bounded, sorted, unique and content-free",()=>{
  const a={chatId:"ab",messageId:"1",due:1800000010}, b={chatId:"ab",messageId:"2",due:1800000000};
  assert.deepEqual(parseReminderList([{...a,text:"private",envelope:{secret:true}},b]),[b,a]);
  for(const bad of [{},null,[a,a],[{...a,due:NaN}],[{...a,due:0}],[{...a,due:1.1}],[{...a,due:1e15}],[{...a,messageId:"fake"}],[{...a,chatId:""}],Array.from({length:101},(_,i)=>({...a,messageId:String(i+1)}))]) {
    assert.equal(parseReminderList(bad),null);
  }
  assert.notEqual(reminderKey({chatId:"a:1",messageId:"2"}),reminderKey({chatId:"a",messageId:"1:2"}));
  assert.equal(reminderPath({chatId:"a/b",messageId:"1"}),"/chats/a%2Fb/messages/1/reminder");
});
test("due reminders and snoozed alert identities use absolute UTC seconds",()=>{
  const item={chatId:"ab",messageId:"1",due:1800000000};
  assert.equal(dueReminders([item],item.due*1000-1).length,0);
  assert.equal(dueReminders([item],item.due*1000).length,1);
  assert.notEqual(reminderAlertKey(item),reminderAlertKey({...item,due:item.due+600}));
});
test("presets use local civil time and convert exactly to epoch seconds",()=>{
  const now=new Date(2026,11,19,23,35).getTime();
  const hour=presetReminderTime("hour",now), tomorrow=presetReminderTime("tomorrow",now), week=presetReminderTime("week",now);
  assert.equal(hour.getTime()-now,3600000);
  assert.equal(tomorrow.getDate(),20);
  assert.equal(tomorrow.getHours(),9);
  assert.equal(week.getDate(),26);
  for(const date of [hour,tomorrow,week])assert.equal(scheduleTime(localDateTime(date),now),Math.floor(date.getTime()/1000));
  assert.equal(scheduleTime("2026-02-30T11:00",now),null);
});
test("ambiguous, unavailable, stale and limit failures don't claim success",()=>{
  assert.match(reminderError(404),/no longer available/);
  assert.match(reminderError(409),/changed/);
  assert.match(reminderError(429),/100/);
  assert.match(reminderError(0),/did not confirm/);
});
