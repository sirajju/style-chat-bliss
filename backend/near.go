package main

import (
	"net/url"
	"os"
	"strings"
)

// nearURL is BLISS_NEAR_URL: the address of a forwarder (forwarder/README.md)
// that some phones reach sooner than this server's own. The app times both and
// uses the faster, so it is only ever a hint. Anything but a plain HTTPS origin
// counts as unset: the app sends its session there.
func nearURL() string {
	raw := strings.TrimSuffix(strings.TrimSpace(os.Getenv("BLISS_NEAR_URL")), "/")
	u, err := url.Parse(raw)
	if err != nil || u.Scheme != "https" || u.Host == "" || raw != "https://"+u.Host {
		return ""
	}
	return raw
}
