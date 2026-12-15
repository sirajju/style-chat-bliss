//go:build standalone

package main

import (
	"embed"
	"io/fs"
	"log"
	"net/http"
	"os"
	"path/filepath"
)

//go:embed web
var frontend embed.FS

const localAddress = "127.0.0.1:8090"

func main() {
	executable, err := os.Executable()
	if err != nil {
		log.Fatal(err)
	}
	if os.Getenv("BLISS_DB") == "" {
		if err := os.Setenv("BLISS_DB", filepath.Join(filepath.Dir(executable), "bliss.db")); err != nil {
			log.Fatal(err)
		}
	}
	os.Setenv("BLISS_ADDR", localAddress)
	os.Setenv("BLISS_ORIGIN", "http://"+localAddress)
	os.Setenv("BLISS_DEV_INSECURE_COOKIE", "1")
	log.Printf("Open http://%s/register or http://%s/login. Press Ctrl+C to stop.", localAddress, localAddress)
	serve(standaloneHandler)
}

func standaloneHandler(api http.Handler) http.Handler {
	web, err := fs.Sub(frontend, "web")
	if err != nil {
		log.Fatal(err)
	}
	files := http.FileServer(http.FS(web))
	mux := http.NewServeMux()
	mux.Handle("/api/", http.StripPrefix("/api", api))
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
		if r.Host != localAddress {
			http.Error(w, "Open http://"+localAddress, http.StatusBadRequest)
			return
		}
		mux.ServeHTTP(w, r)
	})
}
