// Real browser runtime fault injection against the isolated built N0 harness.
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { resolve, extname, sep } from "node:path";
const { chromium } = await import(process.env.PLAYWRIGHT_MODULE || "playwright");
const root = resolve(process.argv[2] || "dist-n0-bench");
const types = {".html":"text/html",".js":"text/javascript",".css":"text/css",".png":"image/png",".webp":"image/webp",".json":"application/json",".svg":"image/svg",".woff2":"font/woff2"};
const server = createServer(async (req,res) => {
  try {
    const pathname = decodeURIComponent(new URL(req.url, "http://localhost").pathname);
    const file = resolve(root, "." + (pathname === "/" ? "/index.html" : pathname));
    if (!file.startsWith(root + sep)) { res.writeHead(403).end(); return; }
    const body = await readFile(file);
    res.writeHead(200, {"Content-Type":types[extname(file)] || "application/octet-stream","Cache-Control":"no-store"});
    res.end(body);
  } catch { res.writeHead(404).end(); }
});
await new Promise(resolve=>server.listen(0,"127.0.0.1",resolve));
const base = "http://127.0.0.1:"+server.address().port;
let browser;
try {
  browser=await chromium.launch({...(process.env.CHROMIUM_EXECUTABLE?{executablePath:process.env.CHROMIUM_EXECUTABLE}:{}),args:["--no-sandbox","--disable-gpu"]});
  const cases = ["control","missing-row","missing-glyph","corrupt-media","corrupt-sheet","stall-decode"];
  for (const mode of cases) {
    const context = await browser.newContext({viewport:{width:390,height:820},deviceScaleFactor:1,serviceWorkers:"block"});
    try {
      const page = await context.newPage();
      const logs=[];
      page.on("console", msg=>logs.push(msg.text()));
      await page.addInitScript(mode=>{
        localStorage.setItem("bliss.emoji-pack","twemoji");
        const mutate=()=>{
          // Hide the actual row or glyph, not the benchmark's expectation.
          if(mode==="missing-row") document.querySelector('[data-message="500"]')?.remove();
          if(mode==="missing-glyph") for(const el of document.querySelectorAll("[data-emoji-glyph]")) el.remove();
        };
        if(mode==="missing-row" || mode==="missing-glyph") {
          new MutationObserver(mutate).observe(document,{childList:true,subtree:true,attributes:true,attributeFilter:["data-message","data-emoji-glyph"]});
        }
        if(mode==="stall-decode") {
          const decode=HTMLImageElement.prototype.decode;
          HTMLImageElement.prototype.decode=function(){
            if(/photo-\d[^/]*\.png|(?:twemoji|noto|modern)-\d[^/]*\.webp/i.test(this.src)) return new Promise(()=>{});
            return decode.call(this);
          };
        }
      },mode);
      let corruptRequests=0;
      await page.route("**/*", route=>{
        const url=new URL(route.request().url());
        if(url.origin!==base) return route.abort();
        const badMedia=mode==="corrupt-media" && /photo-\d[^/]*\.png$/i.test(url.pathname);
        const badSheet=mode==="corrupt-sheet" && /(?:twemoji|noto|modern)-\d[^/]*\.webp$/i.test(url.pathname);
        if(badMedia || badSheet) {
          corruptRequests++;
          return route.fulfill({status:200,contentType:badMedia?"image/png":"image/webp",body:Buffer.from([1,2,3,4])});
        }
        return route.continue();
      });
      await page.goto(base,{waitUntil:"domcontentloaded"});
      await page.waitForFunction(()=> {
        const root=document.querySelector("[data-n0-benchmark]");
        return root && (root.hasAttribute("data-n0-ttfd-ms") || root.hasAttribute("data-n0-ttfd-error"));
      },null,{timeout:25_000});
      const outcome=await page.locator("[data-n0-benchmark]").evaluate(root=>({
        ready:root.getAttribute("data-n0-ttfd-ms"),error:root.getAttribute("data-n0-ttfd-error"),
      }));
      // Give a late callback a frame opportunity; never accept a false success.
      await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
      if(mode==="control"){
        assert.ok(outcome.ready && !outcome.error,JSON.stringify({mode,outcome,logs:logs.slice(-12)}));
        assert.ok(logs.some(l=>/^BLISS_TTFD_MS=/.test(l)),mode);
      }else{
        assert.ok(outcome.error && outcome.ready===null,JSON.stringify({mode,outcome,logs:logs.slice(-12)}));
        assert.ok(logs.some(l=>l.startsWith("BLISS_TTFD_FAILED")),mode);
        assert.ok(!logs.some(l=>/^BLISS_TTFD_MS=|BLISS_N0_OS_READY/.test(l)),mode+" false ready");
        if(mode==="missing-row") assert.equal(outcome.error,"missing-expected-rows");
        if(mode==="missing-glyph") assert.equal(outcome.error,"missing-expected-media-or-glyph");
        if(mode.startsWith("corrupt-")) assert.ok(corruptRequests>0,mode+" did not inject bytes");
        if(mode==="stall-decode") assert.equal(outcome.error,"decode-failed-or-timeout");
      }
      console.log("PASS N0 browser",mode,outcome);
    }finally{await context.close();}
  }
}finally{
  await browser?.close();
  await new Promise(resolve=>server.close(resolve));
}
