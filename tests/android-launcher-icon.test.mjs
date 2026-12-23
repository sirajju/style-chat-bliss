import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const read = path => readFileSync(new URL("../" + path, import.meta.url), "utf8");
const res = "android/app/src/main/res/";
test("Android launcher, round launcher and splash use the Bliss mark", () => {
  const manifest = read("android/app/src/main/AndroidManifest.xml");
  assert.match(manifest, /android:icon="@mipmap\/bliss_launcher"/);
  assert.match(manifest, /android:roundIcon="@mipmap\/bliss_launcher_round"/);
  assert.match(read(res + "values/styles.xml"), /name="windowSplashScreenAnimatedIcon">@mipmap\/bliss_launcher/);
  const paths = [...read("public/favicon.svg").matchAll(/<path d="([^"]+)"/g)].map(match => match[1]);
  assert.equal(paths.length, 2);
  for (const name of ["bliss_launcher", "bliss_launcher_round"]) {
    for (const tier of ["mipmap-anydpi", "mipmap-anydpi-v24"]) {
      for (const path of paths) assert.ok(read(res + tier + "/" + name + ".xml").includes(path));
    }
    for (const tier of ["mipmap-anydpi-v26", "mipmap-anydpi-v33"]) {
      const xml = read(res + tier + "/" + name + ".xml");
      assert.match(xml, /@drawable\/ic_bliss_adaptive_foreground/);
      assert.match(xml, /@drawable\/ic_bliss_adaptive_background/);
      if (tier.endsWith("v33")) assert.match(xml, /@drawable\/ic_bliss_adaptive_monochrome/);
    }
  }
  for (const path of paths) assert.ok(read(res + "drawable/ic_bliss_adaptive_foreground.xml").includes(path));
});
