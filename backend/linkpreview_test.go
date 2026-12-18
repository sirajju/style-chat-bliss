package main

import (
	"context"
	"encoding/json"
	"errors"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync/atomic"
	"testing"
)

func TestPublicIP(t *testing.T) {
	for addr, want := range map[string]bool{
		"8.8.8.8": true, "1.1.1.1": true, "2606:4700:4700::1111": true,
		"127.0.0.1": false, "10.1.2.3": false, "192.168.1.230": false, "172.20.0.1": false,
		"169.254.169.254": false, "100.99.232.45": false, "0.0.0.0": false, "255.255.255.255": false,
		"::1": false, "fe80::1": false, "fd7a:115c:a1e0::1": false, "::ffff:127.0.0.1": false,
		"::ffff:10.0.0.1": false, "64:ff9b::a00:1": false, "224.0.0.1": false, "2001:db8::1": false,
	} {
		if got := publicIP(net.ParseIP(addr)); got != want {
			t.Errorf("publicIP(%s) = %v, want %v", addr, got, want)
		}
	}
}

func TestFirstLink(t *testing.T) {
	for body, want := range map[string]string{
		"see https://Example.com/a?b=1.":                   "https://example.com/a?b=1",
		"(https://en.wikipedia.org/wiki/Go_(language))":    "https://en.wikipedia.org/wiki/Go_(language)",
		"look (https://example.com/x)":                     "https://example.com/x",
		"http://example.com/#frag, ok":                     "http://example.com/",
		"no link here":                                     "",
		"ftp://example.com/file":                           "",
		"https://user:pass@example.com/":                   "",
		"https://example.com/" + strings.Repeat("a", 3000): "",
	} {
		if got := firstLink(body); got != want {
			t.Errorf("firstLink(%q) = %q, want %q", body, got, want)
		}
	}
}

func TestParsePreview(t *testing.T) {
	doc := `<html><head><title>Fallback</title>
<meta property="og:title" content="Tom &amp; Jerry   show">
<meta content='A  cat and a mouse' name="description">
<META PROPERTY="og:image" CONTENT="/img.png">
<meta property="og:site_name" content="Cartoons">
</head><body><meta property="og:title" content="ignored"></body></html>`
	title, desc, site, img := parsePreview([]byte(doc))
	if title != "Tom & Jerry show" || desc != "A cat and a mouse" || site != "Cartoons" || img != "/img.png" {
		t.Fatalf("got %q %q %q %q", title, desc, site, img)
	}
	if title, _, _, _ := parsePreview([]byte("<title>Only\n title</title>")); title != "Only title" {
		t.Fatalf("title fallback: %q", title)
	}
}

func TestLinkClientBlocksPrivateAddresses(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		t.Error("private address was reached")
	}))
	defer srv.Close()
	_, err := linkClient.Get(srv.URL)
	if !errors.Is(err, errBlockedAddress) {
		t.Fatalf("want blocked, got %v", err)
	}
	// A public page that redirects to a private address is caught at dial time too.
	_, err = linkClient.Get("http://127.0.0.1:80/")
	if !errors.Is(err, errBlockedAddress) {
		t.Fatalf("want blocked, got %v", err)
	}
}

func TestLinkPreviewEndpoint(t *testing.T) {
	s := fixture(t)
	var pages, images atomic.Int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/article":
			pages.Add(1)
			w.Header().Set("Content-Type", "text/html; charset=utf-8")
			w.Write([]byte(`<head><meta property="og:title" content="Big news"><meta property="og:description" content="Details inside"><meta property="og:image" content="/pic.png"></head>`))
		case "/pic.png":
			images.Add(1)
			w.Header().Set("Content-Type", "image/png")
			w.Write(pngBytes(t, 1200, 600))
		case "/redirect":
			http.Redirect(w, r, "http://169.254.169.254/latest/meta-data", http.StatusFound)
		default:
			w.Header().Set("Content-Type", "application/json")
			w.Write([]byte(`{}`))
		}
	}))
	defer srv.Close()
	saved := linkClient
	// Allow the loopback test server, but nothing else private.
	linkClient = newLinkClient(func(ip net.IP, port int) bool { return ip.IsLoopback() || publicIP(ip) })
	defer func() { linkClient = saved }()

	id := sendText(t, s, "a", "read "+srv.URL+"/article now")
	path := "/chats/ab/messages/" + id + "/link-preview"
	request(t, s, "GET", path, "c", "", 404)
	var p linkPreviewData
	w := request(t, s, "GET", path, "b", "", 200)
	if err := json.Unmarshal(w.Body.Bytes(), &p); err != nil {
		t.Fatal(err)
	}
	if p.Title != "Big news" || p.Description != "Details inside" || p.Site != "127.0.0.1" || !strings.HasPrefix(p.Image, "data:image/jpeg;base64,") {
		t.Fatalf("preview: %+v", p)
	}
	request(t, s, "GET", path, "a", "", 200)
	if pages.Load() != 1 || images.Load() != 1 {
		t.Fatalf("cache missed: pages=%d images=%d", pages.Load(), images.Load())
	}

	request(t, s, "GET", "/chats/ab/messages/"+sendText(t, s, "a", "plain words")+"/link-preview", "b", "", 204)
	request(t, s, "GET", "/chats/ab/messages/"+sendText(t, s, "a", srv.URL+"/data.json")+"/link-preview", "b", "", 204)
	request(t, s, "GET", "/chats/ab/messages/"+sendText(t, s, "a", srv.URL+"/redirect")+"/link-preview", "b", "", 204)

	request(t, s, "DELETE", "/chats/ab/messages/"+id, "a", "", 200)
	request(t, s, "GET", path, "b", "", 404)

	// Cached previews expire so links from deleted messages do not linger.
	s.db.Exec("UPDATE link_previews SET fetched=0")
	s.expireLinkPreviews(context.Background())
	var n int
	if s.db.QueryRow("SELECT COUNT(*) FROM link_previews").Scan(&n); n != 0 {
		t.Fatalf("%d previews kept", n)
	}
}
