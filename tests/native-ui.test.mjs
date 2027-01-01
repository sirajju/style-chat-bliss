import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { createRequire } from "node:module";

const icons = createRequire(import.meta.url)("lucide-react");
const read = file => readFileSync(new URL("../" + file, import.meta.url), "utf8");
const root = "native-android/app/src/main/";
const drawables = root + "res/drawable/";
const kotlin = root + "java/app/bliss/mobile/";

test("The native logo is the same in the app, the launcher and notifications", () => {
  const [left, right] = [...read(drawables + "logo_front.xml").matchAll(/<path [^>]*android:pathData="([^"]+)"/g)].map(m => m[1]);
  assert.ok(left && right && left !== right);
  for (const path of [left, right]) assert.ok(read(kotlin + "WebUi.kt").includes('"' + path + '"'));
  for (const file of ["logo_mono.xml", "alert.xml"]) assert.ok(read(drawables + file).includes('"' + left + " " + right + '"'), file);
});

test("Native Lucide vectors preserve individual SVG strokes and path origins", () => {
  const files = readdirSync(new URL("../" + drawables, import.meta.url)).filter(f => f.startsWith("ic_"));
  assert.ok(files.includes("ic_arrowleftright.xml"));
  for (const file of files) {
    const name = Object.keys(icons).find(n => "ic_" + n.toLowerCase() + ".xml" === file);
    assert.ok(name, file);
    const nodes = icons[name].render({}).props.iconNode;
    const paths = [...read(drawables + file).matchAll(/android:pathData="([^"]+)"/g)];
    assert.equal(paths.length, nodes.length, file);
    nodes.forEach(([type, props], i) => {
      if (type === "path") assert.equal(paths[i][1], props.d, file);
      assert.doesNotMatch(paths[i][1], /NaN|undefined/);
    });
  }
});

test("Android message styles and effects use the web identifiers, labels and order", () => {
  const web = [...read("src/lib/message-fx.ts").matchAll(/\{ id: "(\w+)", label: "([^"]+)"(?:, icon: "([^"]+)")? \}/g)]
    .map(([, id, label, icon]) => [id, icon ? icon + " " + label : label]);
  const android = [...read(kotlin + "MessageFx.kt").matchAll(/^    "(\w+)" to "([^"]+)",$/gm)]
    .map(([, id, label]) => [id, label]);
  assert.equal(web.length, 30);
  assert.deepEqual(android, web);
});

test("Android doodle wallpaper uses the web tile positions, rotations and sizes", () => {
  const web = read("src/components/appearance/ChatWallpaper.tsx");
  const android = read(drawables + "chat_doodle.xml");
  const placements = [...web.matchAll(/\["\w+", (-?\d+), (-?\d+), (-?\d+), ([\d.]+)\]/g)];
  assert.ok(placements.length >= 40);
  const groups = [...android.matchAll(/<group android:translateX="(-?\d+)" android:translateY="(-?\d+)" android:rotation="(-?\d+)" android:scaleX="([\d.]+)"/g)];
  assert.deepEqual(groups.map(match => match.slice(1)), placements.map(match => match.slice(1)));
  assert.doesNotMatch(android, /NaN|undefined/);
});

// Android has its own softer shades (its redesign is Android-only), but the same backgrounds in the same order:
// a saved choice is stored by position.
test("Android wallpapers keep the web's solids and gradient stops, one for one", () => {
  const source = read("src/lib/appearance.ts");
  const web = source.slice(source.indexOf("export const WALLPAPER_COLORS"), source.indexOf("export const wallpaperUrl"));
  const client = read(kotlin + "Personalize.kt");
  const solids = client.slice(client.indexOf("private val solids"), client.indexOf("private val gradients"));
  const gradients = client.slice(client.indexOf("private val gradients"), client.indexOf("private val papers"));
  const stops = text => [...text.matchAll(/0xff[0-9a-f]{6}/g)].length;
  const webGradients = [...web.matchAll(/linear-gradient\([^)]*\)/g)].map(match => [...match[0].matchAll(/#[0-9a-f]{6}/g)].length);
  const total = [...web.matchAll(/#[0-9a-f]{6}/g)].length;
  assert.equal(total, 29);
  assert.equal(stops(solids), total - webGradients.reduce((sum, count) => sum + count, 0));
  assert.deepEqual([...gradients.matchAll(/Shade\(([^)]*)\)/g)].map(match => stops(match[1])), webGradients);
});
