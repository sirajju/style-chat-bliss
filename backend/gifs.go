package main

import (
	"bytes"
	"context"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
)

// GIFs come from GIPHY or Tenor through this server: the API key stays here,
// search previews are proxied, and a sent GIF is downloaded and stored like
// any other video, so people in the chat never contact the GIF service.
//
// Enable by writing bliss-gif.json next to the database:
//
//	{"provider": "giphy", "key": "..."}   (or "tenor")
const (
	gifPageSize        = 24
	maxGifPreviewBytes = 3 << 20
	maxGifBytes        = 8 << 20
	gifCacheBytes      = 48 << 20
	gifRequestsPerMin  = 90
)

type gifConfig struct{ Provider, Key string }

type gifItem struct {
	ID, Title, Preview, Full string
	PreviewW, PreviewH       int
	W, H                     int
}

var (
	// Tests replace these.
	gifEndpoints = map[string]string{"giphy": "https://api.giphy.com/v1/gifs", "tenor": "https://tenor.googleapis.com/v2"}
	gifHosts     = map[string][]string{"giphy": {".giphy.com"}, "tenor": {".tenor.com"}}
	gifSchemes   = map[string]bool{"https": true}
	gifClient    = newLinkClient(func(ip net.IP, port int) bool { return publicIP(ip) && port == 443 })
	gifSettings  = func() (gifConfig, bool) {
		var c gifConfig
		data, err := os.ReadFile(filepath.Join(filepath.Dir(os.Getenv("BLISS_DB")), "bliss-gif.json"))
		if err != nil || json.Unmarshal(data, &c) != nil || c.Key == "" || gifEndpoints[c.Provider] == "" {
			return c, false
		}
		return c, true
	}

	gifSignKey  = func() []byte { b := make([]byte, 32); _, _ = rand.Read(b); return b }()
	gifIDRule   = regexp.MustCompile(`^[A-Za-z0-9_-]{1,64}$`)
	gifSlots    = make(chan struct{}, 6)
	gifLimitMu  sync.Mutex
	gifLimits   = map[string]*linkWindow{}
	gifCacheMu  sync.Mutex
	gifCache    = map[string]gifCached{}
	gifCacheLog []string
	gifCacheSum int

	errGifUnavailable = errors.New("gif service unavailable")
)

type gifCached struct {
	mime string
	data []byte
}

// flexInt reads numbers that GIPHY sends as strings.
type flexInt int

func (n *flexInt) UnmarshalJSON(b []byte) error {
	v, err := strconv.Atoi(strings.Trim(string(b), `"`))
	if err != nil {
		*n = 0
		return nil
	}
	*n = flexInt(v)
	return nil
}

func allowGifRequest(uid string, cost int) bool {
	gifLimitMu.Lock()
	defer gifLimitMu.Unlock()
	now := time.Now().Unix()
	win := gifLimits[uid]
	if win == nil || now-win.start >= 60 {
		if len(gifLimits) > 10000 {
			gifLimits = map[string]*linkWindow{}
		}
		win = &linkWindow{start: now}
		gifLimits[uid] = win
	}
	if win.n+cost > gifRequestsPerMin {
		return false
	}
	win.n += cost
	return true
}

// gifURLAllowed keeps proxying and downloads to the provider's media hosts.
func gifURLAllowed(provider, raw string) bool {
	u, err := url.Parse(raw)
	if err != nil || !gifSchemes[u.Scheme] || u.User != nil {
		return false
	}
	host := "." + strings.ToLower(u.Hostname())
	for _, suffix := range gifHosts[provider] {
		if strings.HasSuffix(host, suffix) {
			return true
		}
	}
	return false
}

