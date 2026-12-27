import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { createRequire } from "node:module";

const icons = createRequire(import.meta.url)("lucide-react");
const read = file => readFileSync(new URL("../" + file, import.meta.url), "utf8");
const root = "native-android/app/src/main/";
const drawables = root + "res/drawable/";
const kotlin = root + "java/app/bliss/mobile/";

test("Native Bliss mark uses both original web paths", () => {
  const reference = read("src/components/BlissLogo.tsx");
  const paths = [...reference.matchAll(/<path d="([^"]+)"/g)];
  assert.equal(paths.length, 2);
  for (const [, path] of paths) assert.ok(read(kotlin + "WebUi.kt").includes('"' + path + '"'));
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

test("Android solid and gradient wallpapers preserve web colours and stops", () => {
  const source = read("src/lib/appearance.ts");
  const web = source.slice(source.indexOf("export const WALLPAPER_COLORS"), source.indexOf("export const wallpaperUrl"));
  const client = read(kotlin + "Personalize.kt");
  const palette = client.slice(client.indexOf("private val solids"), client.indexOf("private val papers"));
  const expected = [...web.matchAll(/#([0-9a-f]{6})/g)].map(match => match[1]);
  assert.equal(expected.length, 29);
  assert.deepEqual([...palette.matchAll(/0xff([0-9a-f]{6})/g)].map(match => match[1]), expected);
});
