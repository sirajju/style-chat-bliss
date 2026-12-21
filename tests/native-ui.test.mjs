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