func gifGet(ctx context.Context, target string, limit int64) (*http.Response, []byte, error) {
	req, err := http.NewRequestWithContext(ctx, "GET", target, nil)
	if err != nil {
		return nil, nil, err
	}
	req.Header.Set("User-Agent", "Bliss/1.0")
	resp, err := gifClient.Do(req)
	if err != nil {
		return nil, nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		return resp, nil, errGifUnavailable
	}
	body, err := io.ReadAll(io.LimitReader(resp.Body, limit+1))
	if err != nil {
		return nil, nil, err
	}
	if int64(len(body)) > limit {
		return resp, nil, errMediaRead
	}
	return resp, body, nil
}

type giphyImage struct {
	URL    string  `json:"url"`
	WebP   string  `json:"webp"`
	MP4    string  `json:"mp4"`
	Width  flexInt `json:"width"`
	Height flexInt `json:"height"`
	Size   flexInt `json:"mp4_size"`
}

type giphyGif struct {
	ID     string                `json:"id"`
	Title  string                `json:"title"`
	Images map[string]giphyImage `json:"images"`
}

func (g giphyGif) item() gifItem {
	it := gifItem{ID: g.ID, Title: g.Title}
	if p, ok := g.Images["fixed_width_small"]; ok {
		it.Preview, it.PreviewW, it.PreviewH = p.WebP, int(p.Width), int(p.Height)
		if it.Preview == "" {
			it.Preview = p.URL
		}
	}
	for _, k := range []string{"original", "downsized_small", "fixed_height"} {
		if f, ok := g.Images[k]; ok && f.MP4 != "" && (f.Size == 0 || int(f.Size) <= maxGifBytes) {
			it.Full, it.W, it.H = f.MP4, int(f.Width), int(f.Height)
			break
		}
	}
	return it
}

type tenorFormat struct {
	URL  string `json:"url"`
	Dims []int  `json:"dims"`
	Size int    `json:"size"`
}

type tenorPost struct {
	ID          string                 `json:"id"`
	Title       string                 `json:"title"`
	Description string                 `json:"content_description"`
	Media       map[string]tenorFormat `json:"media_formats"`
}

func (t tenorPost) item() gifItem {
	it := gifItem{ID: t.ID, Title: t.Description}
	if it.Title == "" {
		it.Title = t.Title
	}
	dims := func(f tenorFormat) (int, int) {
		if len(f.Dims) == 2 {
			return f.Dims[0], f.Dims[1]
		}
		return 0, 0
	}
	for _, k := range []string{"tinywebp", "tinygif"} {
		if p, ok := t.Media[k]; ok && p.URL != "" {
			it.Preview = p.URL
			it.PreviewW, it.PreviewH = dims(p)
			break
		}
	}
	for _, k := range []string{"mp4", "tinymp4"} {
		if f, ok := t.Media[k]; ok && f.URL != "" && (f.Size == 0 || f.Size <= maxGifBytes) {
			it.Full = f.URL
			it.W, it.H = dims(f)
			break
		}
	}
	return it
}

