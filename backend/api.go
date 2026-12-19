//go:build !standalone

package main

import "net/http"

func main() {
	serve(func(h *http.Server, _ *server) error { return h.ListenAndServe() })
}
