package main

import (
	"fmt"
	"net/url"
	"os"
	"strings"
)

// extraOrigins parses BLISS_EXTRA_ORIGINS: a comma-separated list of exact
// origins (scheme://host[:port], no path) that may reach Bliss through a TLS
// reverse proxy such as `tailscale serve`, in addition to BLISS_ORIGIN.
// It returns the origins and the Host header each one implies.
func extraOrigins() (origins, hosts []string, err error) {
	for _, raw := range strings.Split(os.Getenv("BLISS_EXTRA_ORIGINS"), ",") {
		raw = strings.TrimSpace(raw)
		if raw == "" {
			continue
		}
		u, err := url.Parse(raw)
		if err != nil || (u.Scheme != "https" && u.Scheme != "http") || u.Host == "" || u.User != nil ||
			(u.Path != "" && u.Path != "/") || u.RawQuery != "" || u.Fragment != "" {
			return nil, nil, fmt.Errorf("BLISS_EXTRA_ORIGINS: %q is not an origin like https://host:port", raw)
		}
		origins = append(origins, u.Scheme+"://"+u.Host)
		hosts = append(hosts, u.Host)
	}
	return origins, hosts, nil
}

// allowedOrigin reports whether a request Origin header matches BLISS_ORIGIN
// or one of BLISS_EXTRA_ORIGINS exactly.
func allowedOrigin(origin string) bool {
	if origin == os.Getenv("BLISS_ORIGIN") {
		return true
	}
	extra, _, err := extraOrigins()
	if err != nil {
		return false
	}
	for _, o := range extra {
		if origin == o {
			return true
		}
	}
	return false
}
