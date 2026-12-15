//go:build !standalone

package main

import "net/http"

func main() {
	serve((*http.Server).ListenAndServe)
}
