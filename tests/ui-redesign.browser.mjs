// Opt-in Chromium integration smoke test. Never contacts real Bliss or real data.
// Run with a local Vite server (see docs/UI_REDESIGN.md).
import assert from "node:assert/strict";
import { mkdir } from "node:fs/promises";
const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || "playwright");
const base = new URL(process.env.BLISS_UI_URL || "http://127.0.0.1:4183");
assert.ok(["127.0.0.1", "localhost", "[::1]"].includes(base.hostname), "Use an isolated loopback server only");
const browser = await chromium.launch({
  ...(process.env.CHROMIUM_EXECUTABLE ? { executablePath: process.env.CHROMIUM_EXECUTABLE } : {}),
  args: ["--no-sandbox", "--disable-gpu"],
});
const screenshotDir = process.env.BLISS_UI_SCREENSHOTS;
if (screenshotDir) await mkdir(screenshotDir, { recursive: true });
const shot = (p, name) => screenshotDir ? p.screenshot({ path: screenshotDir + "/" + name + ".png" }) : Promise.resolve();
const wait = async (p, condition) => p.waitForFunction(condition);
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
async function theme(p, label) {
  await p.getByRole("button", { name: /^Theme:/ }).click();
  await p.getByRole("menuitemradio", { name: label, exact: true }).click();
}
const menu = p => p.getByRole("button", { name: "Chat options" });
const item = (p, name) => p.getByRole("menuitem", { name });
const clear = p => p.getByRole("dialog", { name: "Clear chat?" });
const errors = [];
async function page(viewport, fixture) {
  const c = await browser.newContext({ viewport, colorScheme: "light", serviceWorkers: "block" });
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
  const toggle = p.getByRole("button", { name: "Theme: System" });
  await toggle.focus(); await p.keyboard.press("Enter");
  assert.equal(await p.getByRole("menuitemradio", { name: "System" }).getAttribute("aria-checked"), "true");
  await p.keyboard.press("Escape"); await focusIs(toggle);
  await toggle.focus(); await p.keyboard.press("ArrowDown");
  await p.getByRole("menuitemradio",{name:"Light"}).waitFor();
  await p.waitForTimeout(180);
  await p.keyboard.press("ArrowDown"); await p.waitForTimeout(180);
  await focusIs(p.getByRole("menuitemradio",{name:"Dark"}));
  await p.keyboard.press("Enter");
  await p.getByRole("button",{name:"Theme: Dark"}).waitFor();
  for (const mode of ["Dark", "Light"]) {
    await theme(p, mode);
    await wait(p, () => document.documentElement.classList.contains("dark") === (JSON.parse(localStorage.getItem("bliss.appearance")).theme === "dark"));
    await p.getByRole("button", { name: "Theme: " + mode }).click();
    const chosen = p.getByRole("menuitemradio", { name: mode, exact: true });
    assert.equal(await chosen.getAttribute("aria-checked"), "true");
    await measure(chosen);
    await p.keyboard.press("Escape");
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
    assert.ok(await p.getByText("That's awesome! What kind of workout did you do?", {exact:true}).last().isVisible());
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
  await p.getByRole("button",{name:"Theme: Light"}).waitFor();
  const actual = await p.evaluate(()=>({width:innerWidth,height:innerHeight,dpr:devicePixelRatio}));
  assert.deepEqual([actual.width,actual.height],[viewport.width,viewport.height]); console.log("Measured viewport",actual);
  await p.context().close();
}

async function authenticated() {
  const user = {id:"100",name:"Test User",email:"test@example.invalid",about:"Example only",phone:"1234",location:"Test City",avatar:""};
  const contact = {id:"200",name:"Fixture Contact",email:"contact@example.invalid",about:"A fixture contact",phone:"555",location:"Test City",avatar:"",blocked:false,commonGroups:[{id:"2",name:"Fixture Group"}]};
  const direct = {id:"1",name:contact.name,avatar:"",lastMessage:"Fixture message",timestamp:1700000000,unreadCount:0,encrypted:false,mutedUntil:0,archived:false,blocked:false};
  const group = {id:"2",name:"Fixture Group",avatar:"",lastMessage:"Group message",timestamp:1700000000,unreadCount:0,group:true,encrypted:false};
  let msgs = [{id:"10",text:"First fixture message",timestamp:1700000000,isOwn:true,status:"read"},{id:"11",text:"Fixture message",timestamp:1700000100,isOwn:false,status:"read"}];
  const changes=[]; let clearPending=false; let releaseClear;
  const p = await page({width:1024,height:576},async (r,path)=>{
    const method=r.request().method(); const data=r.request().postDataJSON();
    const send=(body,status=200)=>r.fulfill({status,json:body});
    if(path==="/auth/get-session")return send(user);
    if(path==="/chats")return send([direct,group]);
    if(path==="/chats/1/messages")return send(msgs);
    if(path==="/chats/2/messages")return send([{id:"12",text:"Group message",timestamp:1700000000,isOwn:true,status:"read"}]);
    if(path==="/chats/1/profile")return send(contact);
    if(path==="/profile"){if(method==="PUT"){changes.push([path,method,data]);Object.assign(user,data);}return send(user);}
    if(path==="/chats/1/prefs"){changes.push([path,method,data]);if("mute" in data)direct.mutedUntil=data.mute;if("archived" in data)direct.archived=data.archived;return send({});}
    if(path==="/chats/1/block"){changes.push([path,method,data]);direct.blocked=contact.blocked=method==="POST";return send({});}
    if(path==="/chats/1/delete-messages"){changes.push([path,method,data]);if(clearPending) await new Promise(resolve=>releaseClear=resolve);msgs=msgs.filter(m=>BigInt(m.id)>BigInt(data.through));return send({});}
    if(path==="/appearance")return send({theme:"light",accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
    if(path==="/privacy")return send({showPresence:true});
    if(path==="/privacy/read-receipts")return send({enabled:true});
    if(path.endsWith("/presence"))return send({connected:true});
    if(path==="/calls"||path==="/appearance/wallpapers"||path.startsWith("/groups/"))return send([]);
    if(path==="/events")return r.abort();
    return send({}, path.startsWith("/e2ee/") ? 503 : 200);
  });
  await p.goto(new URL("/chat",base).href); await p.getByText(contact.name,{exact:true}).click(); await p.getByText("First fixture message",{exact:true}).waitFor();
  await p.getByRole("button",{name:"Contact information"}).click();
  const sheet=p.getByRole("dialog",{name:"Contact info"});
  await sheet.waitFor(); await sheet.getByText("A fixture contact",{exact:true}).waitFor();
  for(const text of ["Encryption","Disappearing messages","Media, links and docs","1 group in common","Safety"]) await sheet.getByText(text,{exact:true}).waitFor();
  await p.waitForTimeout(550); await fits(sheet,p); await shot(p,"contact-light"); await sheet.getByRole("button",{name:"Close"}).click(); await sheet.waitFor({state:"hidden"});
  await theme(p,"Dark"); await p.getByRole("button",{name:"Contact information"}).click(); await sheet.getByText("A fixture contact",{exact:true}).waitFor();
  await p.waitForTimeout(550); await fits(sheet,p); await shot(p,"contact-dark"); await p.keyboard.press("Escape"); await sheet.waitFor({state:"hidden"});
  // Existing native block confirmation: cancel then accept, then unblock, all fixture-only.
  await menu(p).click(); p.once("dialog",d=>d.dismiss()); await item(p,/Block Fixture Contact/).click();
  assert.equal(changes.filter(c=>c[0].endsWith("/block")).length,0);
  await menu(p).click(); p.once("dialog",d=>d.accept()); await item(p,/Block Fixture Contact/).click();
  await p.getByText("Fixture Contact blocked",{exact:true}).waitFor();
  await p.waitForTimeout(5200); await menu(p).click(); await item(p,/Unblock Fixture Contact/).click();
  await p.getByText("Fixture Contact unblocked",{exact:true}).waitFor();
  // Preference actions still target the same endpoint/payload.
  await menu(p).click(); await item(p,/Mute notifications/).focus(); await p.keyboard.press("ArrowRight"); await item(p,"Always").click();
  await p.getByText("Chat muted",{exact:true}).waitFor();
  await menu(p).click(); await item(p,"Unmute notifications").click(); await p.getByText("Notifications on",{exact:true}).waitFor();
  await menu(p).click(); await item(p,"Archive chat").click(); await p.getByText("Chat archived",{exact:true}).waitFor();
  await p.getByRole("button",{name:"Undo"}).click();
  assert.ok(changes.some(c=>c[0].endsWith("/prefs")&&c[2].archived===true));
  // Clear: cancellation never mutates, acceptance uses captured last message, pending keeps dialog.
  await menu(p).click(); await item(p,"Clear chat").click(); await clear(p).waitFor();
  await clear(p).getByRole("button",{name:"Cancel"}).click(); await clear(p).waitFor({state:"hidden"});
  assert.equal(changes.filter(c=>c[0].endsWith("/delete-messages")).length,0);
  await menu(p).click(); await item(p,"Clear chat").click(); await clear(p).waitFor();
  clearPending=true; await clear(p).getByRole("button",{name:"Clear for me"}).click();
  await wait(p,()=>document.querySelector('button:disabled')!==null);
  for(let i=0; i<100 && !releaseClear; i++) await new Promise(r=>setTimeout(r,20));
  assert.ok(releaseClear, "Clear fixture request not received");
  assert.deepEqual(changes.find(c=>c[0].endsWith("/delete-messages")),["/chats/1/delete-messages","POST",{scope:"clear",through:"11"}]);
  assert.equal(await clear(p).getByRole("button",{name:"Cancel"}).isDisabled(),true);
  await p.keyboard.press("Escape"); assert.equal(await clear(p).isVisible(),true);
  releaseClear(); await clear(p).waitFor({state:"hidden"}); await p.getByText("Start a conversation",{exact:true}).waitFor();
  await menu(p).click(); await item(p,"Clear chat").click(); await p.getByText("Chat already empty",{exact:true}).waitFor();
  assert.equal(changes.filter(c=>c[0].endsWith("/delete-messages")).length,1);
  await p.getByText(group.name,{exact:true}).click(); await menu(p).click(); assert.equal(await item(p,/^Block |^Unblock /).count(),0); await p.keyboard.press("Escape");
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
    photo(29,1700000800,"dark.png",true,{edited:true,restored:true,bookmarked:true}),
    {id:"30",timestamp:1700001000,isOwn:false,status:"read",text:"",attachment:{name:"once.png",mime:"image/png",size:100,inline:true,viewOnce:true}},
    {id:"31",timestamp:1700001200,isOwn:true,status:"sent",text:"Plain text still has a timestamp"},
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
      if([22,23,27].includes(id) && !thumbnail) return r.fulfill({status:200,contentType:"video/webm",body:fixtureVideo});
      return r.fulfill({status:200,contentType:"image/png",body:id===29||id===22?darkPng:brightPng});
    }
    if(path==="/appearance") return send({theme:mode,accent:"emerald",fontSize:"medium",wallpaper:{kind:"doodle",dim:30}});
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
  await checkOverlay(22); await compact(22);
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
  assert.ok(await row(30).getByRole("button",{name:"Open view once photo"}).count(),"View once stays a private placeholder");
  console.log(`Media: ${viewport.width}×${viewport.height} ${mode} — photo, video playback, GIF, album, flags, viewer and view-once placeholder passed`);
  await p.context().close();
}

try {
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "preview") {
    await preview({width:1024,height:576});
    await preview({width:390,height:640});
  }
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "fixture") await authenticated();
  if(!process.env.BLISS_UI_PART || process.env.BLISS_UI_PART === "media") {
    await mediaChecks({width:1024,height:576},"light");
    await mediaChecks({width:1024,height:576},"dark");
    await mediaChecks({width:390,height:640},"dark");
    await mediaChecks({width:320,height:568},"light");
  }
  assert.deepEqual(errors,[]);
  console.log("Bliss UI browser checks passed");
} finally { await browser.close(); }
