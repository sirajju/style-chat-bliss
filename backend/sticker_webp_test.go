package main

import (
	"bytes"
	"encoding/binary"
	"strings"
	"testing"
)

func put24(b []byte, v int) { b[0], b[1], b[2] = byte(v), byte(v>>8), byte(v>>16) }

// vp8lOf is a VP8L bitstream header declaring w x h, padded with filler bytes.
// The server only reads the header, so the image data needn't decode.
func vp8lOf(w, h int) []byte {
	b := []byte{0x2f, 0, 0, 0, 0}
	binary.LittleEndian.PutUint32(b[1:], uint32(w-1)|uint32(h-1)<<14|1<<28) // alpha hint, version 0
	return append(b, bytes.Repeat([]byte{0x55}, 31)...)
}

// vp8Of is a VP8 key-frame header declaring w x h.
func vp8Of(w, h int) []byte {
	b := []byte{0x10, 0x02, 0x00, 0x9d, 0x01, 0x2a, 0, 0, 0, 0}
	binary.LittleEndian.PutUint16(b[6:], uint16(w))
	binary.LittleEndian.PutUint16(b[8:], uint16(h))
	return append(b, bytes.Repeat([]byte{0xaa}, 21)...) // odd total: exercises padding
}

type webpFrame struct {
	x, y, w, h int
	chunks     [][2][]byte // id, payload
}

func frameOf(x, y, w, h int) webpFrame {
	return webpFrame{x, y, w, h, [][2][]byte{{[]byte("VP8L"), vp8lOf(w, h)}}}
}

// animatedWebP assembles an animated WebP container. Chunks in extra go
// between ANIM and the frames.
func animatedWebP(cw, ch int, flags byte, frames []webpFrame, extra ...[2][]byte) []byte {
	vp8x := make([]byte, 10)
	vp8x[0] = flags
	put24(vp8x[4:], cw-1)
	put24(vp8x[7:], ch-1)
	body := appendChunk([]byte("WEBP"), "VP8X", vp8x)
	body = appendChunk(body, "ICCP", []byte("fake icc profile"))
	body = appendChunk(body, "ANIM", []byte{0, 0, 0, 0, 0, 0})
	for _, e := range extra {
		body = appendChunk(body, string(e[0]), e[1])
	}
	for _, f := range frames {
		p := make([]byte, 16)
		put24(p[0:], f.x/2)
		put24(p[3:], f.y/2)
		put24(p[6:], f.w-1)
		put24(p[9:], f.h-1)
		put24(p[12:], 80)
		p[15] = 0xfe // reserved bits set, blend bit set, dispose clear
		for _, c := range f.chunks {
			p = appendChunk(p, string(c[0]), c[1])
		}
		body = appendChunk(body, "ANMF", p)
	}
	body = appendChunk(body, "EXIF", []byte("camera=secret"))
	out := append([]byte("RIFF"), binary.LittleEndian.AppendUint32(nil, uint32(len(body)))...)
	return append(out, body...)
}

