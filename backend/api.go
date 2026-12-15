//go:build !standalone

package main

import "net/http"

func main() {
	serve(func(api http.Handler) http.Handler { return api })
}
