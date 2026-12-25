//go:build standalone

package main

import (
	"embed"
	"io/fs"
	"log"
	"net/http"
	"path/filepath"
)

//go:embed web
var frontend embed.FS

const localAddress = "127.0.0.1:8090"

func standaloneHandler(api http.Handler, address string, extraHosts ...string) http.Handler {
	allowed := map[string]bool{address: true}
	for _, h := range extraHosts {
		allowed[h] = true
	}
	web, err := fs.Sub(frontend, "web")
	if err != nil {
		log.Fatal(err)
	}
	files := http.FileServer(http.FS(web))
	mux := http.NewServeMux()
	mux.Handle("/api/", http.StripPrefix("/api", api))
	mux.Handle("/.well-known/assetlinks.json", api)
	mux.HandleFunc("/download/bliss.apk", serveAndroidApp)
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodGet && r.Method != http.MethodHead {
			http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
			return
		}
		if filepath.Ext(r.URL.Path) == "" {
			r.URL.Path = "/"
		}
		files.ServeHTTP(w, r)
	})
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !allowed[r.Host] {
			http.Error(w, "Unexpected host", http.StatusBadRequest)
			return
		}
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Referrer-Policy", "no-referrer")
		w.Header().Set("Content-Security-Policy", "frame-ancestors 'none'; object-src 'none'; base-uri 'self'")
		mux.ServeHTTP(w, r)
	})
}
