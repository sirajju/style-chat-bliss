package main

import (
	"bytes"
	"context"
	"database/sql"
	"encoding/base64"
	"errors"
	"html"
	"image"
	_ "image/gif" // decoders for preview images
	"image/jpeg"
	_ "image/png"
	"io"
	"net"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"
	"unicode/utf8"
)

// Link previews show the title, description, site and image of the first web
// link in a message. The server fetches the page, so a link never makes the
// reader's browser contact a third party. Because that makes the server a
// fetcher for user-chosen URLs, every connection is checked at dial time
// (after DNS, so rebinding cannot slip through): only public unicast
// addresses on ports 80 and 443. Pages and images are size and time limited,
// and preview images are decoded and re-encoded as small JPEGs.

const (
	linkPreviewTTL       = 24 * 3600 // successful fetch
	linkFailureTTL       = 3600      // failed fetch: retry after an hour
	maxLinkURL           = 2048
	maxLinkHTML          = 512 << 10
	maxLinkImage         = 2 << 20
	maxLinkPixels        = 16_000_000
	linkImageSide        = 480
	maxLinkImageOut      = 96 << 10
	linkFetchesPerMinute = 20
)

var (
	errBlockedAddress = errors.New("address not allowed")
	errNoPreview      = errors.New("no preview")

	blockedNets = mustCIDRs(
		"0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16",
		"172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24", "192.88.99.0/24", "192.168.0.0/16",
		"198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4",
		"::/128", "::1/128", "64:ff9b::/96", "64:ff9b:1::/48", "100::/64", "2001::/32",
		"2001:db8::/32", "2002::/16", "fc00::/7", "fe80::/10", "ff00::/8",
	)

	// linkClient fetches pages and images; tests replace it.
	linkClient = newLinkClient(func(ip net.IP, port int) bool {
		return publicIP(ip) && (port == 80 || port == 443)
	})

	linkSlots   = make(chan struct{}, 4)
	linkDecode  sync.Mutex // one preview image decoded at a time bounds memory
	linkLimitMu sync.Mutex
	linkLimits  = map[string]*linkWindow{}

	linkPattern = regexp.MustCompile(`(?i)https?://[^\s<>"'` + "`" + `]+`)
	metaTag     = regexp.MustCompile(`(?is)<meta\s[^>]*>`)
	tagAttr     = regexp.MustCompile(`(?is)([a-z_:.-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))`)
	titleTag    = regexp.MustCompile(`(?is)<title[^>]*>(.*?)</title>`)
	spaces      = regexp.MustCompile(`\s+`)
)

type linkWindow struct {
	start int64
	n     int
}

type linkPreviewData struct {
	URL         string `json:"url"`
	Title       string `json:"title,omitempty"`
	Description string `json:"description,omitempty"`
	Site        string `json:"site,omitempty"`
	Image       string `json:"image,omitempty"`
}

func mustCIDRs(list ...string) []*net.IPNet {
	nets := make([]*net.IPNet, 0, len(list))
	for _, c := range list {
		_, n, err := net.ParseCIDR(c)
		if err != nil {
			panic(err)
		}
		nets = append(nets, n)
	}
	return nets
}

// publicIP reports whether ip is a globally routable unicast address.
// IPv4-mapped IPv6 addresses are judged as IPv4.
func publicIP(ip net.IP) bool {
	if v4 := ip.To4(); v4 != nil {
		ip = v4
	}
	if ip == nil || !ip.IsGlobalUnicast() || localPeer(ip) { // never this machine's own addresses
		return false
	}
	for _, n := range blockedNets {
		if n.Contains(ip) {
			return false
		}
	}
	return true
}

