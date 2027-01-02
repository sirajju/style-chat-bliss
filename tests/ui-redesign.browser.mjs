// Opt-in Chromium integration smoke test. Never contacts real Bliss or real data.
// Run with a local Vite server (see docs/UI_REDESIGN.md).
import assert from "node:assert/strict";
import { mkdir } from "node:fs/promises";
const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || "playwright");
const base = new URL(process.env.BLISS_UI_URL || "http://127.0.0.1:4183");
assert.ok(["127.0.0.1", "localhost", "[::1]"].includes(base.hostname), "Use an isolated loopback server only");
const browser = await chromium.launch({
  ...(process.env.CHROMIUM_EXECUTABLE ? { executablePath: process.env.CHROMIUM_EXECUTABLE } : {}),
  args: ["--no-sandbox", "--disable-gpu", ...(process.env.BLISS_UI_PART === "android-interactions"
    ? ["--use-fake-device-for-media-stream","--use-fake-ui-for-media-stream"] : [])],
});
const screenshotDir = process.env.BLISS_UI_SCREENSHOTS;
if (screenshotDir) await mkdir(screenshotDir, { recursive: true });
const shot = (p, name) => screenshotDir ? p.screenshot({ path: screenshotDir + "/" + name + ".png" }) : Promise.resolve();
const wait = async (p, condition) => p.waitForFunction(condition);
// The final word and its time are deliberately separate inline boxes.
const visibleMessageText = (p, expected) => p.waitForFunction(text => [...document.querySelectorAll("[data-message-body]")].some(body => {
  const content=[...body.querySelectorAll("[data-message-content]")].map(e=>e.textContent).join("");
  return content===text && body.getBoundingClientRect().width>0 && body.getBoundingClientRect().height>0;
}), expected);
const rgb = value => value.match(/[\d.]+/g).slice(0, 3).map(Number);
const luminance = ([r, g, b]) => [r, g, b].map(v => v / 255).map(v => v <= .04045 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4)
  .reduce((sum, v, i) => sum + v * [.2126, .7152, .0722][i], 0);
const contrast = (a, b) => {
  const [lo, hi] = [luminance(rgb(a)), luminance(rgb(b))].sort((x, y) => x - y);
  return (hi + .05) / (lo + .05);
};
async function measure(locator, min = 4.5) {
  const colors = await locator.evaluate(e => {
    const fg = getComputedStyle(e).color;
    let bg = getComputedStyle(e).backgroundColor, parent = e;
    while (bg === "rgba(0, 0, 0, 0)" && parent.parentElement) {
      parent = parent.parentElement; bg = getComputedStyle(parent).backgroundColor;
    }
    return { fg, bg };
  });
  const ratio = contrast(colors.fg, colors.bg);
  assert.ok(ratio >= min, `Contrast ${ratio.toFixed(2)} < ${min}: ${JSON.stringify(colors)}`);
  return ratio.toFixed(2);
}
async function fits(locator, page) {
  const box = await locator.boundingBox(), size = page.viewportSize();
  assert.ok(box && box.x >= -1 && box.y >= -1 && box.x + box.width <= size.width+1 && box.y + box.height <= size.height+1,
    `Element outside viewport: ${JSON.stringify(box)} vs ${JSON.stringify(size)}`);
}
async function focusIs(locator) {
  await locator.evaluate(e => {
    if (document.activeElement !== e) throw Error("Focus did not return to " + e.getAttribute("aria-label"));
  });
}
async function openTheme(p) {
  const settings=p.getByRole("button",{name:"Settings",exact:true});
  if(!await settings.isVisible())await p.getByRole("button",{name:"Back to conversations"}).click();
  await settings.click();
  await p.getByRole("button",{name:/Theme Mode, colour/}).click();
  const appearance=p.getByRole("dialog",{name:"Theme",exact:true});
  await appearance.waitFor();
  return appearance;
}
async function theme(p, label) {
  const profile=p.getByRole("button",{name:"Profile",exact:true});
  const restoreProfile=await profile.isVisible() && await profile.getAttribute("aria-pressed")==="true";
  const appearance=await openTheme(p);
  const choice=appearance.getByRole("group",{name:"Mode"}).getByRole("radio",{name:label,exact:true});
  await choice.focus();await p.keyboard.press("Space");assert.equal(await choice.isChecked(),true);
  await p.keyboard.press("Escape");await appearance.waitFor({state:"hidden"});
  await p.getByRole("button",{name:"Back",exact:true}).click();
  if(restoreProfile)await profile.click();
}
const menu = p => p.getByRole("button", { name: "Chat options" });
const item = (p, name) => p.getByRole("menuitem", { name });
const clear = p => p.getByRole("dialog", { name: "Clear chat?" });
const errors = [];
async function page(viewport, fixture, options = {}) {
  const c = await browser.newContext({ viewport, colorScheme: "light", serviceWorkers: "block", ...options });
  const p = await c.newPage();
  p.setDefaultTimeout(12000);
  p.on("pageerror", e => errors.push(e.message));
  await p.route("**/*", async route => {
    const u = new URL(route.request().url());
    if (u.origin !== base.origin) return route.abort();
    if (!u.pathname.startsWith("/api/")) return route.continue();
    if (!fixture) return route.abort();
    return fixture(route, u.pathname.slice(4));
  });
  return p;
}
async function preview(viewport) {
  const p = await page(viewport);
  await p.goto(new URL("/preview", base).href);
  assert.equal(await p.getByRole("button",{name:/^Theme:/}).count(),0);
  const initialAppearance=await openTheme(p);
  const initialModes=initialAppearance.getByRole("group",{name:"Mode"});
  const initialSystem=initialModes.getByRole("radio",{name:"System"});
  assert.equal(await initialSystem.isChecked(),true);
  await initialSystem.focus();await p.keyboard.press("ArrowLeft");
  assert.equal(await initialModes.getByRole("radio",{name:"Dark"}).isChecked(),true);
  await p.keyboard.press("Escape");await initialAppearance.waitFor({state:"hidden"});
  await p.getByRole("button",{name:"Back",exact:true}).click();
  for (const mode of ["Dark", "Light"]) {
    await theme(p, mode);
    await wait(p, () => document.documentElement.classList.contains("dark") === (JSON.parse(localStorage.getItem("bliss.appearance")).theme === "dark"));
    await p.getByText("Sarah Johnson",{exact:true}).first().click();
    await menu(p).focus(); await p.keyboard.press("Enter");
    await p.getByRole("menu").waitFor(); await p.waitForTimeout(200);
    for (const name of [/Select messages/, /Encryption/, /Wallpaper/, /Disappearing messages/, /Mute notifications/, /Archive chat/, /Export chat/, /Clear chat/, /Block Sarah/]) await item(p,name).waitFor();
    await fits(p.getByRole("menu"), p);
    const clearRow = item(p, "Clear chat"), blockRow = item(p, /Block Sarah/);
    assert.notEqual(await clearRow.getAttribute("aria-disabled"), "true");
    const normal = await measure(clearRow); await measure(blockRow);
    await clearRow.focus(); await p.waitForTimeout(180);
    const focused = await measure(clearRow);
    const focusInfo = await clearRow.evaluate(e=>({outline:getComputedStyle(e).outlineColor,style:getComputedStyle(e).outlineStyle,width:getComputedStyle(e).outlineWidth,bg:getComputedStyle(e).backgroundColor}));
    assert.equal(focusInfo.style,"solid"); assert.ok(contrast(focusInfo.outline,focusInfo.bg)>=3);
    console.log(`${viewport.width}×${viewport.height} ${mode}: danger text ${normal}:1, focused ${focused}:1, focus ${contrast(focusInfo.outline,focusInfo.bg).toFixed(2)}:1`);
    await shot(p,`menu-${viewport.width}-${mode}`);
    await item(p,/Mute notifications/).focus(); await p.keyboard.press("ArrowRight");
    await item(p,"8 hours").waitFor(); await item(p,"1 week").waitFor(); await item(p,"Always").waitFor();
    await p.waitForTimeout(250); await fits(p.getByRole("menu").last(),p); await p.keyboard.press("ArrowLeft");
    await clearRow.focus(); await p.keyboard.press("Enter");
    await clear(p).waitFor();
    await clear(p).getByRole("button",{name:"Cancel"}).focus();
    await p.keyboard.press("Tab"); await focusIs(clear(p).getByRole("button",{name:"Clear for me"}));
    await p.keyboard.press("Shift+Tab"); await focusIs(clear(p).getByRole("button",{name:"Cancel"}));
    assert.match(await clear(p).innerText(), /Other participants keep their history/);
    await measure(clear(p).getByRole("button",{name:"Clear for me"}));
    await p.waitForTimeout(250); await shot(p,`confirm-${viewport.width}-${mode}`);
    await clear(p).getByRole("button",{name:"Cancel"}).click();
    await clear(p).waitFor({state:"hidden"}); await p.waitForTimeout(200); await focusIs(menu(p));
    await menu(p).click(); await item(p,"Clear chat").click(); await clear(p).waitFor();
    await p.keyboard.press("Escape"); await clear(p).waitFor({state:"hidden"});
    await visibleMessageText(p,"That's awesome! What kind of workout did you do?");
    if(viewport.width<768) await p.getByRole("button",{name:"Back to conversations"}).click();
  }
  await theme(p, "System");
  await p.emulateMedia({colorScheme:"dark"}); await wait(p,()=>document.documentElement.classList.contains("dark"));
  await p.emulateMedia({colorScheme:"light"}); await wait(p,()=>!document.documentElement.classList.contains("dark"));
  await p.getByRole("button",{name:"Settings",exact:true}).click();
  await p.getByRole("button",{name:/Theme Mode, colour/}).click();
  const appearance = p.getByRole("dialog",{name:"Theme",exact:true});
  await appearance.waitFor(); await p.waitForTimeout(200); await fits(appearance,p);
  const modes = appearance.getByRole("group",{name:"Mode"});
  const system = modes.getByRole("radio",{name:"System"});
  assert.equal(await system.isChecked(),true);
  await system.focus(); await p.keyboard.press("ArrowLeft");
  assert.equal(await modes.getByRole("radio",{name:"Dark"}).isChecked(),true);
  await wait(p,()=>document.documentElement.classList.contains("dark")); await p.waitForTimeout(350); await shot(p,`appearance-${viewport.width}-dark`);
  await modes.getByRole("radio",{name:"Light"}).focus(); await p.keyboard.press("Space");
  const size = appearance.getByRole("group",{name:"Chat text size"});
  await size.getByRole("radio",{name:"Medium"}).focus(); await p.keyboard.press("ArrowRight");
  assert.equal(await size.getByRole("radio",{name:"Large"}).isChecked(),true);
  const accent = appearance.getByRole("group",{name:"Colour"});
  await accent.getByRole("radio",{name:"Rose"}).focus(); await p.keyboard.press("Space");
  await appearance.getByRole("button",{name:"No wallpaper"}).click();
  assert.equal(await appearance.getByRole("button",{name:"No wallpaper"}).getAttribute("aria-pressed"),"true");
  await wait(p,()=>!document.documentElement.classList.contains("dark")); await p.waitForTimeout(350); await fits(appearance.getByRole("button",{name:"Close",exact:true}),p); await shot(p,`appearance-${viewport.width}-light`);
  await p.keyboard.press("Escape"); await appearance.waitFor({state:"hidden"});
  if(viewport.width<768) await p.getByRole("button",{name:"Back",exact:true}).click();
  // On mobile Back returns to the selected chat; return to the list if needed.
  if(viewport.width<768 && await p.getByRole("button",{name:"Back to conversations"}).isVisible()) await p.getByRole("button",{name:"Back to conversations"}).click();
  assert.equal(await p.getByRole("button",{name:/^Theme:/}).count(),0);
  const actual = await p.evaluate(()=>({width:innerWidth,height:innerHeight,dpr:devicePixelRatio}));
  assert.deepEqual([actual.width,actual.height],[viewport.width,viewport.height]); console.log("Measured viewport",actual);
  await p.context().close();
}