func TestCleanAnimatedWebP(t *testing.T) {
	const flags = 0x20 | 0x10 | 0x08 | 0x04 | 0x02 // ICC, alpha, EXIF, XMP, animation
	vp8Frame := webpFrame{10, 20, 100, 90, [][2][]byte{{[]byte("ALPH"), {0, 1, 2}}, {[]byte("VP8 "), vp8Of(100, 90)}, {[]byte("XYZW"), []byte("junk")}}}
	good := animatedWebP(200, 180, flags, []webpFrame{frameOf(0, 0, 200, 180), vp8Frame}, [2][]byte{[]byte("XMP "), []byte("<x:xmpmeta/>")})
	clean, w, h, err := cleanSticker(good)
	if err != nil || w != 200 || h != 180 {
		t.Fatalf("valid sticker refused: %v %dx%d", err, w, h)
	}
	if stickerMime(clean) != "image/webp" || stickerFileName(clean) != "sticker.webp" {
		t.Fatalf("mime %s", stickerMime(clean))
	}
	for _, gone := range []string{"ICCP", "EXIF", "XMP ", "XYZW", "secret", "xmpmeta", "junk"} {
		if bytes.Contains(clean, []byte(gone)) {
			t.Fatalf("%q kept in cleaned sticker", gone)
		}
	}
	chunks, ok := riffChunks(clean[12:], 100)
	if !ok || len(chunks) != 4 || chunks[0].id != "VP8X" || chunks[1].id != "ANIM" || chunks[2].id != "ANMF" || chunks[3].id != "ANMF" {
		t.Fatalf("rebuilt chunks: %v", chunks)
	}
	if f := chunks[0].payload[0]; f != 0x12 {
		t.Fatalf("VP8X flags %#x, want animation+alpha only", f)
	}
	if chunks[3].payload[15] != 0x02 {
		t.Fatalf("frame flags %#x", chunks[3].payload[15])
	}
	if int(binary.LittleEndian.Uint32(clean[4:8])) != len(clean)-8 {
		t.Fatal("RIFF size wrong")
	}
	// Cleaning is stable: a cleaned sticker passes again unchanged.
	if again, _, _, err := cleanSticker(clean); err != nil || !bytes.Equal(again, clean) {
		t.Fatalf("re-clean: %v", err)
	}

	frames := func(n int) []webpFrame {
		f := make([]webpFrame, n)
		for i := range f {
			f[i] = frameOf(0, 0, 64, 64)
		}
		return f
	}
	bad := map[string][]byte{
		"truncated":       good[:len(good)-7],
		"trailing":        append(append([]byte(nil), good...), 0, 0),
		"too wide":        animatedWebP(600, 200, flags, []webpFrame{frameOf(0, 0, 64, 64)}),
		"too small":       animatedWebP(32, 32, flags, []webpFrame{frameOf(0, 0, 32, 32)}),
		"not animated":    animatedWebP(200, 200, 0x10, []webpFrame{frameOf(0, 0, 64, 64)}),
		"no frames":       animatedWebP(200, 200, flags, nil),
		"frame outside":   animatedWebP(200, 200, flags, []webpFrame{frameOf(150, 0, 64, 64)}),
		"size mismatch":   animatedWebP(200, 200, flags, []webpFrame{{0, 0, 64, 64, [][2][]byte{{[]byte("VP8L"), vp8lOf(500, 500)}}}}),
		"empty frame":     animatedWebP(200, 200, flags, []webpFrame{{0, 0, 64, 64, nil}}),
		"two bitstreams":  animatedWebP(200, 200, flags, []webpFrame{{0, 0, 64, 64, [][2][]byte{{[]byte("VP8L"), vp8lOf(64, 64)}, {[]byte("VP8L"), vp8lOf(64, 64)}}}}),
		"alpha with vp8l": animatedWebP(200, 200, flags, []webpFrame{{0, 0, 64, 64, [][2][]byte{{[]byte("ALPH"), {0}}, {[]byte("VP8L"), vp8lOf(64, 64)}}}}),
		"too many frames": animatedWebP(64, 64, flags, frames(maxStickerFrames+1)),
		"static webp":     appendChunk([]byte("RIFF\x00\x00\x00\x00WEBP"), "VP8L", vp8lOf(128, 128)),
	}
	for name, data := range bad {
		if _, _, _, err := cleanSticker(data); err == nil {
			t.Errorf("%s: accepted", name)
		}
	}
	if _, _, _, err := cleanSticker(animatedWebP(64, 64, flags, frames(maxStickerFrames))); err != nil {
		t.Errorf("frame limit itself refused: %v", err)
	}
	// Chunk sizes pointing past the end must not panic.
	broken := append([]byte(nil), good...)
	binary.LittleEndian.PutUint32(broken[16:20], 0xfffffff0)
	if _, _, _, err := cleanSticker(broken); err == nil {
		t.Error("oversized chunk accepted")
	}
}

func TestAnimatedStickerRoutes(t *testing.T) {
	s := fixture(t)
	art := string(animatedWebP(160, 160, 0x12, []webpFrame{frameOf(0, 0, 160, 160), frameOf(32, 32, 64, 64)}))
	id := idOf(t, request(t, s, "POST", "/stickers", "a", art, 201))
	w := request(t, s, "GET", "/stickers/"+id, "a", "", 200)
	if w.Header().Get("Content-Type") != "image/webp" || w.Header().Get("X-Content-Type-Options") != "nosniff" || strings.Contains(w.Body.String(), "ICCP") {
		t.Fatalf("served %q", w.Header().Get("Content-Type"))
	}
	// PNG stickers still serve as PNG next to it.
	pid := idOf(t, request(t, s, "POST", "/stickers", "a", pngOf(t, 128, 128), 201))
	if ct := request(t, s, "GET", "/stickers/"+pid, "a", "", 200).Header().Get("Content-Type"); ct != "image/png" {
		t.Fatalf("png served as %q", ct)
	}

	sent := idOf(t, request(t, s, "POST", "/chats/ab/stickers?id="+id, "a", "", 201))
	att := listFor(t, s, "b")[sent]["attachment"].(map[string]any)
	if att["kind"] != "sticker" || att["mime"] != "image/webp" || att["width"] != 160.0 {
		t.Fatalf("sticker attachment: %v", att)
	}
	request(t, s, "POST", "/chats/ab/stickers", "a", art, 201)
	saved := idOf(t, request(t, s, "POST", "/chats/ab/messages/"+sent+"/sticker", "b", "", 201))
	if ct := request(t, s, "GET", "/stickers/"+saved, "b", "", 200).Header().Get("Content-Type"); ct != "image/webp" {
		t.Fatalf("saved sticker served as %q", ct)
	}

	pack := idOf(t, request(t, s, "POST", "/sticker-packs", "a", `{"name":"Moving"}`, 201))
	other := string(animatedWebP(128, 128, 0x02, []webpFrame{frameOf(0, 0, 128, 128)}))
	rawPackReq(t, s, "POST", "/sticker-packs/"+pack+"/stickers", "a", "image/webp", other, 201)
	rawPackReq(t, s, "POST", "/sticker-packs/"+pack+"/stickers", "a", "image/webp", other[:len(other)-3], 400)
}
