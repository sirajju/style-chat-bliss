
import { readFileSync, writeFileSync } from "node:fs";
import { createHash } from "node:crypto";
import { defineConfig, loadEnv } from "vite";
import react from "@vitejs/plugin-react-swc";
import path from "path";
import { componentTagger } from "lovable-tagger";

// https://vitejs.dev/config/
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), "");
  const n0BenchEnabled = env.VITE_N0_BENCHMARK === "1";
  return {
  server: {
    host: "::",
    port: 8080,
    proxy: { "/api": { target: "http://127.0.0.1:8090", rewrite: p => p.replace(/^\/api/, "") } },
  },
  plugins: [
    react(),
    {
      name: "n0-benchmark-gate",
      resolveId(id) {
        if (id === "virtual:n0-benchmark") {
          return n0BenchEnabled
            ? path.resolve(__dirname, "./src/pages/N0Benchmark.tsx")
            : "\0virtual:n0-benchmark";
        }
      },
      load(id) {
        if (id === "\0virtual:n0-benchmark") {
          return "export default function N0BenchmarkDisabled() { return null; }";
        }
      },
    },
    {
      name: "bliss-offline-shell",
      apply: "build" as const,
      writeBundle(options, bundle) {
        const dir = options.dir!;
        const worker = path.join(dir,"bliss-push.js");
        const assets = ["/", "/manifest.webmanifest", "/favicon.svg", "/bliss-mark.svg", "/bliss-startup.css", "/bliss-startup.js", "/bliss-192.png", "/bliss-512.png", "/bliss-maskable.png",
          ...Object.keys(bundle).filter(name => name.startsWith("assets/") && !name.endsWith(".map")).map(name=>"/"+name)];
        const revision = createHash("sha256");
        for (const asset of assets) revision.update(readFileSync(path.join(dir,asset==="/"?"index.html":asset)));
        writeFileSync(worker,readFileSync(worker,"utf8").replace("/*SHELL*/ []",JSON.stringify(assets)).replace("BUILD_REVISION",revision.digest("hex")));
      }
    },
    mode === 'development' && componentTagger(),
  ].filter(Boolean),
  resolve: {
    alias: {
      "@": path.resolve(__dirname, "./src"),
    },
  },
};
});
