import { bindings, defineConfig } from "cf/config";

export default defineConfig({
	worker: {
		name: "bliss-near",
		compatibilityDate: "2026-12-01",
		entrypoint: "worker.js",
		workersDev: true,
		previewUrls: false,
		observability: {
			enabled: false,
		},
		assets: {
			runWorkerFirst: [
				"/api/*",
			],
		},
		env: {
			ASSETS: bindings.assets(),
		},
	},
});