// gifQuery asks the provider for a page of results (trending when q is empty)
// or, with id, for one GIF.
func gifQuery(ctx context.Context, c gifConfig, q, pos, id string) ([]gifItem, string, error) {
	base := gifEndpoints[c.Provider]
	v := url.Values{}
	var target string
	switch c.Provider {
	case "giphy":
		v.Set("api_key", c.Key)
		v.Set("rating", "pg-13")
		switch {
		case id != "":
			target = base + "/" + url.PathEscape(id)
		case q != "":
			v.Set("q", q)
			target = base + "/search"
		default:
			target = base + "/trending"
		}
		if id == "" {
			v.Set("limit", strconv.Itoa(gifPageSize))
			if pos != "" {
				v.Set("offset", pos)
			}
		}
	default: // tenor
		v.Set("key", c.Key)
		v.Set("client_key", "bliss")
		v.Set("media_filter", "tinywebp,tinygif,mp4,tinymp4")
		v.Set("contentfilter", "medium")
		switch {
		case id != "":
			v.Set("ids", id)
			target = base + "/posts"
		case q != "":
			v.Set("q", q)
			target = base + "/search"
		default:
			target = base + "/featured"
		}
		if id == "" {
			v.Set("limit", strconv.Itoa(gifPageSize))
			if pos != "" {
				v.Set("pos", pos)
			}
		}
	}
	_, body, err := gifGet(ctx, target+"?"+v.Encode(), 2<<20)
	if err != nil {
		return nil, "", errGifUnavailable
	}
	var items []gifItem
	next := ""
	if c.Provider == "giphy" {
		if id != "" {
			var one struct{ Data giphyGif }
			if json.Unmarshal(body, &one) != nil {
				return nil, "", errGifUnavailable
			}
			return []gifItem{one.Data.item()}, "", nil
		}
		var page struct {
			Data       []giphyGif `json:"data"`
			Pagination struct {
				Offset flexInt `json:"offset"`
				Count  flexInt `json:"count"`
				Total  flexInt `json:"total_count"`
			} `json:"pagination"`
		}
		if json.Unmarshal(body, &page) != nil {
			return nil, "", errGifUnavailable
		}
		for _, g := range page.Data {
			items = append(items, g.item())
		}
		p := page.Pagination
		if end := int(p.Offset) + int(p.Count); p.Count > 0 && end < int(p.Total) && end < 4000 {
			next = strconv.Itoa(end)
		}
	} else {
		var page struct {
			Results []tenorPost `json:"results"`
			Next    string      `json:"next"`
		}
		if json.Unmarshal(body, &page) != nil {
			return nil, "", errGifUnavailable
		}
		for _, t := range page.Results {
			items = append(items, t.item())
		}
		if len(page.Results) > 0 && len(page.Next) <= 128 && page.Next != "0" {
			next = page.Next
		}
	}
	return items, next, nil
}

func signGifURL(raw string) string {
	m := hmac.New(sha256.New, gifSignKey)
	m.Write([]byte(raw))
	return base64.RawURLEncoding.EncodeToString(m.Sum(nil))
}

func gifPreviewPath(raw string) string {
	return "/gifs/preview?" + url.Values{"u": {raw}, "s": {signGifURL(raw)}}.Encode()
}

func (s *server) gifStatus(w http.ResponseWriter, r *http.Request, u user) {
	c, ok := gifSettings()
	if !ok {
		send(w, 200, map[string]any{"enabled": false})
		return
	}
	send(w, 200, map[string]any{"enabled": true, "provider": c.Provider})
}

// gifSearch answers a page of GIFs with proxied preview URLs.
func (s *server) gifSearch(w http.ResponseWriter, r *http.Request, u user) {
	c, ok := gifSettings()
	if !ok {
		fail(w, 404, "GIFS_DISABLED")
		return
	}
	q := strings.TrimSpace(r.URL.Query().Get("q"))
	pos := r.URL.Query().Get("pos")
	if len(q) > 100 || len(pos) > 128 {
		fail(w, 400, "INVALID_QUERY")
		return
	}
	if !allowGifRequest(u.ID, 1) {
		fail(w, 429, "TOO_MANY_REQUESTS")
		return
	}
	items, next, err := gifQuery(r.Context(), c, q, pos, "")
	if err != nil {
		fail(w, 502, "GIFS_UNAVAILABLE")
		return
	}
	out := []map[string]any{}
	for _, it := range items {
		if !gifIDRule.MatchString(it.ID) || it.Full == "" || !gifURLAllowed(c.Provider, it.Preview) {
			continue
		}
		out = append(out, map[string]any{"id": it.ID, "title": cleanText(it.Title, 120), "preview": gifPreviewPath(it.Preview), "width": it.PreviewW, "height": it.PreviewH})
	}
	send(w, 200, map[string]any{"items": out, "next": next})
}

func cacheGif(key string, c gifCached) {
	gifCacheMu.Lock()
	defer gifCacheMu.Unlock()
	if _, ok := gifCache[key]; ok {
		return
	}
	gifCache[key] = c
	gifCacheLog = append(gifCacheLog, key)
	gifCacheSum += len(c.data)
	for gifCacheSum > gifCacheBytes && len(gifCacheLog) > 0 {
		old := gifCacheLog[0]
		gifCacheLog = gifCacheLog[1:]
		gifCacheSum -= len(gifCache[old].data)
		delete(gifCache, old)
	}
}