async function authenticated(reference = null) {
  const user = {id:"100",name:"Test User",email:"test@example.invalid",about:"Example only",phone:"1234",location:"Test City",avatar:""};
  const contact = {id:"200",name:"Fixture Contact",email:"contact@example.invalid",about:"A fixture contact",phone:"555",location:"Test City",avatar:"",blocked:false,commonGroups:[{id:"2",name:"Fixture Group"}]};
  const direct = {id:"1",name:contact.name,avatar:"",lastMessage:"Fixture message",timestamp:1700000000,unreadCount:0,encrypted:false,mutedUntil:0,archived:false,blocked:false};
  const group = {id:"2",name:"Fixture Group",avatar:"",lastMessage:"Group message",timestamp:1700000000,unreadCount:0,group:true,encrypted:false};
  let groupAdmin = true;
  let msgs = [{id:"10",text:"First fixture message",timestamp:1700000000,isOwn:true,status:"read"},{id:"11",text:"Fixture message",timestamp:1700000100,isOwn:false,status:"read"}];
  const changes=[]; let clearPending=false; let releaseClear; let releaseSend; let failSend=false;
  const p = await page(reference?.viewport ?? {width:1024,height:576},async (r,path)=>{
    const method=r.request().method(); const data=r.request().postDataJSON();
    const send=(body,status=200)=>r.fulfill({status,json:body});
    if(path==="/auth/get-session")return send(user);
    if (reference?.panels && path === "/updates") return send([]);
    if (reference?.panels && path === "/call-history") return send([
      {id:"1",chat:direct.id,name:contact.name,started:1700000100,outcome:"missed",mode:"audio",outgoing:false},
      {id:"2",chat:direct.id,name:contact.name,started:1700000000,outcome:"answered",mode:"video",outgoing:true},
    ]);
    if(path==="/chats")return send([direct,group]);
    if(path==="/chats/1/devices")return send({encrypted:false,members:[{userId:user.id,name:user.name,me:true},{userId:contact.id,name:contact.name,me:false}],devices:[]});
    if(path==="/chats/1/messages" && method==="POST") {
      changes.push([path,method,data]);
      await new Promise(resolve=>releaseSend=resolve);
      if(failSend) return send({},500);
      msgs.push({id:"12",text:data.text,timestamp:1700000200,isOwn:true,status:"sent"});
      return send({id:"12"},201);
    }
    if(path==="/chats/1/messages")return send(msgs);
    if(path==="/groups/2")return send([
      {id:user.id,name:user.name,self:true,admin:groupAdmin},
      {id:contact.id,name:contact.name,self:false,admin:!groupAdmin}
    ]);
    if(path==="/groups/2/reports")return send([{id:"0123456789abcdef",reason:"Spam",author:contact.name,text:"Fixture report",created:1700000000}]);
    if(path==="/chats/2/messages")return send([{id:"12",text:"Group message",timestamp:1700000000,isOwn:true,status:"read"}]);
    if(path==="/chats/1/profile")return send(contact);
    if(path==="/profile"){if(method==="PUT"){changes.push([path,method,data]);Object.assign(user,data);}return send(user);}
    if(path==="/chats/1/prefs"){changes.push([path,method,data]);if("mute" in data)direct.mutedUntil=data.mute;if("archived" in data)direct.archived=data.archived;return send({});}
    if(path==="/chats/1/block"){changes.push([path,method,data]);direct.blocked=contact.blocked=method==="POST";return send({});}
    if(path==="/chats/1/delete-messages"){changes.push([path,method,data]);if(clearPending) await new Promise(resolve=>releaseClear=resolve);msgs=msgs.filter(m=>BigInt(m.id)>BigInt(data.through));return send({});}
    if(path==="/appearance")return send({theme:reference?.theme ?? "light",accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/privacy")return send({showPresence:true});
    if(path==="/privacy/read-receipts")return send({enabled:true});
    if(path.endsWith("/presence"))return send({connected:true});
    if(path==="/calls"||path==="/appearance/wallpapers"||path.startsWith("/groups/"))return send([]);
    if(path==="/events")return r.abort();
    return send({}, path.startsWith("/e2ee/") ? 503 : 200);
  }, reference ? {hasTouch:true, timezoneId:"UTC"} : {});
  const capture = async name => {
    if (!reference) return;
    await p.evaluate(() => document.fonts.ready);
    await p.waitForTimeout(600);
    await shot(p, `${reference.viewport.width}-${reference.theme}-${name}`);
  };
  await p.goto(new URL("/chat",base).href);
  const row = p.getByText(contact.name,{exact:true});
  await row.waitFor();
  if (reference?.panels) {
    const button = name => p.getByRole("button",{name,exact:true});
    const reset = async () => {
      await p.goto(new URL("/chat",base).href);
      await row.waitFor();
    };
    await button("Profile").click();
    await button("Edit profile").waitFor();
    await p.getByText(user.about,{exact:true}).waitFor();
    await capture("profile");
    await button("Edit profile").click();
    await p.getByLabel("Display name",{exact:true}).waitFor();
    await fits(button("Save changes"),p);
    await capture("edit");
    await reset();
    await button("Settings").click();
    await p.getByText("Quick Settings",{exact:true}).waitFor();
    await p.getByText("Read receipts",{exact:true}).waitFor();
    await capture("settings");
    await p.getByText("Call history",{exact:true}).click();
    await button("Call Fixture Contact again").nth(1).waitFor();
    await capture("calls");
    await reset();
    await p.getByRole("button",{name:/Status updates/}).click();
    await p.getByText("Active updates",{exact:true}).waitFor();
    await p.getByText("No active updates.",{exact:true}).waitFor();
    assert.ok(await button("Share status").isDisabled());
    await capture("status");
    await reset();
    await p.getByText(group.name,{exact:true}).click();
    await button("Group settings").click();
    await p.getByRole("heading",{name:"2 members"}).waitFor();
    await p.getByText("Fixture report",{exact:true}).waitFor();
    await capture("group");
    await p.context().close();
    return;
  }
  await capture("list");
  await row.click();
  await visibleMessageText(p,"First fixture message");
  if (reference?.interactions) {
    const button = name => p.getByRole("button",{name,exact:true});
    const first = p.locator('[data-message="10"]');
    const openActions = async () => {
      await first.getByRole("button",{name:"Message actions"}).click();
      await item(p,"Reply").waitFor();
    };
    await openActions();
    await capture("message");
    await fits(p.getByRole("menu"),p);
    await item(p,"Reply").click();
    await button("Cancel reply").waitFor();
    await capture("reply");
    await button("Cancel reply").click();
    await first.getByRole("button",{name:"React",exact:true}).click();
    await button("More reactions").waitFor();
    await capture("reactions");
    await button("More reactions").click();
    await button("React with 🔥").waitFor();
    await capture("expanded");
    await p.keyboard.press("Escape");
    await openActions();
    await item(p,"Forward").click();
    await p.getByRole("heading",{name:"Forward message"}).waitFor();
    await capture("forward");
    await p.keyboard.press("Escape");
    await button("Record voice message").click();
    await button("Stop").waitFor();
    await capture("record");
    await button("Discard").click();
    await button("Attach file").click();
    const chooser = p.waitForEvent("filechooser");
    await button("Photos & Videos").click();
    await (await chooser).setFiles({name:"sample.png",mimeType:"image/png",buffer:brightPng});
    await p.getByRole("heading",{name:"Preview attachments"}).waitFor();
    await capture("preview");
    const caption = p.locator("#attachment-caption");
    await caption.fill("First photo");
    const moreFiles = p.waitForEvent("filechooser");
    await button("Add photos or videos").click();
    await (await moreFiles).setFiles({name:"second.png",mimeType:"image/png",buffer:darkPng});
    await button("Select attachment 2: second.png").waitFor();
    assert.equal(await caption.inputValue(), "");
    await caption.fill("Second photo");
    await button("Move attachment earlier").click();
    await button("Select attachment 1: second.png").waitFor();
    assert.equal(await caption.inputValue(), "Second photo");
    await button("Send 2 attachments").waitFor();
    await capture("batch");
    await button("Remove attachment").click();
    assert.equal(await caption.inputValue(), "First photo");
    await button("Send attachment").waitFor();
    await p.context().close();
    return;
  }
  if (reference?.actions) {
    const button = name => p.getByRole("button",{name,exact:true});
    await button("Attach file").click();
    const attachments = p.getByRole("group",{name:"Attach",exact:true});
    await attachments.waitFor();
    await capture("attach");
    await fits(attachments,p);
    await button("Attach file").click();
    await menu(p).click();
    await item(p,"Select messages").waitFor();
    await capture("menu");
    await fits(p.getByRole("menu"),p);
    await item(p,"Export chat").click();
    await p.getByRole("dialog").waitFor();
    await capture("export");
    await p.keyboard.press("Escape");
    await menu(p).click();
    await item(p,"Select messages").click();
    const message = button("Select message First fixture message");
    await message.click();
    assert.equal(await message.getAttribute("aria-pressed"),"true");
    await capture("selection");
    await button("Delete selected").click();
    await p.getByRole("dialog",{name:"Delete 1 selected?"}).waitFor();
    await capture("delete");
    await p.goto(new URL("/chat",base).href);
    await button("Settings").click();
    await p.getByText("Chat backup",{exact:true}).click();
    await button("Download backup").waitFor();
    await capture("backup");
    await p.context().close();
    return;
  }
  await capture("chat");
  await p.getByRole("button",{name:"Contact information"}).click();
  const sheet=p.getByRole("dialog",{name:"Contact info"});
  await sheet.waitFor(); await sheet.getByText("A fixture contact",{exact:true}).waitFor();
  for(const text of ["Encryption","Disappearing messages","Media, links and docs","1 group in common","Safety"]) await sheet.getByText(text,{exact:true}).waitFor();
  if (reference) {
    await capture("contact");
    await fits(sheet,p);
    await p.context().close();
    return;
  }
  await p.waitForTimeout(550); await fits(sheet,p); await shot(p,"contact-light"); await sheet.getByRole("button",{name:"Close"}).click(); await sheet.waitFor({state:"hidden"});
  await theme(p,"Dark"); await p.getByRole("button",{name:"Contact information"}).click(); await sheet.getByText("A fixture contact",{exact:true}).waitFor();
  await p.waitForTimeout(550); await fits(sheet,p); await shot(p,"contact-dark"); await p.keyboard.press("Escape"); await sheet.waitFor({state:"hidden"});
  // Existing native block confirmation: cancel then accept, then unblock, all fixture-only.
  // Wait for Radix to unmount the previous menu before reopening its trigger.
  async function openOptions() {
    await p.locator('[role="menu"]').first().waitFor({state:"detached"});
    await menu(p).click();
  }
  async function blockContact(accept) {
    await openOptions();
    const block = item(p, /Block Fixture Contact/);
    const handled = p.waitForEvent("dialog").then(async dialog => {
      const message = dialog.message();
      if (accept) await dialog.accept();
      else await dialog.dismiss();
      assert.match(message, /^Block Fixture Contact/);
    });
    await Promise.all([handled, block.click()]);
    await block.waitFor({state:"hidden"});
  }
  await blockContact(false);
  assert.equal(changes.filter(c=>c[0].endsWith("/block")).length,0);
  await blockContact(true);
  await p.getByText("Fixture Contact blocked",{exact:true}).waitFor();
  await p.waitForTimeout(5200); await openOptions(); await item(p,/Unblock Fixture Contact/).click();
  await p.getByText("Fixture Contact unblocked",{exact:true}).waitFor();
  // Preference actions still target the same endpoint/payload.
  await openOptions(); await item(p,/Mute notifications/).focus(); await p.keyboard.press("ArrowRight"); await item(p,"Always").click();
  await p.getByText("Chat muted",{exact:true}).waitFor();
  await openOptions(); await item(p,"Unmute notifications").click(); await p.getByText("Notifications on",{exact:true}).waitFor();
  await openOptions(); await item(p,"Archive chat").click(); await p.getByText("Chat archived",{exact:true}).waitFor();
  await p.getByRole("button",{name:"Undo"}).click();
  assert.ok(changes.some(c=>c[0].endsWith("/prefs")&&c[2].archived===true));
  // Clear: cancellation never mutates, acceptance uses captured last message, pending keeps dialog.
  await openOptions(); await item(p,"Clear chat").click(); await clear(p).waitFor();
  await clear(p).getByRole("button",{name:"Cancel"}).click(); await clear(p).waitFor({state:"hidden"});
  assert.equal(changes.filter(c=>c[0].endsWith("/delete-messages")).length,0);
  await openOptions(); await item(p,"Clear chat").click(); await clear(p).waitFor();
  clearPending=true; await clear(p).getByRole("button",{name:"Clear for me"}).click();
  await wait(p,()=>document.querySelector('button:disabled')!==null);
  for(let i=0; i<100 && !releaseClear; i++) await new Promise(r=>setTimeout(r,20));
  assert.ok(releaseClear, "Clear fixture request not received");
  assert.deepEqual(changes.find(c=>c[0].endsWith("/delete-messages")),["/chats/1/delete-messages","POST",{scope:"clear",through:"11"}]);
  assert.equal(await clear(p).getByRole("button",{name:"Cancel"}).isDisabled(),true);
  await p.keyboard.press("Escape"); assert.equal(await clear(p).isVisible(),true);
  releaseClear(); await clear(p).waitFor({state:"hidden"}); await p.getByText("Start a conversation",{exact:true}).waitFor();
  await openOptions(); await item(p,"Clear chat").click(); await p.getByText("Chat already empty",{exact:true}).waitFor();
  assert.equal(changes.filter(c=>c[0].endsWith("/delete-messages")).length,1);
  // Network-backed send immediately reserves a local clock row, keeps focus and
  // clears only the submitted draft. Failures retain their content in the local row.
  const composer = p.getByPlaceholder("Message",{exact:true});
  const pickerButton=p.getByRole("button",{name:"Choose emoji"});
  await pickerButton.click();
  const picker=p.getByRole("dialog",{name:"Emoji picker"}); await picker.waitFor();
  await composer.fill("Delayed send");
  await p.getByRole("button",{name:"Send message"}).click();
  for(let i=0;i<100&&!releaseSend;i++) await new Promise(resolve=>setTimeout(resolve,20));
  assert.ok(releaseSend); await focusIs(composer);
  assert.equal(await composer.evaluate(e=>e.readOnly),false);
  assert.equal(await composer.inputValue(),"");
  await p.locator('[data-outgoing="sending"]').getByRole("img",{name:"Sending"}).waitFor();
  await p.locator('[data-outgoing="sending"]').getByText("Delayed send",{exact:true}).waitFor();
  assert.ok(await picker.isVisible());
  await composer.press("Enter"); assert.equal(changes.filter(c=>c[0]==="/chats/1/messages").length,1);
  await composer.fill("Next draft while sending");
  releaseSend(); releaseSend=null;
  await visibleMessageText(p,"Delayed send");
  await p.locator('[data-outgoing]').waitFor({state:"hidden"});
  assert.equal(await composer.inputValue(),"Next draft while sending");
  await focusIs(composer); assert.ok(await picker.isVisible());
  await composer.fill("Keep failed draft"); failSend=true; await composer.press("Enter");
  for(let i=0;i<100&&!releaseSend;i++) await new Promise(resolve=>setTimeout(resolve,20));
  assert.ok(releaseSend); releaseSend(); releaseSend=null;
  await p.locator('[data-outgoing="uncertain"]').getByText("Keep failed draft",{exact:true}).waitFor();
  assert.equal(await composer.inputValue(),""); await focusIs(composer); assert.ok(await picker.isVisible());
  await p.keyboard.press("Escape"); await picker.waitFor({state:"hidden"});
  await p.getByText(group.name,{exact:true}).click(); await menu(p).click(); assert.equal(await item(p,/^Block |^Unblock /).count(),0); await p.keyboard.press("Escape");
  const settingsButton = p.getByRole("button", {name:"Group settings"});
  const settings = p.getByRole("dialog", {name:group.name});
  for (const admin of [true, false]) {
    groupAdmin = admin;
    await settingsButton.click();
    await settings.getByRole("heading", {name:"2 members"}).waitFor();
    // Measure the group dialog after its entrance transform has settled.
    await settings.evaluate(el => Promise.allSettled(el.getAnimations().map(animation => animation.finished)));
    await fits(settings, p);
    for (const name of ["Rename", "Add", "Promote", "Remove"]) {
      assert.equal(await settings.getByRole("button", {name, exact:true}).count(), admin ? 1 : 0, name);
    }
    if (admin) await settings.getByText("Fixture report").waitFor();
    else assert.equal(await settings.getByText("Fixture report").count(), 0);
    await settings.getByRole("button", {name:"Leave group"}).waitFor();
    await shot(p, admin ? "group-admin-dark" : "group-member-dark");
    await p.keyboard.press("Escape");
    await settings.waitFor({state:"hidden"});
  }
  await p.getByRole("button",{name:"Profile",exact:true}).click(); await p.getByRole("heading",{name:user.name,exact:true}).waitFor();
  await shot(p,"profile-view-dark"); await p.getByRole("button",{name:"Edit profile"}).click();
  await p.getByLabel("Display name",{exact:true}).fill("Edited fixture");
  await p.getByRole("button",{name:"Cancel",exact:true}).click(); await p.getByRole("heading",{name:user.name,exact:true}).waitFor();
  assert.equal(changes.filter(c=>c[0]==="/profile").length,0);
  await p.getByRole("button",{name:"Edit profile"}).click(); await shot(p,"profile-edit-dark");
  await p.getByLabel("Display name",{exact:true}).fill("Edited fixture");
  await p.getByRole("button",{name:"Save changes"}).click(); await p.getByRole("heading",{name:"Edited fixture",exact:true}).waitFor();
  assert.equal(changes.filter(c=>c[0]==="/profile").length,1);
  await theme(p,"Light"); await shot(p,"profile-view-light");
  await p.getByRole("button",{name:"Settings",exact:true}).click(); await p.getByRole("heading",{name:"Settings",exact:true}).waitFor(); await shot(p,"settings-light");
  console.log("Authenticated fixture: contact, block/unblock, mute/unmute, archive/undo, clear payload/cancel/busy/empty, group, profile cancel/save");
  await p.context().close();
}
// Local all-white/all-black PNGs and a one-second VP8 WebM generated for these tests.
const brightPng = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAEAAAAAkCAIAAAC2bqvFAAAACXBIWXMAAAABAAAAAQBPJcTWAAAAQklEQVR4nO3PMQ0AMAzAsPInvYLYYVWKESTzjhsd8KsBrQGtAa0BrQGtAa0BrQGtAa0BrQGtAa0BrQGtAa0BrQFtARjn5oeUyTgoAAAAAElFTkSuQmCC", "base64");
const darkPng = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAEAAAAAkCAIAAAC2bqvFAAAACXBIWXMAAAABAAAAAQBPJcTWAAAAHUlEQVR4nO3BAQEAAACCIP+vbkhAAQAAAAAAwJcBGyQAAc2p4KgAAAAASUVORK5CYII=", "base64");
const fixtureVideo = Buffer.from("GkXfo59ChoEBQveBAULygQRC84EIQoKEd2VibUKHgQJChYECGFOAZwEAAAAAAAIzEU2bdLpNu4tTq4QVSalmU6yBoU27i1OrhBZUrmtTrIHWTbuMU6uEElTDZ1OsggEjTbuMU6uEHFO7a1OsggId7AEAAAAAAABZAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAVSalmsCrXsYMPQkBNgIxMYXZmNjEuNy4xMDNXQYxMYXZmNjEuNy4xMDNEiYhAj0AAAAAAABZUrmvIrgEAAAAAAAA/14EBc8WIcsRkMRlh2NacgQAitZyDdW5kiIEAhoVWX1ZQOIOBASPjg4QO5rKA4JCwgUC6gSSagQJVsIRVuYEBElTDZ/tzc59jwIBnyJlFo4dFTkNPREVSRIeMTGF2ZjYxLjcuMTAzc3PWY8CLY8WIcsRkMRlh2NZnyKFFo4dFTkNPREVSRIeUTGF2YzYxLjE5LjEwMSBsaWJ2cHhnyKFFo4hEVVJBVElPTkSHkzAwOjAwOjAxLjAwMDAwMDAwMAAfQ7Z19eeBAKOogQAAgLACAJ0BKkAAJAAARwiFhYiFhIgCAgAGjk/Mx5vxWAD+/6PeAKOWgQD6ANEBAAUQrAAYABhYL/QACIwAAKOWgQH0ANEBAAUQrAAYABhYL/QACIwAAKOWgQLuANEBAAUQrAAYABhYL/QACIwAABxTu2uRu4+zgQC3iveBAfGCAaPwgQM=", "base64");

// A short mono PCM WAV, no external assets or audio service.
const fixtureAudio = Buffer.alloc(44 + 8000 * 2 * 4);
fixtureAudio.write("RIFF",0); fixtureAudio.writeUInt32LE(fixtureAudio.length-8,4);
fixtureAudio.write("WAVEfmt ",8); fixtureAudio.writeUInt32LE(16,16);
fixtureAudio.writeUInt16LE(1,20); fixtureAudio.writeUInt16LE(1,22);
fixtureAudio.writeUInt32LE(8000,24); fixtureAudio.writeUInt32LE(16000,28);
fixtureAudio.writeUInt16LE(2,32); fixtureAudio.writeUInt16LE(16,34);
fixtureAudio.write("data",36); fixtureAudio.writeUInt32LE(fixtureAudio.length-44,40);

async function mediaChecks(viewport, mode) {
  const contact = {id:"2",name:"Media fixture",avatar:"",lastMessage:"Fixture media",timestamp:1700000600,unreadCount:0,encrypted:false};
  const user = {id:"100",name:"Fixture User",email:"fixture@example.invalid",avatar:""};
  const photo = (id, timestamp, name, own, more={}) => ({
    id:String(id), timestamp, isOwn:own, status:own?"read":"delivered", text:"", ...more,
    attachment:{name,mime:"image/png",size:brightPng.length,inline:true,width:640,height:360},
  });
  const video = (id, timestamp, name, own, kind) => ({
    id:String(id), timestamp, isOwn:own, status:own?"delivered":"read", text:"",
    attachment:{name,mime:"video/webm",size:fixtureVideo.length,inline:true,thumb:true,width:640,height:360,duration:1000,...(kind?{kind}:{})},
  });
  const messages = [
    photo(21,1700000000,"bright.png",false),
    video(22,1700000200,"clip.webm",true),
    video(23,1700000400,"loop.webm",false,"gif"),
    photo(24,1700000600,"album-1.png",true),
    photo(25,1700000610,"album-2.png",true),
    photo(26,1700000620,"album-3.png",true),
    video(27,1700000630,"album-4.webm",true),
    photo(28,1700000640,"album-5.png",true),
    {...photo(29,1700000800,"dark.png",true,{edited:true,restored:true,bookmarked:true}), attachment:{name:"dark.png",mime:"image/png",size:darkPng.length,inline:true,width:640,height:360,thumb:true}},
    {id:"30",timestamp:1700001000,isOwn:false,status:"read",text:"",attachment:{name:"once.png",mime:"image/png",size:100,inline:true,viewOnce:true}},
    {id:"31",timestamp:1700001200,isOwn:true,status:"sent",text:"Hello!"},
    {id:"32",timestamp:1700001400,isOwn:false,status:"read",text:"Good morning"},
    {id:"33",timestamp:1700001600,isOwn:true,status:"read",text:"First line of a message.\nSecond line, short end.",edited:true,restored:true,bookmarked:true,pinned:true},
    {id:"34",timestamp:1700001800,isOwn:false,status:"read",text:"See https://example.invalid/"+"a".repeat(90)},
    {id:"35",timestamp:1700002000,isOwn:true,status:"delivered",text:"Thanks!",replyTo:{id:"32",sender:"Media fixture",text:"Good morning"}},
    {id:"36",timestamp:1700002200,isOwn:true,status:"read",text:"",attachment:{name:"Long document filename for a compact responsive message.pdf",mime:"application/pdf",size:20480}},
    {id:"37",timestamp:1700002400,isOwn:false,status:"read",text:"",attachment:{name:"voice-example.wav",mime:"audio/wav",inline:true,size:fixtureAudio.length,duration:4000,waveform:"AgQIECEQAgQIEA"}},
    {id:"38",timestamp:1700002600,isOwn:true,status:"read",text:"",card:{type:"contact",name:"Contact Name",phone:"123456",email:"contact@example.invalid"}},
    {id:"39",timestamp:1700002800,isOwn:false,status:"read",text:"",card:{type:"location",lat:11.25,lng:75.78,label:"Shared location"}},
    {id:"40",timestamp:1700003000,isOwn:true,status:"read",text:"",attachment:{name:"sticker.png",mime:"image/png",size:brightPng.length,kind:"sticker",width:640,height:360}},
    {id:"41",timestamp:1700003200,isOwn:true,status:"read",text:"",deleted:true,restorableUntil:Math.floor(Date.now()/1000)+3600},
    {id:"42",timestamp:1700003400,isOwn:false,status:"read",text:"",deleted:true},
    {id:"43",timestamp:1700003600,isOwn:true,status:"read",text:"A long message with an extremelylongunbreakableword".repeat(4)},
    {id:"44",timestamp:1700003800,isOwn:true,status:"delivered",text:"",attachment:{name:"once.mp4",mime:"video/mp4",size:100,inline:true,viewOnce:true}},
    {id:"45",timestamp:1700004000,isOwn:false,status:"read",text:"مرحبا بالعالم"},
    {...photo(46,1700004200,"unavailable.png",false),attachment:{name:"unavailable.png",mime:"image/png",size:brightPng.length,inline:true,width:640,height:360,thumb:true}},
  ];
  const p = await page(viewport, async (r,path)=>{
    const send=(body,status=200)=>r.fulfill({status,json:body});
    if(path==="/auth/get-session") return send(user);
    if(path==="/chats") return send([contact]);
    if(path==="/chats/2/messages") return send(messages);
    const media=path.match(/^\/chats\/2\/messages\/(\d+)\/media$/);
    if(media) {
      const id=Number(media[1]);
      const thumbnail = new URL(r.request().url()).searchParams.has("thumb");
      if(id===29 && !thumbnail) await new Promise(resolve=>setTimeout(resolve,1000));
      if(id===46 && !thumbnail) return r.fulfill({status:404,body:""});
      if(id===37) return r.fulfill({status:200,contentType:"audio/wav",body:fixtureAudio});
      if([22,23,27].includes(id) && !thumbnail) return r.fulfill({status:200,contentType:"video/webm",body:fixtureVideo});
      return r.fulfill({status:200,contentType:"image/png",body:id===29||id===22?darkPng:brightPng});
    }
    if(path.endsWith("/profile")) return send({id:"2",name:contact.name,blocked:false,commonGroups:[]});
    if(path.endsWith("/link-preview")) return send({url:"https://example.invalid/",title:"Mock link preview",site:"Example"});
    if(path==="/appearance") return send({theme:mode,accent:"emerald",fontSize:viewport.width===320?"large":"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path.endsWith("/presence")) return send({connected:true});
    if(path==="/calls"||path==="/appearance/wallpapers") return send([]);
    if(path==="/events") return r.abort();
    return send({}, path.startsWith("/e2ee/")?503:200);
  });
  await p.goto(new URL("/chat",base).href);
  await p.getByText(contact.name,{exact:true}).click();
  if(mode==="dark") await wait(p,()=>document.documentElement.classList.contains("dark"));
  const row = id => p.locator(`[data-message="${id}"]`);
  const frame = id => row(id).locator("[data-media-frame]");
  const timestamp = id => frame(id).locator("[data-media-timestamp]");
  const checkOverlay = async (id, playing=false) => {
    await frame(id).scrollIntoViewIfNeeded();
    await timestamp(id).waitFor();
    const bounds = await timestamp(id).evaluate(e=>{
      const f=e.closest("[data-media-frame]"), a=e.getBoundingClientRect(), b=f.getBoundingClientRect();
      const style=getComputedStyle(e);
      const tick=e.querySelector("svg");
      return {within:a.x>=b.x-1&&a.y>=b.y-1&&a.right<=b.right+1&&a.bottom<=b.bottom+1,
        right:b.right-a.right,bottom:b.bottom-a.bottom,top:a.y-b.y,
        position:style.position,pointer:style.pointerEvents,fg:style.color,bg:style.backgroundColor,
        tick:tick?getComputedStyle(tick).color:null, width:b.width, height:b.height,
        horizontalFit:b.x>=-1&&b.right<=innerWidth+1};
    });
    assert.ok(bounds.within&&bounds.horizontalFit&&bounds.position==="absolute"&&bounds.pointer==="none",JSON.stringify(bounds));
    assert.ok(bounds.width>40&&bounds.height>40,"Media must have real dimensions");
    assert.ok(playing ? bounds.top<=8 : bounds.right<=8&&bounds.bottom<=8, JSON.stringify(bounds));
    const [r,g,b,alpha=1]=bounds.bg.match(/[\d.]+/g).map(Number);
    const worst = `rgb(${r*alpha+255*(1-alpha)},${g*alpha+255*(1-alpha)},${b*alpha+255*(1-alpha)})`;
    assert.ok(contrast(bounds.fg,worst)>=4.5,"Timestamp must contrast even over white media");
    if(bounds.tick) assert.ok(contrast(bounds.tick,worst)>=3,"Delivery tick contrast");
    return bounds;
  };
  const compact = async id => {
    const gap=await frame(id).evaluate(e=>e.parentElement.getBoundingClientRect().bottom-e.getBoundingClientRect().bottom);
    assert.ok(gap<=6,"Timestamp must not reserve a footer: "+gap);
  };
  await frame(21).waitFor();
  await checkOverlay(21); await compact(21);
  assert.equal(await timestamp(21).getByRole("img",{name:"read",exact:true}).count(),0);
  await frame(21).locator("img").evaluate(e=>e.decode());
  if(screenshotDir) await row(21).screenshot({path:screenshotDir+`/media-photo-${viewport.width}-${mode}.png`});
  // Overlay must not intercept a tap on the bottom-right corner of a photo.
  const pos=await timestamp(21).boundingBox();
  await p.mouse.click(pos.x+pos.width/2,pos.y+pos.height/2);
  await p.getByRole("dialog").waitFor(); await p.keyboard.press("Escape"); await p.getByRole("dialog").waitFor({state:"hidden"});
  // Open from shared profile media, while the full-resolution response is delayed.
  await p.getByTitle("Contact info",{exact:true}).click();
  const sheet = p.getByRole("dialog",{name:"Contact info"});
  await sheet.waitFor();
  await sheet.getByRole("button",{name:"Open dark.png"}).click();
  const viewer = p.getByRole("dialog",{name:"You",exact:true});
  await viewer.waitFor();
  await viewer.locator('[data-media-load-state="loading"]').waitFor();
  assert.equal(await viewer.locator('img[alt="dark.png"]').count(),0,"full image is not mounted until tracked bytes finish");
  await viewer.locator('[data-media-load-state]').waitFor({state:"hidden"});
  assert.equal(await viewer.locator('img[alt="dark.png"]').evaluate(e=>getComputedStyle(e).opacity),"1");
  await p.keyboard.press("Escape"); await viewer.waitFor({state:"hidden"});
  assert.ok(await p.getByPlaceholder("Message",{exact:true}).isVisible());
  await p.getByTitle("Contact info",{exact:true}).click();
  await sheet.waitFor();
  await sheet.getByRole("button",{name:"Open unavailable.png"}).click();
  const missing = p.getByRole("dialog",{name:contact.name,exact:true});
  await missing.locator('[data-media-load-state="error"]').waitFor();
  assert.equal(await missing.locator('img[alt="unavailable.png"]').count(),0);
  await p.keyboard.press("Escape"); await missing.waitFor({state:"hidden"});
  await checkOverlay(22); await compact(22);
  await timestamp(22).getByRole("img",{name:"delivered",exact:true}).waitFor();
  assert.equal(await timestamp(22).getByRole("img",{name:"delivered",exact:true}).count(),1);
  const duration=frame(22).locator("[data-media-duration]");
  assert.ok(await duration.isVisible());
  const a=await duration.boundingBox(), b=await timestamp(22).boundingBox();
  assert.ok(a.y+a.height<=b.y,"Duration must not overlap send time");
  if(screenshotDir) await row(22).screenshot({path:screenshotDir+`/media-video-${viewport.width}-${mode}.png`});
  await frame(22).getByRole("button",{name:"Video: clip.webm"}).click();
  await frame(22).locator("video[controls]").waitFor();
  await frame(22).locator("video").evaluate(async e=>{ if(e.readyState<2) await new Promise((resolve,reject)=>{e.addEventListener("loadeddata",resolve,{once:true});e.addEventListener("error",reject,{once:true});setTimeout(()=>reject(Error("Video did not load")),6000);}); });
  await checkOverlay(22,true); await compact(22);
  // The top-right fullscreen button and playback timestamp must remain separate.
  const fs=await frame(22).getByRole("button",{name:"Open full screen"}).boundingBox(), ts=await timestamp(22).boundingBox();
  assert.ok(ts.x+ts.width<=fs.x,"Playback timestamp must not cover fullscreen control");
  if(screenshotDir) await row(22).screenshot({path:screenshotDir+`/media-playing-${viewport.width}-${mode}.png`});
  await frame(22).getByRole("button",{name:"Open full screen"}).click();
  await p.getByRole("dialog").waitFor(); await p.keyboard.press("Escape"); await p.getByRole("dialog").waitFor({state:"hidden"});
  await checkOverlay(23); await compact(23);
  const album = p.getByRole("group",{name:"Album of 5 items"});
  await album.scrollIntoViewIfNeeded();
  assert.equal(await album.locator("[data-media-frame]").count(),4);
  assert.equal(await album.locator("[data-media-timestamp]").count(),1);
  assert.ok(await album.getByText("+1",{exact:true}).isVisible());
  await checkOverlay(27);
  assert.ok(await album.evaluate(e=>e.parentElement.getBoundingClientRect().bottom-e.getBoundingClientRect().bottom<=6),"Album must not reserve a footer");
  if(screenshotDir) await album.screenshot({path:screenshotDir+`/media-album-${viewport.width}-${mode}.png`});
  await checkOverlay(29); await compact(29);
  assert.match(await timestamp(29).innerText(),/edited/);
  assert.match(await timestamp(29).innerText(),/restored/);
  assert.equal(await timestamp(29).getByRole("img",{name:"Starred",exact:true}).count(),1);
  assert.equal(await timestamp(29).getByRole("img",{name:"read",exact:true}).count(),1);
  await frame(29).locator("img").evaluate(e=>e.decode());
  if(screenshotDir) await row(29).screenshot({path:screenshotDir+`/media-dark-photo-${viewport.width}-${mode}.png`});
  assert.equal(await row(30).locator("[data-media-timestamp]").count(),0);
  assert.equal(await row(31).locator("[data-media-timestamp]").count(),0);
  assert.ok(await row(30).getByText("Only available in the Android app").count(),"View once stays a private placeholder");
  const inline = id => row(id).locator("[data-message-time]");
  const inlineLayout = async (id, sameLine = false, detail = false) => {
    await row(id).scrollIntoViewIfNeeded();
    const time = inline(id);
    assert.equal(await time.count(),1,`One inline timestamp for ${id}`);
    const info=await time.evaluate((e,detail)=>{
      const body=e.closest("[data-message-body]"), a=e.getBoundingClientRect(), b=body.getBoundingClientRect();
      const contents=[...body.querySelectorAll(detail?"[data-message-detail]":"[data-message-content]")];
      // Measure real text fragments, not the whole wrapping block.
      const rects=contents.flatMap(content=>{const range=document.createRange();range.selectNodeContents(content);return [...range.getClientRects()].filter(r=>r.width>1&&r.height>1);});
      const overlap=rects.some(r=>a.x<r.right-1&&a.right>r.x+1&&a.y<r.bottom-1&&a.bottom>r.y+1);
      const beside=rects.some(r=>a.y<r.bottom&&a.bottom>r.y);
      let layers=[], parent=e;
      while(parent) {
        const v=getComputedStyle(parent).backgroundColor.match(/[\d.]+/g)?.map(Number);
        if(v){layers.push(v); if(v.length===3||v[3]===1) break;}
        parent=parent.parentElement;
      }
      let bg=[255,255,255];
      for(const c of layers.reverse()) {let alpha=c[3]??1; bg=bg.map((v,i)=>c[i]*alpha+v*(1-alpha));}
      return {within:a.x>=b.x-1&&a.right<=b.right+1&&a.y>=b.y-1&&a.bottom<=b.bottom+1&&a.x>=0&&a.right<=innerWidth,
        overlap,beside,rects:rects.map(r=>({x:r.x,y:r.y,width:r.width,height:r.height})),time:{x:a.x,y:a.y,width:a.width,height:a.height},bodyHeight:b.height,fg:getComputedStyle(e).color,bg:`rgb(${bg.join(",")})`,tick:e.querySelector("[role=img] svg")?getComputedStyle(e.querySelector("[role=img] svg")).color:null,width:b.width};
    },detail);
    assert.ok(info.within&&!info.overlap,`Message ${id}: ${JSON.stringify(info)}`);
    if(sameLine && !info.beside && screenshotDir) await row(id).screenshot({path:screenshotDir+`/failure-${id}-${viewport.width}-${mode}.png`});
    if(sameLine) assert.ok(info.beside,`Timestamp should share existing line for ${id}: ${JSON.stringify(info)}`);
    assert.ok(contrast(info.fg,info.bg)>=4.5,`Timestamp contrast for ${id}: ${JSON.stringify(info)}`);
    if(info.tick) assert.ok(contrast(info.tick,info.bg)>=3,`Receipt contrast for ${id}: ${JSON.stringify(info)}`);
    return info;
  };
  for(const id of [31,32,35,45]) {
    const info=await inlineLayout(id,true);
    assert.ok(info.bodyHeight<=27,`Short message should not grow a footer: ${JSON.stringify(info)}`);
  }
  for(const id of [33,38]) await inlineLayout(id);
  await inlineLayout(41,true,true); await inlineLayout(42,true);
  for(const id of [34,43]) await inlineLayout(id,true);
  // Verify the same receipt and timestamp against every existing outgoing bubble accent.
  const originalAccent=await p.evaluate(()=>document.documentElement.dataset.accent);
  for(const accent of ["emerald","blue","violet","rose","amber","slate"]) {
    await p.evaluate(value=>document.documentElement.dataset.accent=value,accent);
    await inlineLayout(33);
    await inlineLayout(31,true);
  }
  await p.evaluate(value=>{if(value) document.documentElement.dataset.accent=value; else delete document.documentElement.dataset.accent;},originalAccent);
  assert.equal(await inline(33).getByRole("img",{name:"Pinned",exact:true}).count(),1);
  assert.equal(await inline(33).getByRole("img",{name:"Starred",exact:true}).count(),1);
  assert.match(await inline(33).innerText(),/restored/);
  assert.match(await inline(33).innerText(),/edited/);
  assert.equal(await inline(33).getByRole("img",{name:"read",exact:true}).count(),1);
  await row(34).getByText("Mock link preview",{exact:true}).waitFor();
  assert.ok(await row(34).getByRole("link",{name:/https:\/\/example.invalid/}).count());
  await inlineLayout(36,true,true);
  assert.ok(await row(36).getByRole("button",{name:/Download Long document/}).isVisible());
  await row(36).getByRole("button",{name:/Download Long document/}).focus();
  await focusIs(row(36).getByRole("button",{name:/Download Long document/}));
  await inlineLayout(37,true);
  const speed=row(37).getByRole("button",{name:"Playback speed 1×"});
  await speed.focus(); await p.keyboard.press("Enter");
  assert.equal(await row(37).getByRole("button",{name:"Playback speed 1.5×"}).count(),1);
  assert.ok(await row(37).getByRole("slider",{name:"Seek"}).isVisible());
  await row(37).getByRole("button",{name:"Play",exact:true}).click();
  await row(37).getByRole("button",{name:"Pause",exact:true}).waitFor({timeout:5000});
  await row(37).getByRole("slider",{name:"Seek"}).focus();
  await p.keyboard.press("ArrowRight");
  await row(37).getByRole("button",{name:"Pause",exact:true}).click();
  await row(37).getByRole("button",{name:"Play",exact:true}).waitFor();
  await inlineLayout(37,true);
  await inlineLayout(30,true); await inlineLayout(44,true);
  assert.ok(await row(44).getByText("View once video").count());
  assert.equal(await row(30).getByRole("button",{name:/view once/i}).count(),0,"the web never opens view once");
  assert.ok(await row(38).getByRole("button",{name:"Copy"}).count());
  assert.ok(await row(39).getByRole("link",{name:"Open in Maps"}).count());
  assert.equal(await row(39).locator("[data-media-timestamp]").count(),1);
  await checkOverlay(40);
  assert.ok(await row(41).getByRole("button",{name:/Restore ·/}).count());
  if(screenshotDir) for(const id of [30,31,33,34,36,37,38,39,40,41,44])
    await row(id).screenshot({path:screenshotDir+`/compact-${id}-${viewport.width}-${mode}.png`});
  console.log(`Compact metadata: ${viewport.width}×${viewport.height} ${mode} — text, replies, links, documents, audio, view-once, contacts, location, stickers, tombstones passed`);
  console.log(`Media: ${viewport.width}×${viewport.height} ${mode} — photo, video playback, GIF, album, flags, viewer and view-once placeholder passed`);
  await p.context().close();
}

async function emojiChecks(viewport, mode) {
  const p = await page(viewport);
  await p.goto(new URL("/preview", base).href);
  await theme(p, mode === "dark" ? "Dark" : "Light");
  await p.getByText("Sarah Johnson",{exact:true}).first().click();
  const trigger = p.getByRole("button",{name:"Choose emoji"});
  await trigger.focus(); await p.keyboard.press("Enter");
  const picker = p.getByRole("dialog",{name:"Emoji picker"});
  await picker.waitFor(); await p.waitForTimeout(250); await fits(picker,p);
  const pack = picker.getByRole("combobox",{name:"Emoji pack"});
  assert.equal(await pack.inputValue(),"twemoji");
  const search = picker.getByRole("textbox",{name:"Search emoji"});
  await search.fill("grinning");
  const grin = picker.getByRole("button",{name:"Insert grinning 😀"});
  await grin.waitFor();
  const tw = await grin.locator("[data-emoji-glyph]").evaluate(e=>getComputedStyle(e).backgroundImage);
  assert.match(tw,/twemoji-0/);
  await pack.selectOption("noto");
  const noto = await grin.locator("[data-emoji-glyph]").evaluate(e=>getComputedStyle(e).backgroundImage);
  assert.match(noto,/noto-0/); assert.notEqual(noto,tw);
  await search.fill("zzzz"); await picker.getByRole("status").waitFor();
  await search.fill("grinning"); await grin.focus(); await p.keyboard.press("Enter");
  await picker.waitFor({state:"visible"});
  const composer = p.getByPlaceholder("Message",{exact:true});
  assert.equal(await composer.inputValue(),"😀"); await focusIs(composer);
  // Pick repeatedly without closing the panel or losing the insertion point.
  await grin.click();
  assert.equal(await composer.inputValue(),"😀😀"); await focusIs(composer);
  assert.ok(await picker.isVisible());
  await composer.press("Home");
  await grin.click();
  assert.equal(await composer.inputValue(),"😀😀😀"); await focusIs(composer);
  await picker.getByRole("button",{name:"Close emoji picker"}).click();
  await picker.waitFor({state:"hidden"}); await focusIs(composer);
  // Supplementary, combining and joined sequences must stay intact.
  const message = "😀 ❤️ 👍🏼 👨‍👩‍👧‍👦 🏳️‍🌈 text";
  await composer.fill(message);
  await p.getByRole("button",{name:"Send message"}).click();
  await visibleMessageText(p,message);
  await focusIs(composer);
  const body = p.locator("[data-message-body]").filter({hasText:"👍🏼"}).last();
  assert.equal(await body.locator("[data-emoji-glyph]").count(),5);
  assert.equal(await body.locator("[data-emoji-pack=noto]").count(),5);
  const mixed = await body.locator("[data-emoji-glyph]").first().evaluate(e => ({
    width: e.getBoundingClientRect().width, text: parseFloat(getComputedStyle(e.closest("[data-message-body]")).fontSize)
  }));
  assert.ok(mixed.width >= mixed.text * 1.59, JSON.stringify(mixed));
  assert.equal(await body.locator("[data-emoji-native]").count(),0);
  await measure(body.locator("[data-message-time]"));
  await measure(body.locator("[data-message-content]").first());
  if (viewport.width >= 768) {
    const selected = p.locator(".bliss-selected-chat");
    await measure(selected.locator("h3"));
    await measure(selected.locator("p"));
  }
  const send = async text => {
    await composer.fill(text);
    await p.getByRole("button",{name:"Send message"}).click();
    await visibleMessageText(p,text);
    await focusIs(composer);
  };
  await send("😀 ❤️ 🔥");
  const large = p.locator("[data-message-body][data-emoji-only]").last();
  assert.equal(await large.locator("[data-emoji-glyph]").count(),3);
  const size = await large.locator("[data-emoji-glyph]").first().evaluate(e => e.getBoundingClientRect().width);
  assert.ok(size >= mixed.text * 2.55 && size > mixed.width);
  const time = await large.locator("[data-message-time]").boundingBox();
  const lastGlyph = await large.locator("[data-emoji-glyph]").last().boundingBox();
  assert.ok(time && lastGlyph && time.y < lastGlyph.y + lastGlyph.height && time.x >= lastGlyph.x + lastGlyph.width - 1,
    `Emoji-only time should remain beside last emoji: ${JSON.stringify({time,lastGlyph})}`);
  const color = await large.evaluate(e => {
    const bubble = e.closest(".bliss-own-bubble");
    return { fg: getComputedStyle(bubble).color, bg: getComputedStyle(bubble).backgroundColor };
  });
  assert.ok(contrast(color.fg,color.bg) >= 4.5);
  if(mode==="light") assert.ok(luminance(rgb(color.bg)) > .7, "Light theme outgoing surface should be pale");
  await shot(p,`emoji-size-${viewport.width}-${mode}`);
  await trigger.click(); await picker.waitFor();
  await pack.selectOption("system");
  assert.equal(await body.locator("[data-emoji-glyph]").count(),0);
  assert.equal(await body.locator("[data-emoji-native]").count(),5);
  assert.equal(await large.locator("[data-emoji-native]").count(),3);
  await pack.selectOption("twemoji");
  assert.equal(await body.locator("[data-emoji-pack=twemoji]").count(),5);
  await search.fill("heart");
  await p.waitForTimeout(300); await fits(picker,p); await shot(p,`emoji-${viewport.width}-${mode}`);
  await p.keyboard.press("Escape"); await picker.waitFor({state:"hidden"}); await focusIs(trigger);
  assert.ok(await composer.isVisible());
  // Keep the panel open through an actual send via Enter and pointer.
  await trigger.click(); await picker.waitFor();
  await search.fill("grinning"); await grin.click(); await focusIs(composer);
  await composer.press("Enter");
  await visibleMessageText(p,"😀");
  await focusIs(composer); assert.ok(await picker.isVisible());
  await grin.click(); await p.getByRole("button",{name:"Send message"}).click();
  await focusIs(composer); assert.ok(await picker.isVisible());
  await p.keyboard.press("Escape"); await picker.waitFor({state:"hidden"}); await focusIs(composer);
  assert.ok(await composer.isVisible());
  // An open reaction picker and individual message menu anchor the correct row.
  const focusRow = p.locator("[data-message]").filter({hasText:"👍🏼"}).last();
  const actions = focusRow.getByRole("button",{name:"Message actions"});
  await actions.focus(); await actions.press("Enter");
  await p.getByRole("menu").waitFor();
  const active = () => focusRow.evaluate(e => getComputedStyle(e).boxShadow !== "none");
  assert.equal(await active(),true);
  await p.keyboard.press("Escape"); await p.getByRole("menu").waitFor({state:"hidden"});
  assert.equal(await active(),false); assert.ok(await composer.isVisible());
  const reaction = focusRow.getByRole("button",{name:"React",exact:true});
  await reaction.focus(); await reaction.press("Enter");
  const reactions = p.getByRole("dialog",{name:"Choose reaction"});
  await reactions.waitFor(); await p.waitForTimeout(200); await fits(reactions,p);
  assert.equal(await active(),true);
  const thumb = reactions.getByRole("button",{name:"React with 👍"});
  assert.ok((await thumb.locator("[data-emoji-glyph]").boundingBox()).width >= 27);
  await p.keyboard.press("Escape"); await reactions.waitFor({state:"hidden"});
  assert.equal(await active(),false); assert.ok(await composer.isVisible());
  await reaction.press("Enter"); await reactions.waitFor(); await thumb.click(); await reactions.waitFor({state:"hidden"});
  const chip=focusRow.getByRole("button",{name:/👍 1/});
  await chip.waitFor(); assert.ok((await chip.locator("[data-emoji-glyph]").boundingBox()).width>=20);
  await actions.focus(); await actions.press("Enter"); await p.getByRole("menuitem",{name:"Select message"}).click();
  await p.getByRole("button",{name:"Cancel selection"}).waitFor();
  await p.keyboard.press("Escape"); await p.getByRole("button",{name:"Cancel selection"}).waitFor({state:"hidden"});
  assert.ok(await composer.isVisible());
  // Escape closes only the conversation once all transient layers are dismissed.
  await composer.focus(); await composer.fill("Keep this draft");
  await p.keyboard.press("Escape"); await composer.waitFor({state:"hidden"});
  await p.getByText("Sarah Johnson",{exact:true}).first().click();
  assert.equal(await composer.inputValue(),"Keep this draft");
  await composer.fill("");
  // Persist across reload without any account write.
  await p.reload();
  await p.getByText("Sarah Johnson",{exact:true}).first().click();
  await trigger.click(); await picker.waitFor();
  assert.equal(await pack.inputValue(),"twemoji");
  await p.keyboard.press("Escape");
  if(viewport.width<768) await p.getByRole("button",{name:"Back to conversations"}).click();
  await p.getByRole("button",{name:"Settings",exact:true}).click();
  await p.getByRole("button",{name:/Theme Mode, colour/}).click();
  const appearance = p.getByRole("dialog",{name:"Theme",exact:true});
  const choices = appearance.getByRole("group",{name:"Emoji pack"});
  const packChoice = choices.getByRole("combobox",{name:"Emoji pack"});
  assert.equal(await packChoice.inputValue(),"twemoji");
  await packChoice.focus(); await p.keyboard.press("ArrowDown");
  assert.equal(await packChoice.inputValue(),"noto");
  assert.equal(await p.evaluate(()=>localStorage.getItem("bliss.emoji-pack")),"noto");
  await p.waitForTimeout(250); await shot(p,`theme-new-${viewport.width}-${mode}`);
  await p.context().close();
  console.log(`Interactions: ${viewport.width}×${viewport.height} ${mode} — persistent picker, composer focus, layered Escape, reaction highlight, Unicode, sizing, contrast and appearance passed`);
}


async function outboxChecks(viewport, mode) {
  const user={id:"outbox-a",name:"Offline sender",email:"sender@example.invalid"};
  const peer={id:"outbox-b",name:"Offline contact"};
  const peerDevice=await outboxPeerDevice(peer.id), otherDevice=await outboxPeerDevice(peer.id,"second-device");
  const chat={id:"ob",name:peer.name,avatar:"",lastMessage:"Offline fixture",timestamp:1700000000,unreadCount:0,encrypted:true};
  let own,changed=false,hold=false,lose=true;
  const ledger=new Map(),history=[],requests=[];
  const p=await page(viewport,async(route,path)=>{
    const method=route.request().method(),data=route.request().postDataJSON();
    const send=(json,status=200)=>route.fulfill({status,json});
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([chat]);
    if(path==="/devices"&&method==="POST"){own={...data,id:"own-device",userId:user.id};return send({id:own.id},201);}
    if(path==="/chats/ob/devices")return send({encrypted:true,members:[{userId:user.id,name:user.name,me:true},{userId:peer.id,name:peer.name,me:false}],devices:[...(own?[own]:[]),peerDevice,...(changed?[otherDevice]:[])]});
    if(path==="/outbox/capability")return send({enabled:true,version:1});
    if(path.startsWith("/outbox/outbox-a/ob/")){
      requests.push({method,path,data});
      if(hold)return route.abort();
      const id=path.split("/").at(-1),previous=ledger.get(id);
      if(previous)return send(previous);
      if(method==="GET")return send({code:"OUTBOX_NOT_FOUND"},404);
      if(method==="DELETE"){const result={state:"cancelled"};ledger.set(id,result);return send(result);}
      assert.equal(method,"POST");assert.ok(data.e2ee.ct);assert.equal("text" in data,false);
      const result={state:"sent",id:String(100+history.length),timestamp:Math.floor(Date.now()/1000)};
      ledger.set(id,result);
      history.push({id:result.id,text:"",e2ee:data.e2ee,timestamp:result.timestamp,isOwn:true,status:"sent"});
      if(lose){lose=false;return route.abort();}
      return send(result,201);
    }
    if(path==="/chats/ob/messages"){assert.equal(method,"GET","no legacy plaintext send");return send(history);}
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode});
  const composer=p.locator("[data-bliss-composer]");
  const queued=text=>p.locator("[data-outgoing]").filter({hasText:text});
  const open=async()=>{
    await p.getByText(peer.name,{exact:true}).click();await composer.waitFor();
    await p.waitForFunction(()=>!!localStorage.getItem("bliss-devices:outbox-a:ob"));
    await p.waitForFunction(async()=>{
      if(!(await indexedDB.databases()).some(db=>db.name==="bliss-outbox-v1"))return false;
      return new Promise(resolve=>{
      const r=indexedDB.open("bliss-outbox-v1",1);
      r.onerror=()=>resolve(false);
      r.onsuccess=()=>{const db=r.result;
        if(!db.objectStoreNames.contains("keys")){db.close();resolve(false);return;}
        const q=db.transaction("keys").objectStore("keys").get("outbox-a");
        q.onsuccess=()=>{db.close();resolve(!!q.result&&!q.result.extractable);};q.onerror=()=>{db.close();resolve(false);};
      };
    });});
  };
  const sendText=async text=>{await composer.fill(text);await p.getByRole("button",{name:"Send message",exact:true}).click();await queued(text).waitFor();assert.equal(await composer.inputValue(),"");};
  const records=()=>p.evaluate(()=>new Promise((resolve,reject)=>{
    const req=indexedDB.open("bliss-outbox-v1",1);
    req.onerror=()=>reject(req.error);
    req.onsuccess=()=>{const db=req.result,q=db.transaction("jobs").objectStore("jobs").getAll();
      q.onsuccess=()=>{db.close();resolve(q.result.map(r=>({owner:r.owner,id:r.id,state:r.state,attempted:r.attempted,cipherBytes:r.cipher.byteLength,plaintext:"text" in r||"replyId" in r||"recipients" in r})));};
      q.onerror=()=>{db.close();reject(q.error);};
    };
  }));
  try{
    await p.goto(new URL("/chat",base).href);await open();
    await p.context().setOffline(true);
    await sendText("Offline private message");
    assert.equal(requests.length,0);assert.equal((await records())[0].plaintext,false);
    assert.ok((await records())[0].cipherBytes>0);
    await fits(queued("Offline private message"),p);
    await sendText("Cancel before sending");
    await queued("Cancel before sending").getByRole("button",{name:"Cancel send"}).click();
    await queued("Cancel before sending").waitFor({state:"hidden"});
    assert.equal(requests.length,0);assert.equal((await records()).length,1);
    // Reopen while the server is unavailable for queue operations; the encrypted
    // job survives reload with exactly the same ID.
    hold=true;const operation=(await records())[0].id;
    await p.context().setOffline(false);await p.reload();await open();
    await queued("Offline private message").waitFor();
    assert.equal((await records())[0].id,operation);
    hold=false;
    await visibleMessageText(p,"Offline private message");
    await queued("Offline private message").waitFor({state:"hidden"});
    assert.equal(history.length,1);assert.equal((await records()).length,0);
    assert.ok(requests.some(r=>r.method==="GET"&&r.path.endsWith(operation)));
    // A changed recipient set after local queueing must stop unattended delivery.
    await p.context().setOffline(true);await sendText("Review recipients");
    changed=true;await p.context().setOffline(false);
    await queued("Review recipients").getByRole("button",{name:"Review & retry"}).waitFor();
    assert.equal(history.length,1);
    p.on("dialog",dialog=>dialog.accept());
    await queued("Review recipients").getByRole("button",{name:"Review & retry"}).click();
    await visibleMessageText(p,"Review recipients");
    assert.equal(history.length,2);
    assert.equal(requests.filter(r=>r.method==="POST"&&r.data?.e2ee?.k.length===3).length,1);
    console.log(`Outbox browser: ${viewport.width}×${viewport.height} ${mode} — storage, offline cancel, reload, lost ACK, recipient review and ciphertext-only delivery`);
  }finally{await p.context().setOffline(false);await p.context().close();}
}

async function scheduledChecks(viewport, mode) {
  const user={id:"schedule-a",name:"Scheduler",email:"a@example.invalid"};
  const peer={id:"schedule-b",name:"Schedule contact"};
  const gen=async(name,us,id)=>{
    const pair=await crypto.subtle.generateKey({name,namedCurve:"P-256"},true,name==="ECDH"?["deriveBits"]:["sign","verify"]);
    return Buffer.from(await crypto.subtle.exportKey("raw",pair.publicKey)).toString("base64url");
  };
  const peerDevice={id:"peer-device",userId:peer.id,enc:await gen("ECDH"),sig:await gen("ECDSA")};
  let own,items=[],posts=[],failResponse=true,enabled=true;
  const chat={id:"s",name:peer.name,avatar:"",lastMessage:"Fixture schedule",timestamp:1700000000,unreadCount:0,encrypted:true};
  const p=await page(viewport,async(route,path)=>{
    const method=route.request().method(),data=route.request().postDataJSON();
    const send=(json,status=200)=>route.fulfill({status,json});
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([chat,{...chat,id:"g",name:"Group fixture",group:true}]);
    if(path==="/devices"&&method==="POST"){own={...data,id:"my-device",userId:user.id};return send({id:own.id},201);}
    if(path==="/chats/s/devices")return send({encrypted:true,members:[{userId:user.id,name:user.name,me:true},{userId:peer.id,name:peer.name,me:false}],devices:own?[own,peerDevice]:[peerDevice]});
    if(path==="/scheduled/capability")return send({enabled});
    if(path==="/chats/s/scheduled"&&method==="POST"){
      posts.push(data);
      assert.ok(data.e2ee?.ct && data.e2ee?.k.length===2);
      assert.equal("text" in data,false);
      assert.ok(!JSON.stringify(data).includes("Private schedule text"));
      const previous=items.find(m=>m.id===data.id);
      if(previous)return send(previous,200);
      const m={id:data.id,due:data.due,revision:1,state:"pending",e2ee:data.e2ee};items.push(m);
      if(failResponse){failResponse=false;return route.abort();}
      return send(m,201);
    }
    if(path==="/chats/s/scheduled")return send(items);
    if(path.startsWith("/chats/s/scheduled/")){
      const m=items.find(m=>m.id===path.split("/").pop());assert.ok(m);
      assert.equal(data.revision,m.revision);
      m.revision++;
      if(method==="PUT"){assert.ok(data.e2ee?.ct);assert.equal("text" in data,false);m.e2ee=data.e2ee;m.due=data.due;}
      if(method==="DELETE"){m.state="cancelled";delete m.e2ee;}
      return send(m);
    }
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/events")return route.abort();
    if(path.endsWith("/messages")||path==="/calls"||path==="/appearance/wallpapers")return send([]);
    if(path==="/privacy")return send({showPresence:true});
    if(path.endsWith("/presence"))return send({connected:true});
    return send({},path.startsWith("/e2ee/")?503:200);
  });
  await p.goto(new URL("/chat",base).href);
  await p.getByText(peer.name,{exact:true}).click();
  for(let i=0;i<120&&!own;i++)await new Promise(resolve=>setTimeout(resolve,25));
  assert.ok(own,"Browser did not register its encryption device");
  await menu(p).click();await item(p,"Scheduled messages").click();
  const dialog=p.getByRole("dialog",{name:"Scheduled messages"});await dialog.waitFor();
  await dialog.getByRole("textbox",{name:"Message",exact:true}).fill("Private schedule text");
  await dialog.getByRole("button",{name:"Schedule message",exact:true}).click();
  await dialog.getByRole("alert").waitFor();
  assert.match(await dialog.getByRole("alert").innerText(),/did not confirm/);
  await dialog.getByRole("button",{name:"Retry same request"}).click();
  // A background refresh can surface the first saved item before the retry
  // responds. Await the acknowledgement, not only the appearance of the text.
  await dialog.getByText("Message scheduled.",{exact:true}).waitFor();
  await dialog.getByText("Private schedule text",{exact:true}).waitFor();
  assert.equal(posts.length,2);assert.deepEqual(posts[0],posts[1]);assert.equal(items.length,1);
  await dialog.getByRole("button",{name:"Edit",exact:true}).click();
  await dialog.getByRole("textbox",{name:"Message",exact:true}).fill("Edited schedule text");
  await dialog.getByRole("button",{name:"Save changes"}).click();
  await dialog.getByText("Edited schedule text",{exact:true}).waitFor();
  await dialog.getByRole("button",{name:"Cancel",exact:true}).click();
  await dialog.getByRole("button",{name:"Keep",exact:true}).click();
  assert.equal(items[0].state,"pending");
  await dialog.getByRole("button",{name:"Cancel",exact:true}).click();
  await dialog.getByRole("button",{name:"Cancel schedule"}).click();
  await dialog.getByText("Cancelled",{exact:true}).waitFor();assert.equal(items[0].e2ee,undefined);
  await p.waitForTimeout(250);await fits(dialog,p);await shot(p,`scheduled-${viewport.width}-${mode}`);
  await p.keyboard.press("Escape");await dialog.waitFor({state:"hidden"});
  if(viewport.width<768)await p.getByRole("button",{name:"Back to conversations"}).click();
  await p.getByText("Group fixture",{exact:true}).click();await menu(p).click();assert.equal(await item(p,"Scheduled messages").count(),0);
  await p.context().close();
  console.log(`Scheduled UI: ${viewport.width}×${viewport.height} ${mode} — encrypted create, idempotent retry, edit, cancel/keep, group exclusion passed`);
}


async function swipeChecks(viewport, mode) {
  const user={id:"swipe-user",name:"Swipe user",email:"swipe@example.invalid"};
  const peer={id:"swipe-chat",name:"Swipe contact",avatar:"",lastMessage:"Swipe fixture",timestamp:1700000000,unreadCount:0,encrypted:false};
  const baseTime=1700000000;
  const msg=(id,text,own=false)=>({id:String(id),text,isOwn:own,status:"read",timestamp:baseTime+id*120});
  const messages=Array.from({length:12},(_,i)=>msg(i+1,`Earlier message ${i+1}`,i%2===0));
  messages.push(
    msg(20,"Swipe incoming message"),
    msg(21,"Swipe outgoing message",true),
    {...msg(22,"",false),attachment:{name:"swipe.png",mime:"image/png",size:brightPng.length,inline:true,width:640,height:360}},
    {...msg(23,"",true),attachment:{name:"swipe.wav",mime:"audio/wav",inline:true,size:fixtureAudio.length,duration:4000,waveform:"AgQIECEQAgQIEA"}},
    {...msg(24,"",false),attachment:{name:"private.png",mime:"image/png",size:100,inline:true,viewOnce:true}},
    {...msg(25,"",true),deleted:true},
    {...msg(26,"Unreadable",false),e2eeError:true},
    {...msg(27,"audio call · missed",false),system:"call:fixture"},
    msg(28,"See https://example.invalid/gesture"),
    msg(29,"Last message",true),
    {...msg(48,"",false),attachment:{name:"album-a.png",mime:"image/png",size:brightPng.length,inline:true,width:640,height:360}},
    {...msg(49,"",false),timestamp:baseTime+48*120+10,attachment:{name:"album-b.png",mime:"image/png",size:brightPng.length,inline:true,width:640,height:360}}
  );
  const posts=[]; let openedOnce=0;
  const p=await page(viewport,async(route,path)=>{
    const method=route.request().method();
    const send=(json,status=200)=>route.fulfill({status,json});
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([peer]);
    if(path==="/chats/swipe-chat/devices")return send({encrypted:false,members:[{userId:user.id,name:user.name,me:true},{userId:"other",name:peer.name,me:false}],devices:[]});
    if(path==="/chats/swipe-chat/messages"&&method==="POST"){
      const data=route.request().postDataJSON(); posts.push(data);
      const original=messages.find(m=>m.id===data.replyId);
      messages.push({...msg(50,data.text,true),replyTo:original?{id:original.id,sender:original.isOwn?"You":peer.name,text:original.text}:undefined});
      return send({id:"50"},201);
    }
    if(path==="/chats/swipe-chat/messages")return send(messages);
    if(path==="/chats/swipe-chat/block"&&method==="POST"){peer.blocked=true;return send({blocked:true});}
    if(path.endsWith("/22/media")||path.endsWith("/48/media")||path.endsWith("/49/media"))return route.fulfill({status:200,contentType:"image/png",body:brightPng});
    if(path.endsWith("/23/media"))return route.fulfill({status:200,contentType:"audio/wav",body:fixtureAudio});
    if(path.endsWith("/24/view")){openedOnce++;return route.fulfill({status:410,body:""});}
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers")return send([]);
    if(path==="/privacy")return send({showPresence:true});
    if(path.endsWith("/presence"))return send({connected:true});
    return send({},path.startsWith("/e2ee/")?503:200);
  }, {hasTouch:true,isMobile:true});
  await p.goto(new URL("/chat",base).href);
  await p.getByText(peer.name,{exact:true}).click();
  const row=id=>p.locator(`[data-message="${id}"]`);
  const preview=p.locator("[data-reply-preview]");
  const composer=p.getByPlaceholder("Message",{exact:true});
  const cdp=await p.context().newCDPSession(p);
  const dispatch=(type,x,y)=>cdp.send("Input.dispatchTouchEvent",{type,touchPoints:type==="touchEnd"||type==="touchCancel"?[]:[{x,y,id:1,radiusX:3,radiusY:3}]});
  const locate=async locator=>{
    await locator.scrollIntoViewIfNeeded(); await p.waitForTimeout(80);
    const b=await locator.boundingBox();assert.ok(b);
    const x=Math.min(viewport.width-25,Math.max(25,b.x+b.width/2)),y=b.y+b.height/2;
    return {x,y};
  };
  const drag=async (locator,dx,dy,{end=true,armed=false}={})=>{
    const {x,y}=await locate(locator);
    await dispatch("touchStart",x,y);
    for(let i=1;i<=5;i++){await dispatch("touchMove",x+dx*i/5,y+dy*i/5);await p.waitForTimeout(18);}
    if(armed){
      await p.locator('[data-swipe-armed="true"]').waitFor();
      assert.equal(await preview.count(),0,"reply should activate only on release");
      assert.ok(await p.locator("[data-swipe-reply-cue]").isVisible());
      await shot(p,`swipe-armed-${viewport.width}-${mode}`);
    }
    if(end){await dispatch("touchEnd",x+dx,y+dy);await p.waitForTimeout(200);}
    return {x,y};
  };
  await row(20).waitFor();
  const first=row(20).locator("[data-reply-bubble]");
  const own=row(21).locator("[data-reply-bubble]");
  await composer.fill("Preserve my draft");
  await drag(first,32,0);
  assert.equal(await preview.count(),0,"short drag must not reply");
  await drag(first,76,1,{armed:true});
  await preview.getByText("Swipe incoming message",{exact:true}).waitFor();
  assert.equal(await composer.inputValue(),"Preserve my draft"); await focusIs(composer);
  await p.getByRole("button",{name:"Send message",exact:true}).click();
  await visibleMessageText(p,"Preserve my draft"); assert.equal(posts.length,1);
  assert.equal(posts[0].replyId,"20"); assert.equal(posts[0].text,"Preserve my draft");
  await preview.waitFor({state:"hidden"});
  await drag(own,-76,1,{armed:true});
  await preview.getByText("Swipe outgoing message",{exact:true}).waitFor();
  await p.getByRole("button",{name:"Cancel reply"}).click();
  // Reversing across the threshold before release cancels.
  const reversed=await drag(first,74,0,{end:false});
  await dispatch("touchMove",reversed.x+8,reversed.y);
  await dispatch("touchEnd",reversed.x+8,reversed.y);
  await p.waitForTimeout(200);assert.equal(await preview.count(),0);
  // Vertical movement scrolls, never replies.
  await first.scrollIntoViewIfNeeded();
  const scroll=async()=>row(20).evaluate(e=>{let p=e.parentElement;while(p&&getComputedStyle(p).overflowY!=="auto")p=p.parentElement;return p?.scrollTop??0;});
  const before=await scroll();
  await drag(first,3,-75);assert.equal(await preview.count(),0);
  assert.notEqual(await scroll(),before,"vertical swipe should scroll");
  // Long press still enters multi-select; no gesture while selecting.
  const long=await locate(first);
  await dispatch("touchStart",long.x,long.y);await p.waitForTimeout(580);
  await dispatch("touchEnd",long.x,long.y);
  await p.getByRole("button",{name:"Cancel selection"}).waitFor();
  assert.equal(await row(20).getAttribute("data-swipe-reply"),null);
  await p.getByRole("button",{name:"Cancel selection"}).click();
  // A second finger anywhere aborts the armed gesture instead of replying.
  const multi=await drag(first,70,0,{end:false});
  await cdp.send("Input.dispatchTouchEvent",{type:"touchStart",touchPoints:[
    {x:multi.x+70,y:multi.y,id:1,radiusX:3,radiusY:3},
    {x:multi.x,y:multi.y+12,id:2,radiusX:3,radiusY:3}]});
  await cdp.send("Input.dispatchTouchEvent",{type:"touchEnd",touchPoints:[]});
  await p.waitForTimeout(250);assert.equal(await preview.count(),0);
  assert.equal(await p.locator('[data-swipe-active="true"]').count(),0);
  // Mouse drags on a desktop-compatible input do not initiate a touch reply.
  const mousePoint=await locate(first);
  await p.mouse.move(mousePoint.x,mousePoint.y);await p.mouse.down();
  await p.mouse.move(mousePoint.x+76,mousePoint.y,{steps:5});await p.mouse.up();
  assert.equal(await preview.count(),0);
  // Ordinary media taps still open, but a drag over a photo replies without opening.
  const photo=row(22).getByRole("button",{name:"Photo: swipe.png"});
  await drag(photo,76,0,{armed:true});
  await preview.getByText("swipe.png",{exact:true}).waitFor();
  assert.equal(await p.getByRole("dialog").count(),0);
  await p.getByRole("button",{name:"Cancel reply"}).click();
  const photoPoint=await locate(photo);await p.touchscreen.tap(photoPoint.x,photoPoint.y);
  const viewer=p.getByRole("dialog");await viewer.waitFor();
  await viewer.getByRole("button",{name:"Close",exact:true}).click();await viewer.waitFor({state:"hidden"});
  // Native/special media and unsafe messages retain their original controls.
  const seek=row(23).getByRole("slider",{name:"Seek"});await drag(seek,58,0);
  assert.equal(await preview.count(),0);
  for(const id of [24,25,26,27,48,49])assert.equal(await row(id).getAttribute("data-swipe-reply"),null);
  await p.getByRole("group",{name:"Album of 2 items"}).waitFor();
  assert.equal(openedOnce,0);
  // Accessible context-menu reply path remains identical.
  const action=row(20).getByRole("button",{name:"Message actions"});
  await action.focus();await action.press("Enter");
  await p.getByRole("menuitem",{name:"Reply",exact:true}).click();
  await preview.getByText("Swipe incoming message",{exact:true}).waitFor();
  await p.getByRole("button",{name:"Cancel reply"}).click();
  // Blocked direct chats keep the composer unavailable and disable swipe reply.
  await menu(p).click();p.once("dialog",d=>d.accept());await item(p,/Block Swipe contact/).click();
  await p.getByText("You blocked Swipe contact.",{exact:true}).waitFor({timeout:12000});
  assert.equal(await row(20).getAttribute("data-swipe-reply"),null);
  await p.context().close();
  console.log(`Swipe reply: ${viewport.width}×${viewport.height} ${mode} — real touch drag, release threshold, focus/draft, reply payload, scroll, reverse, long press, media tap, excluded controls and keyboard menu passed`);
}

async function loadingChecks(viewport, mode) {
  const user={id:"qa-load-user",name:"Loading fixture",email:"qa-loading@example.invalid",avatar:"",about:""};
  const c=(id,name,archived=false)=>({id,name,avatar:"",lastMessage:"Known preview",timestamp:1700000000,unreadCount:0,archived,encrypted:false});
  const a=c("1","QA history A"), b=c("2","QA history B"), archived=c("3","QA archived",true);
  const fixtureMessage={id:"55",text:"Loaded history A",timestamp:1700000000,isOwn:false,status:"read"};
  let listMode="delay", aMode="delay", bMode="fail", releaseList, releaseA, releaseSession, releaseBundle;
  let sessionStarted=0;
  const sessionDelay=new Promise(resolve=>{releaseSession=resolve;});
  const bundleDelay=new Promise(resolve=>{releaseBundle=resolve;});
  const listDelay=new Promise(resolve=>{releaseList=resolve;});
  const aDelay=new Promise(resolve=>{releaseA=resolve;});
  const receipts=[];
  let aStarted=0, aFinished=0, listStarted=0;
  const p=await page(viewport,async(r,path)=>{
    const send=(body,status=200)=>r.fulfill({status,json:body});
    const method=r.request().method();
    if(path==="/auth/get-session"){sessionStarted++;await sessionDelay;return send(user);}
    if(path==="/chats"){
      listStarted++;
      const stage=listMode;
      if(stage==="delay"){await listDelay;return send({},503);}
      if(stage==="fail")return send({},503);
      return send(stage==="empty"?[]:[a,b,archived]);
    }
    if(path==="/chats/1/messages"&&method==="GET"){
      aStarted++;
      const stage=aMode;
      if(stage==="delay"){await aDelay;aFinished++;return send([fixtureMessage]);}
      return stage==="fail"?send({},503):stage==="denied"?send({},404):send([fixtureMessage]);
    }
    if(path==="/chats/2/messages"&&method==="GET")return bMode==="fail"?send({},503):send([]);
    if(path==="/chats/3/messages")return send([]);
    if(path.endsWith("/receipt")){receipts.push(path);return send({});}
    if(path.endsWith("/devices"))return send({encrypted:false,members:[{userId:user.id,name:user.name,me:true}],devices:[]});
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/profile")return send(user);
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    if(path==="/events")return r.abort();
    if(path.endsWith("/presence"))return send({connected:true});
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode});
  await p.addInitScript(mode=>{
    localStorage.setItem("bliss.appearance",JSON.stringify({theme:mode}));
    localStorage.setItem("vite-ui-theme",mode==="dark"?"light":"dark");
    // Samples actual rendered frames until the first successful/error transition.
    window.__qaLoadFrames=[];
    const observe=()=>{
      if(window.__qaLoadFrames.length>=300)return;
      const root=document.getElementById("root");
      const loader=root?.querySelector("[data-bliss-startup]");
      if(root?.firstElementChild)window.__qaLoadFrames.push({
        loader:!!loader,
        falseEmpty:/No chats yet|Start your first chat/.test(root.textContent||""),
        dark:document.documentElement.classList.contains("dark"),
      });
      requestAnimationFrame(observe);
    };requestAnimationFrame(observe);
  },mode);
  await p.route(url=>url.origin===base.origin&&(url.pathname==="/src/main.tsx"||/^\/assets\/index-.*\.js$/.test(url.pathname)),async route=>{await bundleDelay;await route.continue();});
  const startup=p.locator('[data-bliss-startup]');
  const listFeedback=p.locator('[data-load-kind="chats"]').first();
  const historyFeedback=p.locator('[data-load-kind="history"]');
  const intro=p.getByText("No chats yet",{exact:true});
  const firstMessage=p.getByText("Start a conversation",{exact:true});
  const row=name=>p.locator('[data-sidebar="menu-button"]').filter({hasText:name});
  const choose=async name=>{
    const back=p.getByRole("button",{name:"Back to conversations"});
    if(await back.isVisible())await back.click();
    await row(name).click();
  };
  const refresh=()=>p.evaluate(()=>window.dispatchEvent(new Event("bliss:e2ee-restored")));
  try {
    await p.goto(new URL("/chat",base).href,{waitUntil:"commit"});
    await startup.waitFor();
    assert.equal(await startup.getByText("Preparing Bliss…").count(),1);
    // The pre-bundle HTML shell must match the chosen mode, independently of React.
    await p.waitForFunction(mode=>document.documentElement.classList.contains(mode),mode);
    const shellColor=await startup.evaluate(e=>getComputedStyle(e).backgroundColor);
    assert.notEqual(shellColor,"rgba(0, 0, 0, 0)");
    releaseBundle();
    for(let i=0;i<60&&!sessionStarted;i++)await p.waitForTimeout(50);
    assert.ok(sessionStarted>=1);
    assert.ok(await startup.isVisible(),"session check must keep the preparation shell");
    assert.equal(await startup.evaluate(e=>getComputedStyle(e).backgroundColor),shellColor);
    releaseSession();
    for(let i=0;i<60&&!listStarted;i++)await p.waitForTimeout(50);
    assert.ok(listStarted>=1);
    assert.ok(await startup.isVisible(),"initial chat preparation must keep the shell");
    assert.equal(await startup.evaluate(e=>getComputedStyle(e).backgroundColor),shellColor);
    assert.equal(await intro.count(),0);
    assert.equal(await p.getByText("Start your first chat",{exact:true}).count(),0);
    const frames=await p.evaluate(()=>window.__qaLoadFrames);
    assert.ok(frames.length>0);
    assert.ok(frames.every(f=>f.loader&&!f.falseEmpty&&f.dark===(mode==="dark")),"startup flashed an intermediate UI");
    // A failed initial list is not a new-account/onboarding screen.
    listMode="fail";releaseList();
    await p.locator('[data-load-kind="chats"][data-chat-load="error"]').first().waitFor();
    await startup.waitFor({state:"hidden"});
    assert.equal(await intro.count(),0);
    listMode="rows";
    const retryList=listFeedback.getByRole("button",{name:"Retry loading chats"});
    await retryList.focus();await p.keyboard.press("Enter");
    await row(a.name).waitFor();
    assert.equal(await intro.count(),0);
    const search=p.getByRole("textbox",{name:"Search conversations"});
    await search.fill("not a matching name");
    await p.getByText(/No chats match/).waitFor();
    await search.fill("");
    await p.getByRole("button",{name:/^Archived/}).click();
    await row(archived.name).waitFor();
    await p.getByRole("button",{name:"Back to chats"}).click();

    // Slow history A must not be rendered as empty or expose Clear chat.
    await choose(a.name);
    await historyFeedback.waitFor();
    assert.equal(await historyFeedback.getAttribute("data-chat-load"),"loading");
    assert.equal(await firstMessage.count(),0);
    await menu(p).click();
    assert.equal(await item(p,"Clear chat").isDisabled(),true);
    await p.keyboard.press("Escape");
    for(let i=0;i<30&&!aStarted;i++)await p.waitForTimeout(50);
    assert.ok(aStarted>=1);
    await choose(b.name);
    await p.locator('[data-load-kind="history"][data-chat-load="error"]').waitFor();
    assert.equal(await firstMessage.count(),0);
    // Retry B succeeds with a genuinely empty history.
    bMode="empty";
    await historyFeedback.getByRole("button",{name:"Retry loading messages"}).click();
    await firstMessage.waitFor();
    assert.ok(aStarted>=1);
    aMode="ready";releaseA();
    for(let i=0;i<30&&!aFinished;i++)await p.waitForTimeout(50);
    assert.ok(aFinished>=1);
    await p.waitForTimeout(250);
    assert.equal(await p.locator('[data-message="55"]').count(),0);
    assert.ok(!receipts.includes("/chats/1/receipt"),"late A response marked a closed chat read");
    await firstMessage.waitFor();
    await p.locator("[data-bliss-composer]").fill("Draft retained");

    await choose(a.name);
    await visibleMessageText(p,fixtureMessage.text);
    // Failed refresh retains known rows and does not render an empty state.
    listMode="fail";aMode="fail";
    await refresh();
    await p.locator('[data-load-kind="history"][data-chat-load="stale"]').waitFor();
    await visibleMessageText(p,fixtureMessage.text);
    assert.equal(await firstMessage.count(),0);
    if(viewport.width>=768){
      await p.locator('[data-load-kind="chats"][data-chat-load="stale"]').first().waitFor();
      await row(a.name).waitFor();
      await search.fill("no matching data");
      assert.equal(await p.getByText(/No chats match/).count(),0);
      await search.fill("");
    }
    listMode="rows";aMode="ready";
    await historyFeedback.getByRole("button",{name:"Retry loading messages"}).click();
    await historyFeedback.waitFor({state:"hidden"});
    await refresh();
    await choose(b.name);
    await firstMessage.waitFor();
    assert.equal(await p.locator("[data-bliss-composer]").inputValue(),"Draft retained");
    // A cached empty snapshot must not be described as current after a refresh fails.
    bMode="fail";await refresh();
    await p.locator('[data-load-kind="history"][data-chat-load="stale"]').waitFor();
    assert.equal(await firstMessage.count(),0);
    bMode="empty";
    await historyFeedback.getByRole("button",{name:"Retry loading messages"}).click();
    await firstMessage.waitFor();
    assert.equal(await p.locator("[data-bliss-composer]").inputValue(),"Draft retained");
    // Access denial clears the cached message bodies rather than showing them as stale.
    await choose(a.name);await visibleMessageText(p,fixtureMessage.text);
    aMode="denied";await refresh();
    await p.getByText("You no longer have access to this conversation",{exact:true}).waitFor();
    assert.equal(await p.locator('[data-message="55"]').count(),0);
    // An actually empty account still receives the original onboarding.
    listMode="empty";
    await p.reload();
    await intro.waitFor();
    listMode="fail";await refresh();
    await p.locator('[data-load-kind="chats"][data-chat-load="stale"]').first().waitFor();
    assert.equal(await intro.count(),0);
    listMode="empty";
    await listFeedback.getByRole("button",{name:"Retry loading chats"}).click();
    await intro.waitFor();
    await shot(p,`qa-loading-empty-${viewport.width}-${mode}`);
    console.log(`Loading QA: ${viewport.width}×${viewport.height} ${mode} — delayed, error/retry, true empty, stale cache, search/archive, switching and draft/receipt checks`);
  } finally {
    releaseList();releaseA();releaseBundle();releaseSession();
    await p.context().close();
  }
}

// Collect frames and DOM updates while a controlled dialog closes. A hidden
// (or already unmounted) portal is safe; a visible closed layer or changed
// title is the regression the user saw in Brave.
async function watchDialogExit(p, purpose, title, action) {
  const selector=`[data-bliss-dialog-purpose="${purpose}"]`;
  await p.evaluate(({selector,title})=>{
    const problems=new Set();let samples=0,raf;
    const visible=el=>{const style=getComputedStyle(el),box=el.getBoundingClientRect();return style.display!=="none"&&style.visibility!=="hidden"&&box.width>0&&box.height>0;};
    const sample=()=>{
      samples++;
      for(const layer of document.querySelectorAll('[data-bliss-dialog-layer][data-state="closed"]')){
        if(visible(layer))problems.add("visible closed "+layer.getAttribute("data-bliss-dialog-layer"));
      }
      for(const dialog of document.querySelectorAll(selector)){
        if(!visible(dialog))continue;
        const label=document.getElementById(dialog.getAttribute("aria-labelledby"))?.textContent?.trim()||dialog.querySelector("h2")?.textContent?.trim()||"";
        if(label!==title)problems.add("changed visible title: "+label);
        if(title==="Theme"&&dialog.textContent.includes("These preferences are not available yet."))problems.add("settings fallback showing");
      }
    };
    const observer=new MutationObserver(sample);
    observer.observe(document.body,{subtree:true,childList:true,attributes:true,characterData:true});
    const loop=()=>{sample();raf=requestAnimationFrame(loop);};loop();
    window.__blissDialogExitFinish=()=>{observer.disconnect();cancelAnimationFrame(raf);sample();return {samples,problems:[...problems]};};
  },{selector,title});
  await action();
  await p.locator(selector).waitFor({state:"hidden"});
  await p.waitForTimeout(260);
  const frames=await p.evaluate(()=>window.__blissDialogExitFinish());
  assert.ok(frames.samples>1);
  assert.deepEqual(frames.problems,[],`${purpose}: ${title}`);
}

async function dialogChecks(viewport,mode,reducedMotion) {
  const user={id:"dialog-user",name:"Dialog fixture",email:"dialog@example.invalid",avatar:"",about:""};
  const chat={id:"1",name:"Dialog QA contact",avatar:"",lastMessage:"Dialog message",timestamp:1700000000,unreadCount:0,encrypted:false};
  const mutations=[];
  const p=await page(viewport,async(r,path)=>{
    const method=r.request().method(),send=(body,status=200)=>r.fulfill({status,json:body});
    if(method==="POST"&&(path==="/groups"||path==="/chats"||path.endsWith("/delete-messages")))mutations.push(path);
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([chat]);
    if(path==="/chats/1/messages")return send([{id:"11",text:"Dialog message",timestamp:1700000000,isOwn:true,status:"read"}]);
    if(path==="/chats/1/devices")return send({encrypted:false,members:[{userId:user.id,name:user.name,me:true}],devices:[]});
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/profile")return send(user);
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    if(path==="/events")return r.abort();
    if(path.endsWith("/presence"))return send({connected:true});
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode,reducedMotion});
  try {
    await p.goto(new URL("/chat",base).href);
    await p.getByText(chat.name,{exact:true}).first().click();
    await visibleMessageText(p,"Dialog message");
    const clearOpen=async()=>{await menu(p).click();await item(p,"Clear chat").click();await clear(p).waitFor();};
    for(const method of ["cancel","escape","close","outside","cancel"]){
      await clearOpen();
      if(reducedMotion==="reduce")assert.equal(await clear(p).evaluate(e=>getComputedStyle(e).animationName),"none");
      assert.match(await clear(p).innerText(),/Other participants keep their history/);
      await watchDialogExit(p,"chat-confirm","Clear chat?",async()=>{
        if(method==="cancel")await clear(p).getByRole("button",{name:"Cancel"}).click();
        else if(method==="close")await clear(p).getByRole("button",{name:"Close",exact:true}).click();
        else if(method==="outside")await p.mouse.click(3,3);
        else await p.keyboard.press("Escape");
      });
      await focusIs(menu(p));
      await visibleMessageText(p,"Dialog message");
    }
    await menu(p).click();await item(p,"Select messages").click();
    await p.getByRole("button",{name:"Select message Dialog message"}).click();
    const deleteButton=p.getByRole("button",{name:"Delete selected"});
    await deleteButton.click();
    const deletion=p.getByRole("dialog",{name:"Delete 1 selected?"});
    await deletion.waitFor();
    await watchDialogExit(p,"chat-confirm","Delete 1 selected?",()=>deletion.getByRole("button",{name:"Cancel"}).click());
    await focusIs(deleteButton);
    await p.getByRole("button",{name:"Cancel selection"}).click();
    if(viewport.width<768)await p.getByRole("button",{name:"Back to conversations"}).click();

    await p.getByRole("button",{name:"Settings",exact:true}).click();
    const appearanceTrigger=p.getByRole("button",{name:/Theme Mode, colour/});
    await appearanceTrigger.click();
    const appearance=p.getByRole("dialog",{name:"Theme",exact:true});
    await appearance.waitFor();
    await watchDialogExit(p,"settings-section","Theme",()=>p.keyboard.press("Escape"));
    await focusIs(appearanceTrigger);
    await appearanceTrigger.click();await appearance.waitFor();
    await watchDialogExit(p,"settings-section","Theme",()=>appearance.getByRole("button",{name:"Close",exact:true}).click());
    await focusIs(appearanceTrigger);
    if(viewport.width<768){
      await p.getByRole("button",{name:"Back",exact:true}).click();
      const back=p.getByRole("button",{name:"Back to conversations"});
      if(await back.isVisible())await back.click();
    }
    await p.getByRole("button",{name:"New conversation"}).click();
    const groupTrigger=p.getByRole("button",{name:"New Group",exact:true});
    await groupTrigger.click();
    const group=p.getByRole("dialog",{name:"New Group",exact:true});
    await group.waitFor();
    await group.getByPlaceholder("Group name").fill("Cancelled fixture group");
    await group.getByPlaceholder("Registered emails, comma separated").fill("fixture@example.invalid");
    await watchDialogExit(p,"new-conversation","New Group",()=>group.getByRole("button",{name:"Close",exact:true}).click());
    await focusIs(groupTrigger);
    const contactTrigger=p.getByRole("button",{name:"New Contact",exact:true});
    await contactTrigger.click();
    const contact=p.getByRole("dialog",{name:"New Contact",exact:true});
    await contact.waitFor();
    await watchDialogExit(p,"new-conversation","New Contact",()=>p.keyboard.press("Escape"));
    await focusIs(contactTrigger);
    await groupTrigger.click();await group.waitFor();
    assert.equal(await group.getByPlaceholder("Group name").inputValue(),"");
    await watchDialogExit(p,"new-conversation","New Group",()=>p.keyboard.press("Escape"));
    assert.deepEqual(mutations,[],"cancelled dialog must never create or delete data");
    console.log(`Dialog QA: ${viewport.width}×${viewport.height} ${mode} reduced-motion=${reducedMotion} — close frames, focus, repeated open/close, no mutations`);
  } finally {await p.context().close();}
}

async function attachmentPreviewChecks(viewport, mode) {
  const user={id:"100",name:"Fixture User",email:"fixture@example.invalid",avatar:""};
  const chat={id:"2",name:"Attachment fixture",lastMessage:"",timestamp:1700000000,unreadCount:0,encrypted:false};
  const uploads=[], mutations=[], messages=[];
  let rejectNext=false, loseNext=false;
  const p=await page(viewport,async(route,path)=>{
    const send=(body,status=200)=>route.fulfill({status,json:body});
    const req=route.request();
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([chat]);
    if(path==="/chats/2/messages"&&req.method()==="GET")return send(messages);
    if(path==="/devices")return send({id:"mock-device"},201);
    if(path==="/chats/2/devices")return send({encrypted:false,members:[{userId:"100",me:true,name:user.name},{userId:"2",me:false,name:chat.name}],devices:[]});
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers")return send([]);
    if(path.endsWith("/thumbnails")){
      mutations.push(path);
      return send({id:"thumb-id"},201);
    }
    if(path==="/chats/2/attachments"){
      mutations.push(path);
      const url=new URL(req.url()), name=url.searchParams.get("name"), captionHeader=req.headers()["x-bliss-caption"];
      const caption=captionHeader?Buffer.from(captionHeader,"base64url").toString("utf8"):"";
      assert.ok(!url.searchParams.has("caption")&&!url.href.includes(encodeURIComponent(captionHeader?caption:"impossible text")));
      uploads.push({name,caption,once:url.searchParams.get("viewOnce")==="1"});
      if(rejectNext&&name==="second.png"){rejectNext=false;return send({code:"ATTACHMENT_BUSY"},429);}
      if(loseNext){loseNext=false;return send({code:"UNAVAILABLE"},503);}
      const id=String(200+uploads.length);
      messages.push({id,text:caption||"Attachment: "+name,timestamp:1700000000+uploads.length,isOwn:true,status:"sent",
        attachment:{name,size:brightPng.length,mime:"image/png",inline:true,width:640,height:360,viewOnce:url.searchParams.has("viewOnce")}});
      return send({id},201);
    }
    if(path.endsWith("/blobs")||path==="/chats/2/messages"){mutations.push(path);return send({},500);}
    if(path.endsWith("/media"))return route.fulfill({status:200,contentType:"image/png",body:brightPng});
    return send({});
  });
  try {
    await p.goto(new URL("/chat",base).href);
    await p.getByText(chat.name,{exact:true}).click();
    const composer=p.locator("[data-bliss-composer]");
    await composer.fill("Keep this draft");
    const file=(name,buffer=brightPng,mimeType="image/png")=>({name,mimeType,buffer});
    const select=async(files,mode="Photos & Videos")=>{
      await p.getByRole("button",{name:"Attach file"}).click();
      const chooser=p.waitForEvent("filechooser");
      await p.getByRole("button",{name:mode,exact:true}).click();
      await (await chooser).setFiles(files);
    };
    await select([file("first.png"),file("second.png"),file("clip.webm",fixtureVideo,"video/webm")]);
    let dialog=p.getByRole("dialog",{name:"Preview attachments"});
    await dialog.waitFor();
    await fits(dialog,p);
    await dialog.getByLabel("Caption").fill("First caption 👋");
    await dialog.getByRole("button",{name:"Move attachment later"}).click();
    assert.equal(await dialog.getByLabel("Caption").inputValue(),"First caption 👋");
    await dialog.getByRole("button",{name:/Select attachment 3: clip/}).click();
    assert.equal(await dialog.locator("video").count(),1);
    await dialog.getByRole("button",{name:"Remove attachment"}).click();
    assert.equal(mutations.length,0,"choosing, reordering and previewing cannot upload");
    await p.keyboard.press("Escape");
    await dialog.waitFor({state:"hidden"});
    assert.equal(mutations.length,0);
    assert.equal(await composer.inputValue(),"Keep this draft");
    await focusIs(composer);

    await select([file("first.png"),file("second.png")]);
    dialog=p.getByRole("dialog",{name:"Preview attachments"});
    await dialog.getByLabel("Caption").fill("First caption 👋");
    await dialog.getByRole("button",{name:/Select attachment 2/}).click();
    await dialog.getByLabel("Caption").fill("Second caption");
    rejectNext=true;
    await dialog.getByRole("button",{name:"Send 2 attachments"}).click();
    await dialog.getByRole("button",{name:"Retry remaining"}).waitFor();
    assert.deepEqual(uploads.map(x=>[x.name,x.caption]),[["first.png","First caption 👋"],["second.png","Second caption"]]);
    await dialog.getByRole("button",{name:"Retry remaining"}).click();
    await dialog.waitFor({state:"hidden"});
    assert.deepEqual(uploads.map(x=>x.name),["first.png","second.png","second.png"],"confirmed first item never retried");
    assert.equal(await composer.inputValue(),"Keep this draft");

    // No blind retry after a potentially committed request.
    await select([file("unknown.png")]);
    dialog=p.getByRole("dialog",{name:"Preview attachments"});
    loseNext=true;
    await dialog.getByRole("button",{name:"Send attachment",exact:true}).click();
    await dialog.getByText("Delivery could not be confirmed.",{exact:false}).waitFor();
    assert.ok(await dialog.getByRole("button",{name:"Send attachment",exact:true}).isDisabled());
    await dialog.getByRole("button",{name:"Cancel",exact:true}).click();
    assert.equal(uploads.filter(x=>x.name==="unknown.png").length,1);

    // Clipboard paths must use the same local preview.
    const beforePaste=mutations.length;
    await composer.evaluate((el,bytes)=>{
      const transfer=new DataTransfer();
      transfer.items.add(new File([new Uint8Array(bytes)],"pasted.png",{type:"image/png"}));
      el.dispatchEvent(new ClipboardEvent("paste",{clipboardData:transfer,bubbles:true,cancelable:true}));
    },[...brightPng]);
    dialog=p.getByRole("dialog",{name:"Preview attachments"});
    await dialog.waitFor();
    assert.equal(mutations.length,beforePaste);
    await dialog.getByRole("button",{name:"Cancel",exact:true}).click();
    assert.equal(mutations.length,beforePaste);

    await select([file("once.png")],"View once");
    dialog=p.getByRole("dialog",{name:"Preview view once media"});
    await dialog.waitFor();
    assert.equal(await dialog.getByLabel("Caption").count(),0);
    const beforeOnce=mutations.length;
    await dialog.getByRole("button",{name:"Send view once"}).click();
    await dialog.waitFor({state:"hidden"});
    assert.equal(mutations.length,beforeOnce+1,"view once sends no thumbnail");
    assert.deepEqual(uploads.at(-1),{name:"once.png",caption:"",once:true});
    console.log(`Attachment preview: ${viewport.width}×${viewport.height} ${mode} — cancel/paste, reorder/remove, captions, partial retry, unknown delivery, view once and draft focus`);
  } finally { await p.context().close(); }
}

async function dateDownloadChecks(viewport, mode) {
  const user={id:"100",name:"Fixture User",email:"fixture@example.invalid",avatar:""};
  const chat={id:"2",name:"Dates and downloads",lastMessage:"latest",timestamp:1700000000,unreadCount:0,encrypted:false};
  const now=new Date(), midnight=Date.UTC(now.getUTCFullYear(),now.getUTCMonth(),now.getUTCDate())/1000;
  const dayKey=(seconds)=>new Date(seconds*1000).toISOString().slice(0,10);
  const msgs=[];
  for(let day=2;day>=0;day--)for(let i=0;i<12;i++){
    const id=String(100+msgs.length);
    msgs.push({id,text:"Day "+day+" message "+i+" — scroll fixture ".repeat(3),timestamp:midnight-day*86400+3600+i*60,isOwn:i%2===0,status:"read"});
  }
  msgs.push({id:"200",text:"Attachment: photo.png",timestamp:midnight+5000,isOwn:true,status:"sent",
    attachment:{name:"photo.png",mime:"image/png",inline:true,size:brightPng.length,width:640,height:360,thumb:true}});
  let downloads=0, onceRequests=0;
  const p=await page(viewport,async(route,path)=>{
    const send=(body,status=200)=>route.fulfill({status,json:body});
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([chat]);
    if(path==="/chats/2/messages")return send(msgs);
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers")return send([]);
    if(path.endsWith("/view")){onceRequests++;return send({},500);}
    if(path.endsWith("/media")) {
      if(!new URL(route.request().url()).searchParams.has("thumb")) await new Promise(r=>setTimeout(r,900));
      return route.fulfill({status:200,contentType:"image/png",body:brightPng});
    }
    if(path.endsWith("/attachment")) {
      downloads++;
      if(downloads===1) await new Promise(r=>setTimeout(r,1600));
      else await new Promise(r=>setTimeout(r,500));
      return route.fulfill({status:200,contentType:"application/octet-stream",body:brightPng}).catch(()=>{});
    }
    return send({});
  },{timezoneId:"UTC",colorScheme:mode});
  try {
    await p.goto(new URL("/chat",base).href);
    await p.getByText(chat.name,{exact:true}).click();
    await p.locator('[data-chat-date-separator]').last().waitFor();
    assert.equal(await p.locator("[data-chat-date-separator]").count(),3);
    assert.equal(await p.locator(`[data-chat-date-separator="${dayKey(midnight)}"]`).innerText(),"Today");
    assert.equal(await p.locator(`[data-chat-date-separator="${dayKey(midnight-86400)}"]`).innerText(),"Yesterday");
    const goTo=async(id,expected)=>{
      await p.locator(`[data-message="${id}"]`).evaluate(el=>{
        const view=el.closest("[data-message-list]").parentElement;
        view.scrollTop+=el.getBoundingClientRect().top-view.getBoundingClientRect().top+5;
      });
      const pill=p.locator(`[data-floating-chat-date="${expected}"]`);
      await pill.waitFor();
      assert.ok(await pill.evaluate(el=>getComputedStyle(el).pointerEvents==="none"));
      await fits(pill,p);
    };
    await goTo("103",dayKey(midnight-2*86400));
    await goTo("115",dayKey(midnight-86400));
    await goTo("128",dayKey(midnight));
    await goTo("114",dayKey(midnight-86400));
    await p.locator("[data-floating-chat-date]").waitFor({state:"hidden",timeout:4000});
    // Full photo load gets a measured download phase; no broken full image.
    const photo=p.locator('[data-message="200"]').getByRole("button",{name:"Photo: photo.png"});
    await photo.scrollIntoViewIfNeeded();await photo.click();
    const viewer=p.getByRole("dialog",{name:"You"});
    await viewer.locator('[data-media-transfer="downloading"]').waitFor();
    await viewer.locator('img[alt="photo.png"]').waitFor();
    await viewer.locator('[data-media-load-state]').waitFor({state:"hidden"});
    // Explicit download progress is visible inside the modal and can be cancelled.
    const requested=p.waitForRequest(r=>new URL(r.url()).pathname.endsWith("/attachment"));
    await viewer.getByRole("button",{name:"Download",exact:true}).click();
    await requested;
    const progress=viewer.locator('[data-active-download="200"]');
    await progress.waitFor();
    assert.ok(await progress.getByRole("progressbar").count());
    await progress.getByRole("button",{name:"Cancel",exact:true}).click();
    await progress.waitFor({state:"hidden"});
    const saved=p.waitForEvent("download");
    await viewer.getByRole("button",{name:"Download",exact:true}).click();
    await progress.waitFor();
    assert.equal((await saved).suggestedFilename(),"photo.png");
    await progress.waitFor({state:"hidden"});
    assert.equal(downloads,2);
    assert.equal(onceRequests,0);
    console.log(`Dates/downloads: ${viewport.width}×${viewport.height} ${mode} — day intersections, fade, preview progress, cancel and save`);
  } finally {await p.context().close();}
}

// Exercise the actual React call screen and return handoff. Media/RTC and HTTP
// are isolated fixtures: this is lifecycle UI testing, not real audio quality.
async function callEndChecks(viewport, mode) {
  const user={id:"100",name:"Fixture User",email:"fixture@example.invalid",avatar:""};
  const chat={id:"2",name:"Call fixture contact",lastMessage:"Previous message",timestamp:1700000000,unreadCount:0,encrypted:false};
  let status="accepted", kinds=[];
  const call=()=>({id:"call-fixture",chatId:"2",caller:mode==="light"?"100":"101",callee:mode==="light"?"101":"100",
    callerName:mode==="light"?user.name:chat.name,calleeName:mode==="light"?chat.name:user.name,mode:"video",status});
  const p=await page(viewport,async(route,path)=>{
    const send=(body,code=200)=>route.fulfill({status:code,json:body});
    if(path==="/auth/get-session") return send(user);
    if(path==="/calls/call-fixture") return send({call:call(),signals:mode==="dark"?[{seq:1,kind:"offer",data:{type:"offer",sdp:"mock"}}]:[]});
    if(path==="/calls/call-fixture/signals") {
      const kind=route.request().postDataJSON()?.kind;kinds.push(kind);
      if(kind==="end"||kind==="decline")status="ended";
      return send(call());
    }
    if(path==="/ice-servers")return send([]);
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers")return send([]);
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/chats")return send([chat]);
    if(path==="/chats/2/messages")return send([{id:"101",text:"Previous message",timestamp:1700000000,isOwn:true,status:"read"}]);
    return send({});
  },{colorScheme:mode});
  await p.addInitScript(({delay})=>{
    const state=window.__callFixture={mediaRequests:0,stops:0,closed:0,resolvePermission:null};
    const media=()=>{
      const canvas=document.createElement("canvas");canvas.width=64;canvas.height=48;
      const stream=canvas.captureStream(1);
      for(const track of stream.getTracks()){
        const stop=track.stop.bind(track);track.stop=()=>{state.stops++;stop();};
      }
      return stream;
    };
    Object.defineProperty(navigator.mediaDevices,"getUserMedia",{configurable:true,value:()=>{
      state.mediaRequests++;
      if(delay)return new Promise(resolve=>{state.resolvePermission=()=>resolve(media());});
      return Promise.resolve(media());
    }});
    window.RTCPeerConnection=class{
      connectionState="new";signalingState="stable";iceGatheringState="new";
      addTrack(){}
      async createOffer(){return {type:"offer",sdp:"mock"};}
      async createAnswer(){return {type:"answer",sdp:"mock"};}
      async setLocalDescription(){this.connectionState="connected";this.onconnectionstatechange?.();}
      async setRemoteDescription(data){this.remoteDescription=data;}
      async addIceCandidate(){}
      close(){state.closed++;this.connectionState="closed";this.onconnectionstatechange?.();}
    };
  },{delay:mode==="dark"});
  try {
    await p.goto(new URL("/call?id=call-fixture",base).href);
    const screen=p.locator('[data-call-phase="running"]');
    if(mode==="light") await screen.getByRole("status").filter({hasText:"Connected"}).waitFor();
    else {
      await screen.getByRole("status").filter({hasText:/Waiting for microphone/}).waitFor();
      await wait(p,()=>!!window.__callFixture.resolvePermission);
    }
    status="ended";
    const terminal=p.locator('[data-call-phase="terminal"]');
    await terminal.getByRole("status").filter({hasText:"Call ended"}).waitFor();
    const back=terminal.getByRole("button",{name:"Return to chat"});
    await fits(back,p);await wait(p,()=>document.activeElement?.textContent?.includes("Return to chat"));await focusIs(back);
    if(mode==="dark") {
      // Permission resolves after remote termination: no peer may be created.
      await p.evaluate(()=>window.__callFixture.resolvePermission());
      await wait(p,()=>window.__callFixture.stops===1);
      await back.press("Enter");
    }
    // Desktop tests auto-return, mobile tests immediate accessible return.
    await p.waitForURL(url=>url.pathname==="/chat");
    await p.getByRole("button",{name:"Chat options"}).waitFor();
    await visibleMessageText(p,"Previous message");
    const counts=await p.evaluate(()=>({media:window.__callFixture.mediaRequests,stops:window.__callFixture.stops,closed:window.__callFixture.closed}));
    assert.deepEqual(counts,{media:1,stops:1,closed:mode==="light"?1:0});
    assert.equal(kinds.filter(k=>k==="end"||k==="decline").length,0);
    console.log(`Calls: ${viewport.width}×${viewport.height} ${mode} — remote end, media release, ${mode==="light"?"auto-return":"late permission, keyboard return"}, same conversation`);
  } finally {await p.context().close();}
}

async function outgoingChecks(viewport, mode) {
  const user={id:"100",name:"Local fixture",email:"test@example.invalid",avatar:""};
  const contact={id:"200",name:"Receipt fixture",avatar:""};
  const chat={id:"1",name:contact.name,avatar:"",lastMessage:"Original",timestamp:1700000000,unreadCount:0,encrypted:false};
  let rows=[{id:"10",text:"Original",timestamp:1700000000,isOwn:false,status:"read"},
    {id:"11",text:"Reply",timestamp:1700000100,isOwn:true,status:"sent",replyTo:{id:"10",text:"Original",sender:contact.name}}];
  const posts=[], releases=[];
  const p=await page(viewport,async(r,path)=>{
    const send=(body,status=200)=>r.fulfill({status,json:body}), method=r.request().method();
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([chat]);
    if(path==="/chats/1/devices")return send({encrypted:false,members:[{userId:user.id,me:true},{userId:contact.id,me:false}],devices:[]});
    if(path==="/chats/1/messages"&&method==="POST"){
      const body=r.request().postDataJSON();posts.push(body);
      const id=String(11+posts.length);
      await new Promise(resolve=>releases.push(resolve));
      rows.push({id,text:body.text,timestamp:1700000200,isOwn:true,status:"sent"});
      return send({id},201);
    }
    if(path==="/chats/1/messages")return send(rows);
    if(path==="/appearance")return send({theme:mode,accent:"violet",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode,hasTouch:true,isMobile:true});
  await p.addInitScript(()=>{
    // Simulate a proxy reporting OPEN but withholding all typed events.
    window.EventSource=class extends EventTarget {
      static OPEN=1; readyState=1;
      constructor(){super();queueMicrotask(()=>this.dispatchEvent(new Event("open")));}
      close(){this.readyState=2;}
    };
  });
  try {
    await p.goto(new URL("/chat",base).href);
    await p.locator('[data-sidebar="menu-button"]').filter({hasText:contact.name}).click();
    await visibleMessageText(p,"Original");
    await p.getByRole("button",{name:"Jump to replied message"}).tap();
    await p.waitForFunction(()=>document.querySelector('[data-message="10"]').getAnimations().length>0);
    const composer=p.getByRole("textbox",{name:"Message",exact:true});
    await composer.fill("First queued");
    await p.getByRole("button",{name:"Send message"}).tap();
    await p.locator('[data-outgoing="sending"]').getByText("First queued",{exact:true}).waitFor();
    await focusIs(composer);assert.equal(await composer.inputValue(),"");
    await composer.fill("Second queued");
    await p.getByRole("button",{name:"Send message"}).tap();
    await p.locator('[data-outgoing="sending"]').getByText("Second queued",{exact:true}).waitFor();
    await focusIs(composer);
    for(let i=0;i<100&&!releases.length;i++)await p.waitForTimeout(20);
    assert.equal(posts.length,1);releases.shift()();
    await visibleMessageText(p,"First queued");
    for(let i=0;i<100&&!releases.length;i++)await p.waitForTimeout(20);
    assert.equal(posts.length,2);releases.shift()();
    await visibleMessageText(p,"Second queued");
    await p.locator('[data-outgoing]').waitFor({state:"hidden"});
    rows=rows.map(m=>m.id==="12"?{...m,status:"read"}:m);
    rows.push({id:"14",text:"Disappearing timer changed",timestamp:1700000300,isOwn:false,status:"sent",system:"disappearing:86400"});
    await p.locator('[data-message="12"]').getByRole("img",{name:"read"}).waitFor();
    await p.getByText("Disappearing timer changed",{exact:true}).waitFor();
    await focusIs(composer);
    console.log(`Outgoing QA: ${viewport.width}×${viewport.height} ${mode} — pending rows, queue, focus, ID reconciliation, reply jump and buffered SSE fallback`);
  } finally {await p.context().close();}
}

async function outboxPeerDevice(userId, id="peer-device") {
  const gen=async name=>{
    const pair=await crypto.subtle.generateKey({name,namedCurve:"P-256"},true,name==="ECDH"?["deriveBits"]:["sign","verify"]);
    return Buffer.from(await crypto.subtle.exportKey("raw",pair.publicKey)).toString("base64url");
  };
  return {id,userId,enc:await gen("ECDH"),sig:await gen("ECDSA")};
}

// Ticks change from the event alone, and a message goes out without asking for the devices first.
async function tickChecks(viewport, mode) {
  const user={id:"ticks-a",name:"Local fixture",email:"test@example.invalid",avatar:""}, peer={id:"ticks-b",name:"Receipt fixture"};
  const peerDevice=await outboxPeerDevice(peer.id), another=await outboxPeerDevice(peer.id,"another-device");
  const rows=[{id:"9",text:"Older",timestamp:1700000000,isOwn:true,status:"delivered"},{id:"11",text:"Newest",timestamp:1700000100,isOwn:true,status:"sent"}];
  const log=[];let own,changed=false;
  const p=await page(viewport,async(r,path)=>{
    const send=(body,status=200)=>r.fulfill({status,json:body}), method=r.request().method();
    log.push(method+" "+path);
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([{id:"t",name:peer.name,avatar:"",lastMessage:"Newest",timestamp:1700000000,unreadCount:0,encrypted:true}]);
    if(path==="/devices"&&method==="POST"){own={...r.request().postDataJSON(),id:"own-device",userId:user.id};return send({id:own.id},201);}
    if(path==="/chats/t/devices")return send({encrypted:true,checksDevices:true,members:[{userId:user.id,name:user.name,me:true},{userId:peer.id,name:peer.name,me:false}],devices:[...(own?[own]:[]),peerDevice,...(changed?[another]:[])]});
    if(path==="/chats/t/messages"&&method==="POST"){
      const body=r.request().postDataJSON();log.push({all:body.allDevices,keys:body.e2ee.k.length,text:"text" in body});
      if(changed&&body.e2ee.k.length<3)return send({code:"DEVICES_CHANGED"},409);
      const id=String(Number(rows.at(-1).id)+1);rows.push({id,text:"",e2ee:body.e2ee,timestamp:1700000200,isOwn:true,status:"sent"});return send({id},201);
    }
    if(path==="/chats/t/messages")return send(rows);
    if(path==="/sync/messages"){
      const after=Number(new URL(r.request().url()).searchParams.get("after"));
      return send({messages:rows.filter(m=>Number(m.id)>after).map(m=>({...m,chat:"t"})),next:rows.at(-1).id,remaining:0,done:true});
    }
    if(path==="/outbox/capability")return send({enabled:false,version:1});
    if(path==="/appearance")return send({theme:mode,accent:"violet",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode});
  await p.addInitScript(()=>{
    window.EventSource=class extends EventTarget {
      static OPEN=1; readyState=1;
      constructor(url){super();if(url.includes("v=2&ticks=1"))window.ticks=this;queueMicrotask(()=>this.dispatchEvent(new Event("open")));}
      close(){this.readyState=2;}
    };
  });
  const tick=(id,name)=>p.locator(`[data-message="${id}"] [data-receipt="${name}"]`).first().waitFor({state:"attached",timeout:4000});
  const receipt=(delivered,read)=>p.evaluate(data=>window.ticks.dispatchEvent(new MessageEvent("receipt",{data:JSON.stringify(data)})),{chat:"t",delivered,read});
  const quiet=async()=>{ // right after a look at the server, so the next one is seconds away
    const n=log.filter(x=>x==="GET /chats/t/messages").length;
    for(let i=0;i<120&&log.filter(x=>x==="GET /chats/t/messages").length===n;i++)await p.waitForTimeout(50);
    await p.waitForTimeout(400);log.length=0;
  };
  try {
    await p.goto(new URL("/chat",base).href);
    await p.getByText(peer.name,{exact:true}).click();
    await tick("9","delivered");await tick("11","sent");
    await p.getByRole("button",{name:"Not now",exact:true}).click(); // the notification question
    await p.waitForFunction(()=>!!localStorage.getItem("bliss-devices:ticks-a:t"));
    await quiet();
    await receipt("11","9");await tick("9","read");await tick("11","delivered");
    assert.deepEqual(log.filter(x=>!x.endsWith("/typing")),[],"nothing is asked for a tick");
    rows[0].status="read";rows[1].status="delivered";

    const composer=p.locator("[data-bliss-composer]");
    const say=async text=>{await composer.fill(text);log.length=0;await composer.press("Enter");await visibleMessageText(p,text);await p.locator("[data-outgoing]").waitFor({state:"hidden"});};
    const sent=()=>log.filter(x=>typeof x==="object"||x==="GET /chats/t/devices"||x==="POST /chats/t/messages");
    await say("One request");
    assert.deepEqual(sent().slice(0,2),["POST /chats/t/messages",{all:true,keys:2,text:false}]);
    changed=true;p.once("dialog",d=>d.accept());
    await say("After a new phone");
    assert.deepEqual(sent().slice(0,5),["POST /chats/t/messages",{all:true,keys:2,text:false},"GET /chats/t/devices","POST /chats/t/messages",{all:undefined,keys:3,text:false}]);
    console.log(`Ticks QA: ${viewport.width}×${viewport.height} ${mode} — ticks from the event alone, one request to send, a new device is asked about`);
  } finally {await p.context().close();}
}

async function quickSwitcherChecks(viewport, mode, touch=false) {
  const chats=[
    {id:"2",name:"Alex Miller",lastMessage:"Private preview phrase",timestamp:1700000000,unreadCount:0,avatar:"",encrypted:false},
    {id:"3",name:"Joana Silva",lastMessage:"Hello",timestamp:1700000000,unreadCount:0,avatar:"",encrypted:false,pinned:true},
    {id:"4",name:"José Pereira",lastMessage:"Archived history",timestamp:1700000000,unreadCount:0,avatar:"",encrypted:false,archived:true},
  ];
  const writes=[];
  const p=await page(viewport,async(route,path)=>{
    const send=(body,status=200)=>route.fulfill({status,json:body});
    if(path==="/auth/get-session")return send({id:"quick-switcher-fixture",name:"Fixture User",email:"fixture@example.invalid",avatar:""});
    if(path==="/chats")return send(chats);
    if(/^\/chats\/[234]\/messages$/.test(path)&&route.request().method()==="GET")return send([{id:"10",text:"History for "+path,timestamp:1700000000,isOwn:true,status:"read"}]);
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    if(!["GET","HEAD"].includes(route.request().method()) && !path.startsWith("/e2ee/") && !path.endsWith("/typing") && !path.endsWith("/read") && !path.endsWith("/delivered")) writes.push([route.request().method(),path]);
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode,hasTouch:touch,isMobile:touch});
  const dialog=p.getByRole("dialog",{name:"Switch conversation"});
  const search=dialog.getByRole("combobox",{name:"Find a conversation"});
  const option=name=>dialog.getByRole("option",{name});
  const composer=p.locator("[data-bliss-composer]");
  const sidebarTrigger=p.getByRole("button",{name:"Switch conversation",exact:true});
  const openMenu=async()=>{await menu(p).click();await item(p,"Switch conversation").click();await dialog.waitFor();};
  try {
    await p.goto(new URL("/chat",base).href);
    await sidebarTrigger.waitFor();
    if(mode==="dark")await wait(p,()=>document.documentElement.classList.contains("dark"));
    await sidebarTrigger.click();await dialog.waitFor();await search.fill("private preview phrase");
    await dialog.getByText("No matching conversations",{exact:true}).waitFor();
    assert.equal(await dialog.getByRole("option").count(),0);
    await search.fill("jose");
    await option(/José Pereira.*Archived/).waitFor();
    await fits(dialog,p);await measure(dialog.getByText("José Pereira",{exact:true}));
    await p.keyboard.press("Escape");await dialog.waitFor({state:"hidden"});await focusIs(sidebarTrigger);
    await p.getByText("Alex Miller",{exact:true}).click();
    await composer.fill("Draft for Alex");await composer.focus();
    if(touch)await openMenu();else{await p.keyboard.press("Control+k");await dialog.waitFor();}
    await search.fill("jo");await option(/Joana Silva/).waitFor();await option(/José Pereira/).waitFor();
    assert.equal(await option(/Joana Silva/).getAttribute("aria-selected"),"true");
    await p.keyboard.press("ArrowDown");
    assert.equal(await option(/José Pereira/).getAttribute("aria-selected"),"true");
    await p.keyboard.press("ArrowUp");await p.keyboard.press("Enter");
    await dialog.waitFor({state:"hidden"});await composer.waitFor();
    assert.equal(await composer.inputValue(),"");
    await composer.fill("Draft for Joana");
    await openMenu();await search.fill("Alex");await option(/Alex Miller/).click();
    await dialog.waitFor({state:"hidden"});await composer.waitFor();assert.equal(await composer.inputValue(),"Draft for Alex");
    if(!touch){
      await composer.focus();await p.keyboard.press("Meta+k");await dialog.waitFor();
      await p.keyboard.press("Escape");await dialog.waitFor({state:"hidden"});await focusIs(composer);
    }
    await menu(p).click();await item(p,"Clear chat").click();await clear(p).waitFor();
    await p.keyboard.press("Control+k");assert.equal(await dialog.count(),0);
    await clear(p).getByRole("button",{name:"Cancel",exact:true}).click();
    await clear(p).waitFor({state:"hidden"});assert.equal(await composer.inputValue(),"Draft for Alex");
    await openMenu();await search.fill("Jose");await option(/José Pereira/).click();
    await dialog.waitFor({state:"hidden"});await composer.waitFor();
    await openMenu();await search.fill("Jose");await option(/José Pereira.*Archived/).waitFor();
    await dialog.getByRole("button",{name:"Close",exact:true}).click();await dialog.waitFor({state:"hidden"});
    await openMenu();await search.fill("Joana");await option(/Joana Silva/).click();await dialog.waitFor({state:"hidden"});await composer.waitFor();
    assert.equal(await composer.inputValue(),"Draft for Joana");
    assert.deepEqual(writes,[],"switching does not send, change archive preferences or confirm a destructive action");
    console.log(`Quick chat switcher: ${viewport.width}×${viewport.height} ${mode} — identity-only search, archived result, keyboard/menu, cancel, confirmation guard, draft isolation`);
  } finally {await p.context().close();}
}

async function requestedPolishChecks(viewport, mode, touch=false) {
  const user={id:"qa-polish",name:"Fixture Account",email:"fixture@example.invalid",avatar:"data:image/png;base64,"+brightPng.toString("base64"),about:"",phone:"",location:""};
  const contact={id:"2",name:"Polish contact",avatar:"",email:"contact@example.invalid",about:"Fixture",blocked:false,commonGroups:[]};
  const chat={id:"2",name:contact.name,avatar:"",lastMessage:"Emoji",timestamp:1700000000,unreadCount:0,encrypted:false};
  const peerStatus={author:"peer",name:"Polish contact",chat:"2",created:Date.now()/1000-1,own:false,envelope:{}};
  let posts=0;
  const p=await page(viewport,async(route,path)=>{
    const send=(body,status=200)=>route.fulfill({status,json:body});
    if(route.request().method()!=="GET"){if(path==="/updates" || path==="/profile" || path.endsWith("/messages"))posts++;return send({},503);}
    if(path==="/auth/get-session"||path==="/profile")return send(user);
    if(path==="/chats")return send([chat]);
    if(path==="/chats/2/messages")return send([{id:"1",text:"🫢",timestamp:1700000000,isOwn:false,status:"read"}]);
    if(path==="/chats/2/profile")return send(contact);
    if(path==="/updates")return send([peerStatus,{...peerStatus,author:user.id,own:true}]);
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode,hasTouch:touch,isMobile:touch});
  try {
    await p.goto(new URL("/chat",base).href);
    const profile=p.getByRole("button",{name:"Profile",exact:true});
    await profile.locator("img").waitFor();
    await p.getByRole("button",{name:"Settings",exact:true}).waitFor();
    assert.equal(await p.getByRole("button",{name:/^Theme:/}).count(),0);
    const fab=p.getByRole("button",{name:"New conversation",exact:true});await fits(fab,p);
    assert.ok(await fab.evaluate(el=>el.hasAttribute("data-new-conversation-fab")));
    await p.locator("[data-status-indicator]").filter({hasText:"1 active"}).waitFor();
    await p.getByText(chat.name,{exact:true}).click();
    const body=p.locator("[data-message-body]").filter({hasText:"🫢"});
    await body.locator("[data-emoji-glyph]").waitFor();
    assert.match(await body.locator("[data-emoji-glyph]").evaluate(e=>getComputedStyle(e).backgroundImage),/modern-/);
    await p.getByRole("button",{name:"Tap for info",exact:true}).click();
    const info=p.getByRole("dialog",{name:"Contact info"});
    await info.getByRole("heading",{name:contact.name,exact:true}).waitFor();
    await p.keyboard.press("Escape");await info.waitFor({state:"hidden"});
    const composer=p.locator("[data-bliss-composer]");
    await composer.focus();
    assert.equal(await composer.evaluate(e=>getComputedStyle(e).borderTopWidth),"0px");
    if(touch) {
      // Simulate the browser's overlay-keyboard visualViewport without live devices.
      await p.evaluate(()=>{
        Object.defineProperty(window.visualViewport,"height",{configurable:true,value:innerHeight-250});
        window.visualViewport.dispatchEvent(new Event("resize"));
      });
      await p.locator('[data-keyboard-open="true"]').waitFor();
      const box=await p.locator("[data-chat-composer]").boundingBox();
      assert.ok(box && box.y+box.height<=viewport.height-249 && box.y+box.height>=viewport.height-255);
      await focusIs(composer);
      await p.evaluate(()=>{delete window.visualViewport.height;window.visualViewport.dispatchEvent(new Event("resize"));});
      await p.locator("[data-keyboard-open]").waitFor({state:"hidden"});
    }
    await p.getByRole("button",{name:"Choose emoji"}).click();
    const picker=p.getByRole("dialog",{name:"Emoji picker"});
    await picker.waitFor();
    await picker.getByRole("textbox",{name:"Search emoji"}).fill("🫢");
    const tile=picker.getByRole("button",{name:/Insert face with open eyes and hand over mouth/});
    await tile.locator("[data-emoji-glyph]").waitFor();
    await tile.click();
    assert.equal(await composer.inputValue(),"🫢");
    await focusIs(composer);assert.ok(await picker.isVisible());
    assert.equal(posts,0,"polish navigation and emoji insertion must not write");
  }finally{await p.context().close();}
}

async function emojiHistoryChecks(viewport, mode, touch=false) {
  let account="emoji-history-a";
  let sends=0;
  const chats=[
    {id:"2",name:"Emoji history fixture",lastMessage:"Hello",timestamp:1700000000,avatar:"",unreadCount:0,encrypted:false},
    {id:"3",name:"Other emoji fixture",lastMessage:"Hi",timestamp:1700000000,avatar:"",unreadCount:0,encrypted:false},
  ];
  const p=await page(viewport,async(route,path)=>{
    const send=(body,status=200)=>route.fulfill({status,json:body});
    if(path==="/auth/get-session")return send({id:account,name:"Fixture User",email:account+"@example.invalid",avatar:""});
    if(path==="/chats")return send(chats);
    if(/^\/chats\/[23]\/messages$/.test(path)){
      if(route.request().method()==="POST"){sends++;return send({},500);}
      return send([{id:"1",text:"Hello",timestamp:1700000000,isOwn:false,status:"read"}]);
    }
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode,hasTouch:touch,isMobile:touch});
  const picker=p.getByRole("dialog",{name:"Emoji picker"});
  const trigger=p.getByRole("button",{name:"Choose emoji"});
  const composer=p.getByRole("textbox",{name:"Message",exact:true});
  const search=picker.getByRole("textbox",{name:"Search emoji"});
  const browse=picker.getByRole("combobox",{name:"Emoji collection or category"});
  const edit=picker.getByRole("button",{name:"Edit emoji favourites",exact:true});
  const done=picker.getByRole("button",{name:"Done editing emoji favourites",exact:true});
  const open=async(name=chats[0].name)=>{
    await p.goto(new URL("/chat",base).href);
    await p.getByText(name,{exact:true}).click();
    if(mode==="dark")await wait(p,()=>document.documentElement.classList.contains("dark"));
    await composer.waitFor();
    await trigger.click();await picker.waitFor();await fits(picker,p);
  };
  const labels=async()=>picker.locator('button[aria-label^="Insert "]').evaluateAll(els=>els.map(e=>e.getAttribute("aria-label")));
  try{
    await open();
    assert.match(await browse.inputValue(),/^category:/);
    await composer.fill("ab");await composer.evaluate(e=>e.setSelectionRange(1,1));
    await search.fill("heart red");
    const heart=picker.getByRole("button",{name:"Insert red heart ❤️",exact:true});
    await heart.click();
    assert.equal(await composer.inputValue(),"a❤️b");await focusIs(composer);assert.ok(await picker.isVisible());
    await browse.selectOption("recent");
    assert.deepEqual(await labels(),["Insert red heart ❤️"]);
    await edit.click();
    const add=picker.getByRole("button",{name:"Add red heart ❤️ to favourites"});
    await add.focus();await p.keyboard.press("Enter");
    assert.equal(await composer.inputValue(),"a❤️b");
    assert.equal(await picker.getByRole("button",{name:"Remove red heart ❤️ from favourites"}).getAttribute("aria-pressed"),"true");
    await search.fill("👍🏼");
    const addNative=picker.getByRole("button",{name:"Add thumbs up: medium-light skin tone 👍🏼 to favourites"});
    assert.equal(await addNative.locator("[data-emoji-glyph]").count(),1,"expanded pack supplies a local modern glyph");
    await addNative.click();
    await done.click();await browse.selectOption("favourites");
    assert.deepEqual(await labels(),["Insert thumbs up: medium-light skin tone 👍🏼","Insert red heart ❤️"]);
    const pack=picker.getByRole("combobox",{name:"Emoji pack"});
    await pack.selectOption("noto");
    assert.equal(await heart.locator("[data-emoji-pack=noto]").count(),1);
    await pack.selectOption("system");
    assert.equal(await heart.locator("[data-emoji-glyph]").count(),0);
    await pack.selectOption("twemoji");
    const nativeTile=picker.getByRole("button",{name:"Insert thumbs up: medium-light skin tone 👍🏼",exact:true});
    await nativeTile.focus();await p.keyboard.press("ArrowRight");await focusIs(heart);
    await p.keyboard.press("ArrowLeft");await focusIs(nativeTile);
    await p.keyboard.press("Enter");
    assert.equal(await composer.inputValue(),"a❤️👍🏼b");await focusIs(composer);
    await heart.click();assert.equal(await composer.inputValue(),"a❤️👍🏼❤️b");await focusIs(composer);
    await browse.selectOption("recent");assert.deepEqual(await labels(),["Insert red heart ❤️","Insert thumbs up: medium-light skin tone 👍🏼"]);
    await picker.getByRole("button",{name:"Clear recent",exact:true}).click();
    await picker.getByText("No recent emojis yet.").waitFor();await focusIs(browse);
    await browse.selectOption("favourites");
    assert.deepEqual(await labels(),["Insert thumbs up: medium-light skin tone 👍🏼","Insert red heart ❤️"]);
    await picker.getByRole("button",{name:"Close emoji picker"}).click();
    await picker.waitFor({state:"hidden"});await focusIs(composer);
    assert.equal(await composer.inputValue(),"a❤️👍🏼❤️b");
    // A second conversation shares only this account's emoji preferences.
    if(viewport.width<768)await p.getByRole("button",{name:"Back to conversations"}).click();
    await p.getByText(chats[1].name,{exact:true}).click();
    await trigger.click();await picker.waitFor();
    assert.equal(await browse.inputValue(),"favourites");
    assert.deepEqual(await labels(),["Insert thumbs up: medium-light skin tone 👍🏼","Insert red heart ❤️"]);
    assert.equal(await composer.inputValue(),"");
    // Reload retains favourites, clearing recents does not alter them.
    await open(chats[1].name);assert.deepEqual(await labels(),["Insert thumbs up: medium-light skin tone 👍🏼","Insert red heart ❤️"]);
    await edit.click();
    const remove=picker.getByRole("button",{name:"Remove thumbs up: medium-light skin tone 👍🏼 from favourites"});
    await remove.focus();await p.keyboard.press("Enter");await focusIs(done);
    await done.click();assert.deepEqual(await labels(),["Insert red heart ❤️"]);
    await browse.selectOption("recent");await picker.getByText("No recent emojis yet.").waitFor();
    account="emoji-history-b";
    await open();
    assert.match(await browse.inputValue(),/^category:/);
    await browse.selectOption("favourites");await picker.getByText("No favourite emojis yet.").waitFor();
    await browse.selectOption("recent");await picker.getByText("No recent emojis yet.").waitFor();
    account="emoji-history-a";
    await open();assert.deepEqual(await labels(),["Insert red heart ❤️"]);
    assert.equal(sends,0,"emoji preference and insertion actions must not send any message");
    if(screenshotDir)await shot(p,`emoji-history-${viewport.width}-${mode}`);
  }finally{await p.context().close();}
}

async function quickReactionChecks(viewport, mode, touch) {
  const user={id:"quick-reaction-fixture",name:"Fixture User",email:"quick@example.invalid",avatar:""};
  const chat={id:"2",name:"Quick reaction fixture",lastMessage:"Latest",timestamp:1700000000,unreadCount:0,encrypted:false};
  const msg=(id,text,extra={})=>({id:String(id),text,timestamp:1700000000+id*120,isOwn:id%2===0,status:"read",...extra});
  const messages=[msg(1,"Double tap this message"),msg(2,"Other message"),msg(3,"See https://example.invalid/link"),
    msg(4,"", {attachment:{name:"photo.png",mime:"image/png",inline:true,size:brightPng.length,width:640,height:360}}),
    msg(5,"", {attachment:{name:"private.png",mime:"image/png",viewOnce:true,inline:true,size:100}}),
    msg(6,"Deleted",{deleted:true}),msg(7,"Unreadable",{e2eeError:true}),msg(8,"Missed call",{system:"call:missed"}),msg(9,"Latest message")];
  const writes=[];
  let fail=false, hold=false, release;
  const p=await page(viewport,async(route,path)=>{
    const send=(body,status=200)=>route.fulfill({status,json:body});
    if(path==="/auth/get-session")return send(user);
    if(path==="/profile")return send({...user,about:"",location:"",phone:""});
    if(path==="/privacy")return send({showPresence:true});
    if(path==="/privacy/read-receipts")return send({enabled:true});
    if(path==="/chats")return send([chat]);
    if(path==="/chats/2/messages")return send(messages);
    const match=path.match(/^\/chats\/2\/messages\/(\d+)\/reaction$/);
    if(match&&route.request().method()==="PUT"){
      const emoji=route.request().postDataJSON().emoji;writes.push({id:match[1],emoji});
      if(hold)await new Promise(resolve=>{release=resolve;});
      if(fail)return send({},503);
      const m=messages.find(x=>x.id===match[1]);
      m.reactions=emoji?[{emoji,count:1,mine:true,users:["You"]}]:[];
      return send({emoji});
    }
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    if(path.endsWith("/media"))return route.fulfill({status:200,contentType:"image/png",body:brightPng});
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode,hasTouch:touch,isMobile:touch});
  const row=id=>p.locator(`[data-message="${id}"]`);
  const bubble=id=>row(id).locator("[data-reply-bubble]");
  const waitWrites=async n=>{for(let i=0;i<100&&writes.length<n;i++)await p.waitForTimeout(30);assert.equal(writes.length,n);};
  const settings=async()=>{
    await p.goto(new URL("/settings",base).href);
    await p.getByRole("button",{name:/^Reactions Double-tap/}).click();
    return p.getByRole("dialog",{name:"Reactions",exact:true});
  };
  const openChat=async()=>{
    await p.goto(new URL("/chat",base).href);await p.getByText(chat.name,{exact:true}).click();
    await row(9).waitFor();
  };
  try {
    let dialog=await settings();
    assert.equal(await dialog.getByRole("switch",{name:"Double-tap reactions"}).getAttribute("aria-checked"),"true");
    await dialog.getByRole("radio",{name:/^🔥/}).focus();await p.keyboard.press("Space");
    assert.ok(await dialog.getByRole("radio",{name:/^🔥/}).isChecked());
    await openChat();
    assert.equal(await bubble(1).getAttribute("data-quick-reaction-message"),"1");
    for(const id of [4,5,6,7,8]) assert.equal(await row(id).locator("[data-quick-reaction-message]").count(),0);
    const tap=async id=>{
      const b=await bubble(id).boundingBox();assert.ok(b);await p.touchscreen.tap(b.x+b.width/2,b.y+b.height/2);
    };
    const double=async id=>{await bubble(id).scrollIntoViewIfNeeded();await p.waitForTimeout(80);await tap(id);await p.waitForTimeout(60);await tap(id);};
    const keyboard=async (id,emoji,remove=false)=>{
      const button=row(id).getByRole("button",{name:"React",exact:true});await button.focus();await p.keyboard.press("Enter");
      const picker=p.getByRole("dialog",{name:"Choose reaction"});await picker.waitFor();
      const favorite=picker.getByRole("button",{name:remove?`Remove ${emoji}`:`React with ${emoji}`});
      assert.equal(await favorite.getAttribute("title"),"Favourite reaction");
      assert.equal(await picker.getByRole("button").first().getAttribute("aria-label"),remove?`Remove ${emoji}`:`React with ${emoji}`);
      await favorite.focus();await p.keyboard.press("Enter");await picker.waitFor({state:"hidden"});
    };
    if(touch){
      await bubble(1).scrollIntoViewIfNeeded();await p.waitForTimeout(80);await tap(1);await p.waitForTimeout(380);assert.equal(writes.length,0);
      hold=true;
      await double(1);await waitWrites(1);assert.deepEqual(writes[0],{id:"1",emoji:"🔥"});
      await row(1).getByRole("button",{name:/🔥 1: You/}).waitFor();
      // A pending request must not launch a second gesture-driven mutation.
      await double(1);await p.waitForTimeout(400);assert.equal(writes.length,1);
      hold=false;release();release=undefined;await p.waitForTimeout(150);
      await double(1);await waitWrites(2);assert.equal(writes[1].emoji,"");
      await row(1).getByRole("button",{name:/🔥 1: You/}).waitFor({state:"hidden"});
      // No accidental reaction when touching different rows.
      await bubble(1).scrollIntoViewIfNeeded();await bubble(2).scrollIntoViewIfNeeded();await p.waitForTimeout(80);
      await tap(1);await tap(2);await p.waitForTimeout(350);assert.equal(writes.length,2);
      fail=true;await double(1);await waitWrites(3);await p.getByText("Reaction not sent",{exact:true}).waitFor();
      await row(1).getByRole("button",{name:/🔥 1: You/}).waitFor({state:"hidden"});fail=false;
    } else {
      // Desktop double-click must retain word selection rather than send.
      await bubble(1).locator("[data-message-content]").dblclick();await p.waitForTimeout(350);assert.equal(writes.length,0);
      await p.evaluate(()=>window.getSelection()?.removeAllRanges());
    }
    const count=writes.length;await keyboard(2,"🔥");await waitWrites(count+1);
    await row(2).getByRole("button",{name:/🔥 1: You/}).waitFor();
    await keyboard(2,"🔥",true);await waitWrites(count+2);
    dialog=await settings();
    assert.ok(await dialog.getByRole("radio",{name:/^🔥/}).isChecked());
    await dialog.getByRole("switch",{name:"Double-tap reactions"}).click();
    await openChat();
    assert.equal(await p.locator("[data-quick-reaction-message]").count(),0);
    if(touch){await double(1);await p.waitForTimeout(350);assert.equal(writes.length,count+2);}
    // Explicit picker remains available even if the gesture is off.
    await keyboard(2,"🔥");await waitWrites(count+3);
  }finally{release?.();await p.context().close();}
}

async function statusMediaChecks(viewport, mode, video) {
  const user={id:"status-a",name:"Status owner",email:"status@example.invalid"};
  const peer={id:"status-b",name:"Status contact"};
  const gen=async name=>{
    const pair=await crypto.subtle.generateKey({name,namedCurve:"P-256"},true,name==="ECDH"?["deriveBits"]:["sign","verify"]);
    return Buffer.from(await crypto.subtle.exportKey("raw",pair.publicKey)).toString("base64url");
  };
  const peerDevice={id:"status-peer-device",userId:peer.id,enc:await gen("ECDH"),sig:await gen("ECDSA")};
  const chat={id:"status-direct",name:peer.name,avatar:"",lastMessage:"Fixture",timestamp:1700000000,unreadCount:0,encrypted:true};
  const id="ab".repeat(16);
  let own,rows=[],cipher,downloads=0;
  const writes=[];
  const p=await page(viewport,async(route,path)=>{
    const method=route.request().method();
    const send=(json,status=200)=>route.fulfill({status,json});
    if(path==="/auth/get-session"||path==="/profile")return send(user);
    if(path==="/chats")return send([chat]);
    if(path==="/devices"&&method==="POST"){own={...route.request().postDataJSON(),id:"status-own-device",userId:user.id};return send({id:own.id},201);}
    if(path==="/chats/status-direct/devices")return send({encrypted:true,members:[{userId:user.id,name:user.name,me:true},{userId:peer.id,name:peer.name,me:false}],devices:[...(own?[own]:[]),peerDevice]});
    if(path==="/updates/blob"&&method==="POST"){
      writes.push("upload");cipher=route.request().postDataBuffer();
      assert.ok(cipher?.length>0);assert.notDeepEqual(cipher,video?fixtureVideo:brightPng);
      return send({id},201);
    }
    if(path==="/updates"&&method==="POST"){
      writes.push("publish");const data=route.request().postDataJSON();
      assert.equal(data.media,id);assert.equal(data.entries.length,1);assert.equal(data.entries[0].chat,chat.id);
      assert.ok(data.entries[0].envelope.ct);assert.ok(!JSON.stringify(data).includes("Fixture caption"));
      rows=[{author:user.id,name:user.name,chat:chat.id,envelope:data.entries[0].envelope,media:id,created:Math.floor(Date.now()/1000),own:true}];
      return send(true,201);
    }
    if(path==="/updates"&&method==="DELETE"){writes.push("delete");rows=[];return send(true);}
    if(path==="/updates")return send(rows);
    if(path==="/updates/media/"+id){downloads++;return route.fulfill({status:200,contentType:"application/octet-stream",body:cipher});}
    if(path==="/appearance")return send({theme:mode,accent:"violet",fontSize:"medium",wallpaper:{kind:"none",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status"||path==="/reminders")return send([]);
    return send({},404);
  },{colorScheme:mode});
  try {
    await p.goto(new URL("/chat",base).href);
    await p.getByRole("button",{name:/Status updates/}).click();
    const dialog=p.getByRole("dialog",{name:"Status updates",exact:true});
    await dialog.waitFor();
    await dialog.locator('input[type="file"]').setInputFiles({name:video?"fixture.webm":"fixture.png",mimeType:video?"video/webm":"image/png",buffer:video?fixtureVideo:brightPng});
    await dialog.getByLabel("Caption (optional)").fill("Fixture caption");
    assert.deepEqual(writes,[]);
    assert.equal(await dialog.getByRole("button",{name:"Share status",exact:true}).isEnabled(),false);
    await dialog.getByRole("checkbox",{name:peer.name}).check();
    await dialog.getByRole("button",{name:"Share status",exact:true}).click();
    const view=dialog.getByRole("button",{name:/View My status's (photo|video) status/});
    await view.waitFor();
    assert.deepEqual(writes,["upload","publish"]);assert.equal(downloads,0);
    await view.click();
    const viewer=p.getByRole("dialog",{name:"My status",exact:true});
    await viewer.waitFor();
    await viewer.getByText("Fixture caption",{exact:true}).waitFor();
    if(video)await viewer.locator("video[src]").waitFor();
    else await viewer.locator("img").evaluate(img=>img.decode());
    assert.equal(downloads,1);
    await fits(viewer,p);
    await p.keyboard.press("Escape");await viewer.waitFor({state:"hidden"});
    await dialog.getByRole("button",{name:"Delete status",exact:true}).click();
    await dialog.getByText("No active updates.",{exact:true}).waitFor();
    assert.deepEqual(writes,["upload","publish","delete"]);
    await p.keyboard.press("Escape");
  } finally {await p.context().close();}
}

async function selfChatChecks(viewport, mode) {
  const user={id:"notes-owner",name:"Notes fixture",email:"notes@example.invalid"};
  const self={id:"self-notes-fixture",name:user.name,self:true,group:false,encrypted:true,lastMessage:"",timestamp:0,unreadCount:0};
  let created=false, opens=0;
  const unsupported=[];
  const p=await page(viewport, async(route,path)=>{
    const method=route.request().method();
    const send=(body,status=200)=>route.fulfill({status,contentType:"application/json",body:JSON.stringify(body)});
    if(path==="/auth/get-session" || path==="/profile")return send(user);
    if(path==="/chats/self" && method==="POST"){created=true;opens++;return send({id:self.id});}
    if(path==="/chats")return send(created?[self]:[]);
    if(path==="/chats/"+self.id+"/messages")return send([]);
    if(path==="/chats/"+self.id+"/devices")return send({self:true,encrypted:true,members:[{userId:user.id,name:user.name,me:true}],devices:[]});
    if(path==="/appearance")return send({theme:mode,accent:mode==="dark"?"rose":"blue",fontSize:"medium",wallpaper:{kind:"none",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status"||path==="/reminders")return send([]);
    if(path.startsWith("/chats/"+self.id+"/"))unsupported.push(path);
    return send({},404);
  },{colorScheme:mode});
  try {
    await p.goto(new URL("/chat",base).href);
    const fab=p.getByRole("button",{name:"New conversation",exact:true});
    await p.waitForFunction(mode=>document.documentElement.dataset.accent===(mode==="dark"?"rose":"blue"),mode);
    const colors=await fab.evaluate(el=>({bg:getComputedStyle(el).backgroundColor,fg:getComputedStyle(el).color}));
    if(mode==="light")assert.equal(colors.bg,"rgb(21, 24, 26)");
    assert.equal(await fab.evaluate(el=>getComputedStyle(el).getPropertyValue("--bliss-deep").trim()),mode==="dark"?"#cc587b":"#3a86c2");
    // Dark paints a gradient; its darker end is the harder one to read. An icon needs 3:1.
    assert.ok(contrast(mode==="dark"?"rgb(204, 88, 123)":colors.bg,colors.fg)>=3);
    await fab.click();
    const entry=p.getByRole("button",{name:/Message yourself/});
    await entry.focus();await p.keyboard.press("Enter");
    await p.getByText("Your private space",{exact:true}).waitFor();
    const header=p.getByRole("group",{name:"Conversation with "+user.name});
    await header.locator("[data-self-chat-badge]").waitFor();
    assert.equal(await header.locator("[data-self-chat-badge]").textContent(),"You");
    assert.equal(opens,1);
    assert.equal(await p.getByRole("button",{name:"Audio call",exact:true}).count(),0);
    assert.equal(await p.getByRole("button",{name:"Video call",exact:true}).count(),0);
    await menu(p).click();
    await p.getByRole("menuitem",{name:"Archive chat",exact:true}).waitFor();
    assert.equal(await p.getByRole("menuitem",{name:/Block Notes fixture|Mute notifications|Scheduled messages/}).count(),0);
    await p.keyboard.press("Escape");
    await p.getByRole("button",{name:"Attach file",exact:true}).click();
    await p.getByRole("button",{name:"Photos & Videos",exact:true}).waitFor();
    assert.equal(await p.getByRole("button",{name:"View once",exact:true}).count(),0);
    assert.equal(unsupported.filter(path=>/presence|typing|calls/.test(path)).length,0);
    await shot(p,"self-chat-"+mode+"-"+viewport.width);
  } finally {await p.context().close();}
}

async function reminderChecks(viewport, mode) {
  const user={id:"reminders-a",name:"Reminders fixture",email:"reminders@example.invalid"};
  const chat={id:"reminders-ab",name:"Reminder contact",lastMessage:"Remember this",timestamp:1700000000,unreadCount:0,encrypted:false};
  const stamp=Math.floor(Date.now()/1000);
  const messages=[
    {id:"1",text:"Remember this",timestamp:stamp-120,isOwn:false,status:"read"},
    {id:"2",text:"Disappearing",timestamp:stamp-60,isOwn:true,status:"sent",expiresAt:stamp+3600},
    {id:"3",text:"",timestamp:stamp-30,isOwn:false,status:"read",attachment:{name:"view once.jpg",size:12,mime:"image/jpeg",viewOnce:true}},
    {id:"4",text:"",timestamp:stamp-10,isOwn:true,status:"sent",deleted:true},
  ];
  let rows=[], fail=false, writes=[];
  const p=await page(viewport,async(route,path)=>{
    const method=route.request().method();
    const send=(body,status=200)=>route.fulfill({status,contentType:"application/json",body:JSON.stringify(body)});
    if(path==="/auth/get-session") return send(user);
    if(path==="/chats") return send([chat]);
    if(path==="/chats/"+chat.id+"/messages") return send(messages);
    if(path==="/reminders") return fail?send({},503):send(rows);
    if(path==="/chats/"+chat.id+"/messages/1/reminder"){
      const body=route.request().postDataJSON();writes.push({method,...body});
      if(method==="PUT")rows=[{chatId:chat.id,messageId:"1",due:body.due}];
      if(method==="DELETE")rows=[];
      return send(method==="PUT"?rows[0]:{ok:true});
    }
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"none",dim:30}});
    if(path==="/events")return route.abort();
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode});
  const dialog=()=>p.getByRole("dialog",{name:"Message reminders",exact:true});
  const action=async id=>{
    const button=p.locator(`[data-message="${id}"]`).getByRole("button",{name:"Message actions",exact:true});
    await button.focus();await p.keyboard.press("Enter");await p.getByRole("menu").waitFor();return button;
  };
  try{
    await p.goto(new URL("/chat",base).href);
    await p.getByText(chat.name,{exact:true}).click();
    await p.locator('[data-message="4"]').waitFor();
    for(const id of [2,3,4]){
      await action(id);
      assert.equal(await p.getByRole("menuitem",{name:"Remind me",exact:true}).count(),0);
      await p.keyboard.press("Escape");
    }
    const trigger=await action(1);
    await p.getByRole("menuitem",{name:"Remind me",exact:true}).click();
    const editor=p.getByRole("dialog",{name:"Remind me",exact:true});
    await editor.waitFor();await fits(editor,p);
    await editor.getByRole("button",{name:"Tomorrow 9 AM",exact:true}).click();
    assert.equal(writes.length,0);
    await editor.getByRole("button",{name:"Cancel",exact:true}).click();
    await editor.waitFor({state:"hidden"});await focusIs(trigger);
    assert.equal(writes.length,0);
    await action(1);await p.getByRole("menuitem",{name:"Remind me",exact:true}).click();
    await editor.getByRole("button",{name:"Save reminder",exact:true}).click();
    await dialog().getByText("Reminder saved.",{exact:true}).waitFor();
    assert.equal(writes.length,1);assert.deepEqual(Object.keys(writes[0]).sort(),["due","method","previousDue"]);
    assert.ok(writes[0].due>stamp);assert.equal(writes[0].previousDue,0);
    assert.equal(await dialog().getByText("Remember this",{exact:true}).count(),0);
    assert.equal(await dialog().getByRole("button",{name:"Enable",exact:true}).getAttribute("aria-pressed"),"false");
    await fits(dialog(),p);await shot(p,`reminders-${viewport.width}-${mode}`);
    rows=[{chatId:chat.id,messageId:"1",due:stamp-1}];
    await dialog().getByRole("button",{name:"Refresh",exact:true}).click();
    await dialog().getByRole("button",{name:"Snooze 10 min"}).click();
    await dialog().getByText("Reminder snoozed.",{exact:true}).waitFor();
    assert.equal(writes[1].previousDue,stamp-1);
    assert.ok(writes[1].due>stamp+500);
    fail=true;
    await dialog().getByRole("button",{name:"Refresh",exact:true}).click();
    await dialog().getByRole("alert").waitFor();
    assert.ok(await dialog().getByRole("button",{name:"Open message",exact:true}).isDisabled());
    fail=false;
    await dialog().getByRole("button",{name:"Retry",exact:true}).click();
    await dialog().getByRole("button",{name:"Open message",exact:true}).click();
    await dialog().waitFor({state:"hidden"});
    await p.locator('[data-message="1"]').waitFor();
    if(viewport.width<768)await p.getByRole("button",{name:"Back to conversations"}).click();
    await p.getByRole("button",{name:/^(Message reminders|Reminders)/i}).click();
    await dialog().getByRole("button",{name:"Cancel reminder",exact:true}).click();
    await dialog().getByText("No reminders yet",{exact:true}).waitFor();
    assert.equal(writes.length,3);assert.equal(writes[2].method,"DELETE");
  }finally{await p.context().close();}
}

async function jumpLaneChecks(viewport, mode) {
  const user={id:"100",name:"Fixture User",email:"fixture@example.invalid",avatar:""};
  const chat={id:"2",name:"Scroll fixture",lastMessage:"Latest fixture",timestamp:1700000000,unreadCount:0,encrypted:false};
  const rows=Array.from({length:36},(_,i)=>({id:String(100+i),text:"Message "+i+" — "+("long wrapped text ".repeat(i%4+2)),
    timestamp:1700000000+i*140,isOwn:i%2===0,status:"read"}));
  rows[18]={...rows[18],text:"",attachment:{name:"scroll.png",mime:"image/png",inline:true,size:brightPng.length,width:640,height:360,thumb:true}};
  const p=await page(viewport,async(route,path)=>{
    const send=(body,status=200)=>route.fulfill({status,json:body});
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([chat]);
    if(path==="/chats/2/messages")return send(rows);
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:viewport.width<=320?"large":"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    if(path==="/events")return route.abort();
    if(path.endsWith("/media"))return route.fulfill({status:200,contentType:"image/png",body:brightPng});
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode});
  const history=p.getByRole("region",{name:"Message history"});
  const jump=p.getByRole("button",{name:"Jump to latest message"});
  const lane=p.locator("[data-chat-latest-lane]");
  const composer=p.locator("[data-bliss-composer]");
  const end=()=>p.waitForFunction(()=>{
    const e=document.querySelector("[data-chat-history-viewport]");
    return e&&e.scrollHeight-e.scrollTop-e.clientHeight<=1&&!document.querySelector("[data-chat-latest-lane]");
  });
  const check=async()=>{
    await jump.waitFor();
    await fits(jump,p);
    const layout=await lane.evaluate(e=>{
      const history=document.querySelector("[data-chat-history-viewport]"),button=e.querySelector("button");
      const h=history.getBoundingClientRect(),l=e.getBoundingClientRect(),b=button.getBoundingClientRect();
      const c=document.querySelector("[data-bliss-composer]").getBoundingClientRect();
      return {outside:h.bottom<=l.top+1&&h.bottom<=b.top+1,laneBeforeComposer:l.bottom<=c.top+1,
        width:b.width,laneWidth:l.width,laneBackground:getComputedStyle(e).backgroundColor,height:b.height,viewportHeight:h.height,
        pointerTarget:button.contains(document.elementFromPoint(b.x+b.width/2,b.y+b.height/2))};
    });
    assert.ok(layout.outside&&layout.laneBeforeComposer&&layout.pointerTarget&&layout.width>=44&&layout.height>=44&&layout.viewportHeight>0&&layout.width<layout.laneWidth&&layout.laneBackground==="rgba(0, 0, 0, 0)",JSON.stringify(layout));
    await measure(jump);
  };
  try {
    await p.goto(new URL("/chat",base).href);
    await p.getByText(chat.name,{exact:true}).click();
    if(mode==="dark")await wait(p,()=>document.documentElement.classList.contains("dark"));
    await p.locator('[data-message="135"]').waitFor();
    await end();
    await composer.fill("A draft that should survive the jump");
    // Move the photo/timestamp toward the bottom edge while reading history.
    await history.evaluate(e=>{
      const media=e.querySelector('[data-message="118"]');
      const h=e.getBoundingClientRect(),m=media.getBoundingClientRect();
      e.scrollTop+=m.bottom-h.bottom+20;
    });
    await check();
    // Ensure opening the lane doesn't rewrap the message list horizontally.
    const before=await history.evaluate(e=>({top:e.scrollTop,width:e.clientWidth}));
    if(viewport.height>=400){
      await p.setViewportSize({width:viewport.width,height:viewport.height-100});
      await check();
      const after=await history.evaluate(e=>({top:e.scrollTop,width:e.clientWidth}));
      assert.ok(Math.abs(before.top-after.top)<=1&&before.width===after.width,JSON.stringify({before,after}));
    }
    // Scroll inside the near-bottom hysteresis band and back; hide only
    // when close enough that removing the row won't immediately recreate it.
    await history.evaluate(e=>{
      const l=document.querySelector("[data-chat-latest-lane]");
      e.scrollTop=e.scrollHeight-e.clientHeight-l.getBoundingClientRect().height-75;
    });
    await lane.waitFor({state:"hidden"});
    await p.waitForTimeout(150);
    assert.equal(await lane.count(),0);
    await history.evaluate(e=>{e.scrollTop=e.scrollHeight/3;});
    await check();
    await jump.focus();await p.keyboard.press("Enter");
    await end();await focusIs(history);
    assert.equal(await composer.inputValue(),"A draft that should survive the jump");
    // Changing viewport height at the end must keep the actual last row visible.
    if(viewport.height>=400){await p.setViewportSize(viewport);await end();}
    assert.ok(await p.locator('[data-message="135"]').evaluate(e=>{
      const h=e.closest("[data-chat-history-viewport]").getBoundingClientRect(),r=e.getBoundingClientRect();
      return r.bottom<=h.bottom+1&&r.bottom>h.top;
    }));
    // No overlay remains when scrolling with standard keyboard controls.
    await history.focus();await p.keyboard.press("Home");await check();
    await jump.click();await end();
    if(screenshotDir)await shot(p,`jump-lane-${viewport.width}-${mode}`);
  }finally{await p.context().close();}
}

async function mediaLoadingChecks(viewport, mode) {
  const contact={id:"2",name:"Loading fixture",lastMessage:"Fixture",timestamp:1700000000,avatar:"",unreadCount:0,encrypted:false};
  const user={id:"100",name:"Fixture User",email:"fixture@example.invalid",avatar:""};
  const email=viewport.width>=600?"longer.contact.address@example.invalid":"longer.contact.address."+ "a".repeat(42)+"@example.invalid";
  const item=(id,name,mime,extra={})=>({id:String(id),timestamp:1700000000+id*240,isOwn:false,status:"read",text:"",
    attachment:{name,mime,inline:true,size:100,width:640,height:360,...extra}});
  const messages=[item(1,"slow.png","image/png",{thumb:true,placeholder:"data:image/png;base64,"+brightPng.toString("base64")}),
    item(2,"broken.png","image/png",{thumb:true}),item(3,"legacy.webm","video/webm"),item(4,"private.png","image/png",{viewOnce:true,thumb:true})];
  const requests=[], held=[];
  let profileFailed=true;
  const p=await page(viewport,async(route,path)=>{
    const send=(body,status=200)=>route.fulfill({status,json:body});
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([contact]);
    if(path==="/chats/2/messages")return send(messages);
    if(path==="/chats/2/profile"){
      if(profileFailed){profileFailed=false;return send({},503);}
      return send({id:"2",name:contact.name,email,phone:"123456",blocked:false,commonGroups:[]});
    }
    const m=path.match(/^\/chats\/2\/messages\/(\d+)\/media$/);
    if(m){
      const id=Number(m[1]),thumb=new URL(route.request().url()).searchParams.has("thumb");
      requests.push({id,thumb});
      if(id===2)return route.fulfill({status:404,body:""});
      // Hold the tracked viewer fetch, not native chat images or contact thumbnails.
      if((id===1&&!thumb&&route.request().resourceType()==="fetch")||id===3&&!thumb)
        await new Promise(resolve=>held.push({id,resolve}));
      return route.fulfill({status:200,contentType:id===3?"video/webm":"image/png",body:id===3?fixtureVideo:brightPng}).catch(()=>{});
    }
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    if(path==="/events")return route.abort();
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode});
  const target=async locator=>{const b=await locator.boundingBox();assert.ok(b&&b.width>=44&&b.height>=44,JSON.stringify(b));};
  const release=async id=>{
    for(let i=0;i<200&&!held.some(h=>h.id===id);i++)await p.waitForTimeout(20);
    assert.ok(held.some(h=>h.id===id),"expected held media "+id);
    held.splice(held.findIndex(h=>h.id===id),1)[0].resolve();
  };
  try{
    await p.goto(new URL("/chat",base).href);
    await p.getByText(contact.name,{exact:true}).click();
    if(mode==="dark")await wait(p,()=>document.documentElement.classList.contains("dark"));
    const info=p.getByRole("button",{name:"Contact information"});
    await info.click();
    const sheet=p.getByRole("dialog",{name:"Contact info"});
    await sheet.getByText("Couldn’t load this profile.").waitFor();
    const retry=sheet.getByRole("button",{name:"Try again"});await target(retry);await retry.focus();await p.keyboard.press("Enter");
    const address=sheet.locator("[data-contact-email]");await address.waitFor();assert.equal(await address.textContent(),email);
    const layout=await address.evaluate(e=>{
      const box=e.getBoundingClientRect(),parent=e.closest("[data-contact-identity]").getBoundingClientRect();
      const range=document.createRange();range.selectNodeContents(e);
      return {width:box.width,parent:parent.width,lines:range.getClientRects().length,overflow:e.scrollWidth>e.clientWidth};
    });
    assert.ok(layout.width>=layout.parent-1&&!layout.overflow,JSON.stringify(layout));
    if(viewport.width>=600)assert.equal(layout.lines,1,"email should use the whole desktop row");
    await measure(address);
    await target(sheet.getByRole("button",{name:"Close"}));
    await target(sheet.getByRole("button",{name:"Copy phone"}));
    const broken=sheet.getByRole("button",{name:"Open broken.png"});
    await broken.locator('[data-media-thumbnail-state="error"]').waitFor();
    const legacy=sheet.getByRole("button",{name:"Open legacy.webm"});
    await legacy.locator('[data-media-thumbnail-state="no-preview"]').waitFor();await target(legacy);
    assert.equal(await sheet.getByRole("button",{name:"Open private.png"}).count(),0);
    await sheet.getByRole("button",{name:"Open slow.png"}).click();
    const viewer=p.getByRole("dialog",{name:contact.name,exact:true}),stage=viewer.locator("[data-media-stage]");
    await stage.locator('[data-media-load-state="loading"]').waitFor();
    await stage.locator('img[src^="data:image/"]').waitFor();
    await release(1);
    await stage.locator('[data-media-load-state]').waitFor({state:"hidden"});
    assert.equal(await stage.locator('img[alt="slow.png"]').evaluate(e=>getComputedStyle(e).opacity),"1");
    await target(viewer.getByRole("button",{name:"Close"}));
    await target(viewer.getByRole("button",{name:"Download"}));
    await viewer.getByRole("button",{name:"Show legacy.webm"}).click();
    await stage.locator('[data-media-load-state="loading"]').waitFor();
    assert.equal(await stage.locator("video").evaluate(e=>getComputedStyle(e).opacity),"0");
    await release(3);
    await stage.locator('[data-media-load-state]').waitFor({state:"hidden"});
    assert.equal(await stage.locator("video").evaluate(e=>getComputedStyle(e).opacity),"1");
    await p.keyboard.press("Escape");await viewer.waitFor({state:"hidden"});
    assert.ok(!requests.some(r=>r.id===4||r.id===3&&r.thumb),"no view-once or nonexistent thumbnail request");
  }finally{for(const h of held)h.resolve();await p.context().close();}
}

async function profileLoadingChecks(viewport, mode, reducedMotion) {
  const user={id:"qa-profile-user",name:"Profile fixture",email:"profile@example.invalid",avatar:"",about:"Private fixture about",phone:"12345",location:"Fixture city"};
  const reads=[], writes=[];
  const p=await page(viewport,async(route,path)=>{
    const send=(body,status=200)=>route.fulfill({status,json:body});
    const method=route.request().method();
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats"||path==="/calls"||path==="/appearance/wallpapers"||path==="/status")return send([]);
    if(path==="/appearance")return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/profile"&&method==="GET"){
      const result=await new Promise(resolve=>reads.push(resolve));
      return send(result.body,result.status).catch(()=>{}); // cancelled requests may no longer have a route
    }
    if(path==="/profile"&&method==="PUT"){
      writes.push(route.request().postDataJSON());
      return send({},503);
    }
    if(path==="/privacy")return send({showPresence:true});
    if(path==="/privacy/read-receipts")return send({enabled:true});
    if(path==="/events")return route.abort();
    return send({},path.startsWith("/e2ee/")?503:200);
  },{colorScheme:mode,reducedMotion});
  await p.addInitScript(mode=>localStorage.setItem("bliss.appearance",JSON.stringify({theme:mode})),mode);
  const release=async (body,status=200)=>{
    for(let i=0;i<200&&!reads.length;i++)await p.waitForTimeout(20);
    assert.ok(reads.length,"expected a profile request");reads.shift()({body,status});
  };
  const load=p.locator('[data-profile-load="loading"]');
  const err=p.locator('[data-profile-load="error"]');
  const retry=()=>p.getByRole("button",{name:"Retry loading profile"});
  try {
    await p.goto(new URL("/profile",base).href);
    await load.waitFor();
    assert.equal(await load.getAttribute("data-profile-layout"),"full");
    assert.equal(await p.getByText(user.email,{exact:true}).count(),0);
    assert.equal(await p.getByRole("button",{name:"Edit profile"}).count(),0);
    await fits(load,p);
    if(reducedMotion==="reduce") assert.equal(await load.locator('[class~="motion-safe:animate-pulse"]').evaluate(el=>getComputedStyle(el).animationName),"none");
    await release({},503);
    await err.waitFor(); await retry().focus(); await retry().press("Enter");
    await p.locator('[data-profile-load="retrying"]').waitFor();
    assert.equal(await retry().getAttribute("aria-disabled"),"true");
    await release({name:"Partial response"});
    await err.waitFor();await focusIs(retry());
    await retry().press("Enter");await release(user);
    await p.getByRole("heading",{name:user.name,exact:true}).waitFor();
    await focusIs(p.getByRole("form",{name:"Your profile"}));
    assert.ok(await p.getByText(user.email,{exact:true}).isVisible());
    await p.getByRole("button",{name:"Edit profile"}).click();
    await p.getByLabel("Display name",{exact:true}).fill("Retained draft");
    await p.getByRole("button",{name:"Save changes"}).click();
    await p.getByRole("alert").filter({hasText:"Could not confirm the save"}).waitFor();
    assert.equal(await p.getByLabel("Display name",{exact:true}).inputValue(),"Retained draft");
    await p.getByRole("button",{name:"Cancel",exact:true}).click();
    await p.getByRole("heading",{name:user.name,exact:true}).waitFor();
    assert.equal(writes.length,1);

    // Settings retains its other controls while the compact profile loads.
    await p.goto(new URL("/settings",base).href);
    await load.waitFor();assert.equal(await load.getAttribute("data-profile-layout"),"summary");
    await p.getByRole("switch",{name:"Read receipts"}).waitFor();
    // Enter edit mode while summary GET is pending. The late response from
    // the previous panel must not overwrite the new panel's private snapshot.
    await p.getByRole("button",{name:/Profile Name, about, phone number/}).click();
    await p.locator('[data-profile-layout="full"][data-profile-load="loading"]').waitFor();
    await release({...user,name:"Stale settings response"});
    await release(user);
    await p.getByLabel("Display name",{exact:true}).waitFor();
    assert.equal(await p.getByLabel("Display name",{exact:true}).inputValue(),user.name);
    assert.equal(await p.getByText("Stale settings response",{exact:true}).count(),0);
    await p.getByRole("button",{name:"Back",exact:true}).click();
    await p.locator('[data-profile-layout="summary"][data-profile-load="loading"]').waitFor();
    await release({},503);await err.waitFor();
    await retry().focus(); await retry().press("Enter");await release(user);
    const heading=p.getByRole("heading",{name:user.name,exact:true});
    await heading.waitFor();await focusIs(heading);
    assert.equal(writes.length,1,"loading, retry, cancel and navigation must not write data");
    console.log(`Profile QA: ${viewport.width}×${viewport.height} ${mode} — full/compact skeleton, retry, reduced motion, late response, draft retention, focus`);
  } finally {
    for(const done of reads)done({body:{},status:503});
    await p.context().close();
  }
}

try {
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "preview") {
    await preview({width:1024,height:576});
    await preview({width:390,height:640});
  }
  const panels = process.env.BLISS_UI_PART === "android-panels";
  const actions = process.env.BLISS_UI_PART === "android-actions";
  const interactions = process.env.BLISS_UI_PART === "android-interactions";
  if (interactions || actions || panels || process.env.BLISS_UI_PART === "android-reference") {
    assert.ok(screenshotDir, "Set BLISS_UI_SCREENSHOTS for Android comparison");
    for (const width of [390,360,320]) for (const theme of ["light","dark"]) {
      await authenticated({viewport:{width,height:844},theme,panels,actions,interactions});
    }
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "fixture") await authenticated();
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "media") {
    const sizes=[[1024,576,"light"],[1024,576,"dark"],[390,640,"dark"],[320,568,"light"]];
    for(const [width,height,mode] of sizes) {
      if(!process.env.BLISS_UI_WIDTH || Number(process.env.BLISS_UI_WIDTH) === width) await mediaChecks({width,height},mode);
    }
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "emoji") {
    await emojiChecks({width:1024,height:576},"light");
    await emojiChecks({width:390,height:640},"dark");
    await emojiChecks({width:320,height:568},"light");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "scheduled") {
    await scheduledChecks({width:1024,height:576},"light");
    await scheduledChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "swipe") {
    await swipeChecks({width:390,height:640},"light");
    await swipeChecks({width:320,height:568},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "loading") {
    await loadingChecks({width:1024,height:576},"light");
    await loadingChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "dialogs") {
    await dialogChecks({width:1024,height:576},"light","no-preference");
    await dialogChecks({width:390,height:640},"dark","reduce");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "attachments") {
    await attachmentPreviewChecks({width:1024,height:576},"light");
    await attachmentPreviewChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "date-download") {
    await dateDownloadChecks({width:1024,height:576},"light");
    await dateDownloadChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "calls") {
    await callEndChecks({width:1024,height:576},"light");
    await callEndChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "outgoing") {
    await outgoingChecks({width:390,height:640},"dark");
    await outgoingChecks({width:320,height:568},"light");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "ticks") {
    await tickChecks({width:1024,height:576},"light");
    await tickChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "profile-loading") {
    await profileLoadingChecks({width:1024,height:576},"light","no-preference");
    await profileLoadingChecks({width:390,height:640},"dark","reduce");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "media-loading") {
    await mediaLoadingChecks({width:1024,height:576},"light");
    await mediaLoadingChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "jump-lane") {
    await jumpLaneChecks({width:1024,height:576},"light");
    await jumpLaneChecks({width:390,height:640},"dark");
    await jumpLaneChecks({width:320,height:350},"light");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "quick-reactions") {
    await quickReactionChecks({width:390,height:640},"dark",true);
    await quickReactionChecks({width:1024,height:576},"light",false);
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "emoji-history") {
    await emojiHistoryChecks({width:320,height:568},"dark",true);
    await emojiHistoryChecks({width:1024,height:576},"light");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "quick-switcher") {
    await quickSwitcherChecks({width:1024,height:576},"light");
    await quickSwitcherChecks({width:320,height:568},"dark",true);
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "outbox") {
    await outboxChecks({width:1024,height:576},"light");
    await outboxChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "reminders") {
    await reminderChecks({width:1024,height:576},"light");
    await reminderChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "status-media") {
    await statusMediaChecks({width:1024,height:650},"light",true);
    await statusMediaChecks({width:390,height:640},"dark",false);
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "self-chat") {
    await selfChatChecks({width:1024,height:650},"light");
    await selfChatChecks({width:390,height:640},"dark");
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "polish") {
    await requestedPolishChecks({width:1024,height:576},"light");
    await requestedPolishChecks({width:390,height:640},"dark",true);
  }
  assert.deepEqual(errors,[]);
  console.log("Bliss UI browser checks passed");
} finally { await browser.close(); }