func newLinkClient(allow func(net.IP, int) bool) *http.Client {
	dialer := &net.Dialer{Timeout: 4 * time.Second, Control: func(_, address string, _ syscall.RawConn) error {
		host, port, err := net.SplitHostPort(address)
		if err != nil {
			return errBlockedAddress
		}
		p, err := strconv.Atoi(port)
		ip := net.ParseIP(host)
		if err != nil || ip == nil || !allow(ip, p) {
			return errBlockedAddress
		}
		return nil
	}}
	transport := &http.Transport{
		Proxy:                  nil, // never route user URLs through an environment proxy
		DialContext:            dialer.DialContext,
		TLSHandshakeTimeout:    4 * time.Second,
		ResponseHeaderTimeout:  5 * time.Second,
		MaxIdleConns:           4,
		IdleConnTimeout:        30 * time.Second,
		MaxResponseHeaderBytes: 64 << 10,
		ForceAttemptHTTP2:      true,
	}
	return &http.Client{Transport: transport, Timeout: 8 * time.Second, CheckRedirect: func(req *http.Request, via []*http.Request) error {
		if len(via) >= 3 {
			return errors.New("too many redirects")
		}
		if req.URL.Scheme != "http" && req.URL.Scheme != "https" {
			return errBlockedAddress
		}
		return nil
	}}
}

func migrateLinkPreviewSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS link_previews(url TEXT PRIMARY KEY, ok INTEGER NOT NULL, title TEXT NOT NULL DEFAULT '', description TEXT NOT NULL DEFAULT '', site TEXT NOT NULL DEFAULT '', image TEXT NOT NULL DEFAULT '', fetched INTEGER NOT NULL)`)
	return err
}

// firstLink returns the first http(s) link in a message, without trailing
// punctuation, or "" when there is none.
func firstLink(body string) string {
	raw := linkPattern.FindString(body)
	for raw != "" {
		last := raw[len(raw)-1]
		if strings.ContainsRune(".,!?:;'\"]}>", rune(last)) || (last == ')' && strings.Count(raw, "(") < strings.Count(raw, ")")) {
			raw = raw[:len(raw)-1]
			continue
		}
		break
	}
	if raw == "" || len(raw) > maxLinkURL {
		return ""
	}
	u, err := url.Parse(raw)
	if err != nil || u.Hostname() == "" || u.User != nil || (u.Scheme != "http" && u.Scheme != "https") {
		return ""
	}
	u.Scheme = strings.ToLower(u.Scheme)
	u.Host = strings.ToLower(u.Host)
	u.Fragment = ""
	return u.String()
}

func cleanText(s string, max int) string {
	s = strings.ToValidUTF8(s, "")
	s = strings.TrimSpace(spaces.ReplaceAllString(html.UnescapeString(s), " "))
	if utf8.RuneCountInString(s) > max {
		r := []rune(s)
		s = strings.TrimSpace(string(r[:max-1])) + "…"
	}
	return s
}

// parsePreview extracts Open Graph (falling back to standard) metadata.
func parsePreview(doc []byte) (title, desc, site, img string) {
	if end := bytes.Index(bytes.ToLower(doc), []byte("</head>")); end > 0 {
		doc = doc[:end]
	}
	meta := map[string]string{}
	for _, tag := range metaTag.FindAll(doc, 200) {
		attrs := map[string]string{}
		for _, a := range tagAttr.FindAllSubmatch(tag, 20) {
			attrs[strings.ToLower(string(a[1]))] = string(a[2]) + string(a[3]) + string(a[4])
		}
		key := strings.ToLower(attrs["property"])
		if key == "" {
			key = strings.ToLower(attrs["name"])
		}
		if _, seen := meta[key]; key != "" && !seen {
			meta[key] = attrs["content"]
		}
	}
	pick := func(keys ...string) string {
		for _, k := range keys {
			if v := meta[k]; strings.TrimSpace(v) != "" {
				return v
			}
		}
		return ""
	}
	title = pick("og:title", "twitter:title")
	if title == "" {
		if m := titleTag.FindSubmatch(doc); m != nil {
			title = string(m[1])
		}
	}
	return cleanText(title, 200), cleanText(pick("og:description", "twitter:description", "description"), 300),
		cleanText(pick("og:site_name"), 80), strings.TrimSpace(html.UnescapeString(pick("og:image", "og:image:url", "twitter:image")))
}

func linkGet(ctx context.Context, target, accept string, limit int64) (*http.Response, []byte, error) {
	req, err := http.NewRequestWithContext(ctx, "GET", target, nil)
	if err != nil {
		return nil, nil, err
	}
	req.Header.Set("User-Agent", "Mozilla/5.0 (compatible; BlissLinkPreview/1.0)")
	req.Header.Set("Accept", accept)
	resp, err := linkClient.Do(req)
	if err != nil {
		return nil, nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		return nil, nil, errNoPreview
	}
	body, err := io.ReadAll(io.LimitReader(resp.Body, limit+1))
	if err != nil {
		return nil, nil, err
	}
	return resp, body, nil
}

func fetchLinkPreview(ctx context.Context, link string) (linkPreviewData, error) {
	p := linkPreviewData{URL: link}
	ctx, cancel := context.WithTimeout(ctx, 12*time.Second)
	defer cancel()
	resp, body, err := linkGet(ctx, link, "text/html,application/xhtml+xml", maxLinkHTML)
	if err != nil {
		return p, err
	}
	if ct := strings.ToLower(resp.Header.Get("Content-Type")); !strings.Contains(ct, "text/html") && !strings.Contains(ct, "application/xhtml") {
		return p, errNoPreview
	}
	if len(body) > maxLinkHTML {
		body = body[:maxLinkHTML]
	}
	var imgRef string
	p.Title, p.Description, p.Site, imgRef = parsePreview(body)
	if p.Title == "" && p.Description == "" {
		return p, errNoPreview
	}
	final := resp.Request.URL
	if p.Site == "" {
		p.Site = strings.TrimPrefix(final.Hostname(), "www.")
	}
	if imgRef != "" {
		if ref, err := final.Parse(imgRef); err == nil && (ref.Scheme == "http" || ref.Scheme == "https") {
			if data, err := fetchPreviewImage(ctx, ref.String()); err == nil {
				p.Image = data
			}
		}
	}
	return p, nil
}

// fetchPreviewImage downloads an image and returns it re-encoded as a small
// JPEG in base64, or an error if it is not a bounded JPEG, PNG or GIF.
func fetchPreviewImage(ctx context.Context, target string) (string, error) {
	_, body, err := linkGet(ctx, target, "image/jpeg,image/png,image/gif", maxLinkImage)
	if err != nil {
		return "", err
	}
	if len(body) > maxLinkImage {
		return "", errNoPreview
	}
	cfg, _, err := image.DecodeConfig(bytes.NewReader(body))
	if err != nil || cfg.Width < 1 || cfg.Height < 1 || cfg.Width > 8192 || cfg.Height > 8192 || cfg.Width*cfg.Height > maxLinkPixels {
		return "", errNoPreview
	}
	linkDecode.Lock()
	defer linkDecode.Unlock()
	src, _, err := image.Decode(bytes.NewReader(body))
	if err != nil {
		return "", err
	}
	var out bytes.Buffer
	if err := jpeg.Encode(&out, shrink(src, linkImageSide), &jpeg.Options{Quality: 78}); err != nil || out.Len() > maxLinkImageOut {
		return "", errNoPreview
	}
	return base64.StdEncoding.EncodeToString(out.Bytes()), nil
}

// shrink scales src to fit within side×side by averaging source pixels.
func shrink(src image.Image, side int) image.Image {
	b := src.Bounds()
	w, h := b.Dx(), b.Dy()
	if w <= side && h <= side {
		dst := image.NewRGBA(image.Rect(0, 0, w, h))
		for y := 0; y < h; y++ {
			for x := 0; x < w; x++ {
				dst.Set(x, y, src.At(b.Min.X+x, b.Min.Y+y))
			}
		}
		return dst
	}
	nw, nh := side, h*side/w
	if h > w {
		nw, nh = w*side/h, side
	}
	nw, nh = max(nw, 1), max(nh, 1)
	dst := image.NewRGBA(image.Rect(0, 0, nw, nh))
	for y := 0; y < nh; y++ {
		y0, y1 := b.Min.Y+y*h/nh, b.Min.Y+max((y+1)*h/nh, y*h/nh+1)
		for x := 0; x < nw; x++ {
			x0, x1 := b.Min.X+x*w/nw, b.Min.X+max((x+1)*w/nw, x*w/nw+1)
			var r, g, bl, a, n uint64
			for sy := y0; sy < y1; sy++ {
				for sx := x0; sx < x1; sx++ {
					cr, cg, cb, ca := src.At(sx, sy).RGBA()
					r, g, bl, a, n = r+uint64(cr), g+uint64(cg), bl+uint64(cb), a+uint64(ca), n+1
				}
			}
			i := dst.PixOffset(x, y)
			dst.Pix[i], dst.Pix[i+1], dst.Pix[i+2], dst.Pix[i+3] = uint8(r/n>>8), uint8(g/n>>8), uint8(bl/n>>8), uint8(a/n>>8)
		}
	}
	return dst
}

func allowLinkFetch(uid string) bool {
	linkLimitMu.Lock()
	defer linkLimitMu.Unlock()
	now := time.Now().Unix()
	win := linkLimits[uid]
	if win == nil || now-win.start >= 60 {
		if len(linkLimits) > 10000 {
			linkLimits = map[string]*linkWindow{}
		}
		win = &linkWindow{start: now}
		linkLimits[uid] = win
	}
	if win.n >= linkFetchesPerMinute {
		return false
	}
	win.n++
	return true
}

// linkPreview answers with the preview for a text message's first link, 204
// when it has none (or the page offers no preview).
func (s *server) linkPreview(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	if !s.member(r.Context(), chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	var body string
	if s.db.QueryRowContext(r.Context(), "SELECT m.body FROM messages m WHERE m.id=? AND m.chat_id=? AND m.deleted=0 AND NOT EXISTS(SELECT 1 FROM message_attachments a WHERE a.message_id=m.id) AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?)", r.PathValue("message"), chat, u.ID).Scan(&body) != nil {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	w.Header().Set("Cache-Control", "private, no-store")
	link := firstLink(body)
	if link == "" {
		w.WriteHeader(204)
		return
	}
	now := time.Now().Unix()
	var ok bool
	var fetched int64
	p := linkPreviewData{URL: link}
	err := s.db.QueryRowContext(r.Context(), "SELECT ok,title,description,site,image,fetched FROM link_previews WHERE url=?", link).Scan(&ok, &p.Title, &p.Description, &p.Site, &p.Image, &fetched)
	fresh := err == nil && ((ok && now-fetched < linkPreviewTTL) || (!ok && now-fetched < linkFailureTTL))
	if !fresh {
		if !allowLinkFetch(u.ID) {
			fail(w, 429, "LINK_PREVIEW_BUSY")
			return
		}
		wait, cancel := context.WithTimeout(r.Context(), 3*time.Second)
		defer cancel()
		select {
		case linkSlots <- struct{}{}:
		case <-wait.Done():
			fail(w, 429, "LINK_PREVIEW_BUSY")
			return
		}
		got, ferr := fetchLinkPreview(r.Context(), link)
		<-linkSlots
		if r.Context().Err() != nil {
			return
		}
		ok, p = ferr == nil, got
		if !ok {
			p = linkPreviewData{URL: link}
		}
		s.db.ExecContext(r.Context(), "INSERT INTO link_previews(url,ok,title,description,site,image,fetched) VALUES(?,?,?,?,?,?,?) ON CONFLICT(url) DO UPDATE SET ok=excluded.ok,title=excluded.title,description=excluded.description,site=excluded.site,image=excluded.image,fetched=excluded.fetched", link, ok, p.Title, p.Description, p.Site, p.Image, now)
	}
	if !ok {
		w.WriteHeader(204)
		return
	}
	if p.Image != "" {
		p.Image = "data:image/jpeg;base64," + p.Image
	}
	send(w, 200, p)
}

// expireLinkPreviews drops cached previews past their lifetime so links from
// deleted messages do not linger in the database.
func (s *server) expireLinkPreviews(ctx context.Context) {
	s.db.ExecContext(ctx, "DELETE FROM link_previews WHERE fetched<?", time.Now().Unix()-linkPreviewTTL)
}