// gifPreview proxies a preview image the server itself handed out (signed).
func (s *server) gifPreview(w http.ResponseWriter, r *http.Request, u user) {
	raw, sig := r.URL.Query().Get("u"), r.URL.Query().Get("s")
	c, ok := gifSettings()
	if !ok || !hmac.Equal([]byte(sig), []byte(signGifURL(raw))) || !gifURLAllowed(c.Provider, raw) {
		fail(w, 404, "NOT_FOUND")
		return
	}
	gifCacheMu.Lock()
	hit, found := gifCache[raw]
	gifCacheMu.Unlock()
	if !found {
		select {
		case gifSlots <- struct{}{}:
		case <-r.Context().Done():
			return
		}
		_, body, err := gifGet(r.Context(), raw, maxGifPreviewBytes)
		<-gifSlots
		if err != nil {
			fail(w, 502, "GIFS_UNAVAILABLE")
			return
		}
		mime := http.DetectContentType(body)
		if mime != "image/gif" && mime != "image/webp" {
			fail(w, 502, "GIFS_UNAVAILABLE")
			return
		}
		hit = gifCached{mime, body}
		cacheGif(raw, hit)
	}
	w.Header().Set("Content-Type", hit.mime)
	w.Header().Set("Cache-Control", "private, max-age=86400, immutable")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("Content-Security-Policy", "sandbox; default-src 'none'")
	_, _ = w.Write(hit.data)
}

// sendGif downloads the chosen GIF (as MP4) and posts it to the chat. The
// download URL comes from the provider, never from the client.
func (s *server) sendGif(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	if !s.member(ctx, chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	if s.plainMediaRefused(w, ctx, chat) {
		return
	}
	var x struct{ ID string }
	if !decode(w, r, &x) {
		return
	}
	body, width, height, ok := s.fetchGif(w, r, u, x.ID)
	if !ok {
		return
	}
	s.sendMediaMessage(w, r, u, chat, bytes.NewReader(body), mediaMessage{name: "gif.mp4", body: "GIF", kind: "gif", width: width, height: height}, "video/mp4")
}

// fetchGif looks a GIF up by id with the provider (never trusting a client
// URL) and downloads its MP4. It answers the request itself on failure.
func (s *server) fetchGif(w http.ResponseWriter, r *http.Request, u user, id string) ([]byte, int64, int64, bool) {
	ctx := r.Context()
	c, ok := gifSettings()
	if !ok {
		fail(w, 404, "GIFS_DISABLED")
		return nil, 0, 0, false
	}
	if !gifIDRule.MatchString(id) {
		fail(w, 400, "INVALID_GIF")
		return nil, 0, 0, false
	}
	if !allowGifRequest(u.ID, 3) {
		fail(w, 429, "TOO_MANY_REQUESTS")
		return nil, 0, 0, false
	}
	items, _, err := gifQuery(ctx, c, "", "", id)
	if err != nil || len(items) != 1 || items[0].ID != id || !gifURLAllowed(c.Provider, items[0].Full) {
		fail(w, 404, "GIF_NOT_FOUND")
		return nil, 0, 0, false
	}
	it := items[0]
	_, body, err := gifGet(ctx, it.Full, maxGifBytes)
	if errors.Is(err, errMediaRead) {
		fail(w, 413, "GIF_TOO_LARGE")
		return nil, 0, 0, false
	}
	if err != nil {
		fail(w, 502, "GIFS_UNAVAILABLE")
		return nil, 0, 0, false
	}
	width, height := int64(it.W), int64(it.H)
	if width <= 0 || height <= 0 || width > 4096 || height > 4096 {
		width, height = 0, 0
	}
	return body, width, height, true
}
