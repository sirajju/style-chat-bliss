package main

import (
	"net"
	"net/http"
	"strings"
	"sync"
)

// clientIP is the address used for per-visitor rate limits.
//
// Requests through the Cloudflare tunnel (and Tailscale serve) reach Bliss from
// this machine itself, so RemoteAddr is the same for every visitor. For those
// local requests only, the visitor's address comes from CF-Connecting-IP, which
// Cloudflare sets at its edge and which a visitor cannot choose. A request from
// any other machine keeps its own address, whatever headers it sends.
func clientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	peer := net.ParseIP(host)
	if peer == nil || !localPeer(peer) {
		return host
	}
	if forwarded := net.ParseIP(strings.TrimSpace(r.Header.Get("CF-Connecting-IP"))); forwarded != nil {
		if forwarded.To4() == nil {
			// One IPv6 subscriber usually holds a whole /64: count it as one visitor.
			return forwarded.Mask(net.CIDRMask(64, 128)).String() + "/64"
		}
		return forwarded.String()
	}
	return host
}

var ownAddresses = struct {
	sync.Once
	set map[string]bool
}{}

// localPeer reports whether the connection comes from this machine: loopback, or one of its own interface addresses.
func localPeer(ip net.IP) bool {
	if ip.IsLoopback() {
		return true
	}
	ownAddresses.Do(func() {
		ownAddresses.set = map[string]bool{}
		addrs, _ := net.InterfaceAddrs()
		for _, a := range addrs {
			if n, ok := a.(*net.IPNet); ok {
				ownAddresses.set[n.IP.String()] = true
			}
		}
	})
	return ownAddresses.set[ip.String()]
}

// plainName refuses names that could fake extra lines or reversed text in notes and emails.
func plainName(name string) bool {
	for _, r := range name {
		if r < 0x20 || r == 0x7f || (r >= 0x80 && r < 0xa0) || (r >= 0x202a && r <= 0x202e) || (r >= 0x2066 && r <= 0x2069) || r == 0x2028 || r == 0x2029 {
			return false
		}
	}
	return true
}
