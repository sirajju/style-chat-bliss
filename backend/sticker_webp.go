package main

import (
	"bytes"
	"encoding/binary"
)

// Animated WebP stickers (as WhatsApp ships them). The standard library can't
// decode them, so instead of re-encoding the picture we check the container
// structure strictly and rebuild it from the chunks that matter: VP8X, ANIM
// and the ANMF frames (each holding an optional ALPH and one VP8/VP8L
// bitstream). Metadata (ICCP, EXIF, XMP) and unknown chunks are dropped.

const maxStickerFrames = 300

const (
	vp8xAnimation = 0x02
	vp8xAlpha     = 0x10
)

// isWebP reports whether data starts like a RIFF/WEBP file.
func isWebP(data []byte) bool {
	return len(data) >= 12 && string(data[0:4]) == "RIFF" && string(data[8:12]) == "WEBP"
}

// stickerMime is the content type of a stored (already cleaned) sticker.
func stickerMime(data []byte) string {
	if isWebP(data) {
		return "image/webp"
	}
	return "image/png"
}

// stickerFileName names a cleaned sticker sent as a chat attachment.
func stickerFileName(data []byte) string {
	if isWebP(data) {
		return "sticker.webp"
	}
	return "sticker.png"
}

type riffChunk struct {
	id      string
	payload []byte
}

// riffChunks splits data into chunks. Every chunk must lie fully inside data,
// odd-sized chunks must carry their pad byte, and nothing may trail the last one.
func riffChunks(data []byte, limit int) ([]riffChunk, bool) {
	var out []riffChunk
	for len(data) > 0 {
		if len(data) < 8 || len(out) >= limit {
			return nil, false
		}
		size := binary.LittleEndian.Uint32(data[4:8])
		padded := uint64(size) + uint64(size&1)
		if padded > uint64(len(data)-8) {
			return nil, false
		}
		out = append(out, riffChunk{id: string(data[0:4]), payload: data[8 : 8+size]})
		data = data[8+padded:]
	}
	return out, true
}

func appendChunk(out []byte, id string, payload []byte) []byte {
	out = append(out, id...)
	out = binary.LittleEndian.AppendUint32(out, uint32(len(payload)))
	out = append(out, payload...)
	if len(payload)&1 == 1 {
		out = append(out, 0)
	}
	return out
}

func u24(b []byte) int { return int(b[0]) | int(b[1])<<8 | int(b[2])<<16 }

// bitstreamSize reads the picture size a VP8 (key frame) or VP8L bitstream
// declares, so a frame can't claim to be small while decoding to something big.
func bitstreamSize(id string, b []byte) (int, int, bool) {
	switch id {
	case "VP8 ":
		// 3-byte frame tag (bit 0 clear = key frame), start code, 14-bit sizes.
		if len(b) < 10 || b[0]&1 != 0 || !bytes.Equal(b[3:6], []byte{0x9d, 0x01, 0x2a}) {
			return 0, 0, false
		}
		return int(binary.LittleEndian.Uint16(b[6:8]) & 0x3fff), int(binary.LittleEndian.Uint16(b[8:10]) & 0x3fff), true
	case "VP8L":
		if len(b) < 5 || b[0] != 0x2f {
			return 0, 0, false
		}
		bits := binary.LittleEndian.Uint32(b[1:5])
		if bits>>29 != 0 { // version must be 0
			return 0, 0, false
		}
		return int(bits&0x3fff) + 1, int(bits>>14&0x3fff) + 1, true
	}
	return 0, 0, false
}

// cleanFrame checks one ANMF payload against the canvas and rebuilds it with
// only its ALPH (optional, VP8 only) and bitstream chunks.
func cleanFrame(p []byte, canvasW, canvasH int) ([]byte, bool) {
	if len(p) < 16 {
		return nil, false
	}
	x, y := u24(p[0:3])*2, u24(p[3:6])*2
	w, h := u24(p[6:9])+1, u24(p[9:12])+1
	if x+w > canvasW || y+h > canvasH {
		return nil, false
	}
	chunks, ok := riffChunks(p[16:], 8)
	if !ok {
		return nil, false
	}
	var alph, bits *riffChunk
	for i := range chunks {
		c := &chunks[i]
		switch c.id {
		case "ALPH":
			if alph != nil || bits != nil || len(c.payload) < 1 {
				return nil, false
			}
			alph = c
		case "VP8 ", "VP8L":
			if bits != nil {
				return nil, false
			}
			bits = c
		default: // unknown chunks inside a frame are dropped
		}
	}
	if bits == nil || (alph != nil && bits.id != "VP8 ") {
		return nil, false
	}
	bw, bh, ok := bitstreamSize(bits.id, bits.payload)
	if !ok || bw != w || bh != h {
		return nil, false
	}
	out := append([]byte(nil), p[:16]...)
	out[15] &= 0x03 // reserved bits clear; keep blending and disposal
	if alph != nil {
		out = appendChunk(out, "ALPH", alph.payload)
	}
	return appendChunk(out, bits.id, bits.payload), true
}

// cleanAnimatedWebP validates an animated WebP sticker and returns a rebuilt
// copy holding only VP8X, ANIM and ANMF chunks, plus the canvas size.
func cleanAnimatedWebP(data []byte) ([]byte, int, int, error) {
	if !isWebP(data) || len(data) > maxStickerUpload || int(binary.LittleEndian.Uint32(data[4:8])) != len(data)-8 {
		return nil, 0, 0, errInvalidSticker
	}
	chunks, ok := riffChunks(data[12:], maxStickerFrames+64)
	if !ok || len(chunks) < 3 || chunks[0].id != "VP8X" || len(chunks[0].payload) != 10 {
		return nil, 0, 0, errInvalidSticker
	}
	vp8x := chunks[0].payload
	if vp8x[0]&vp8xAnimation == 0 {
		return nil, 0, 0, errInvalidSticker
	}
	canvasW, canvasH := u24(vp8x[4:7])+1, u24(vp8x[7:10])+1
	if canvasW < minStickerSide || canvasH < minStickerSide || canvasW > maxStickerSide || canvasH > maxStickerSide {
		return nil, 0, 0, errInvalidSticker
	}
	header := append([]byte(nil), vp8x...)
	header[0] &= vp8xAnimation | vp8xAlpha // drop ICC/EXIF/XMP and reserved flags
	header[1], header[2], header[3] = 0, 0, 0
	body := appendChunk([]byte("WEBP"), "VP8X", header)
	var anim []byte
	frames := 0
	for _, c := range chunks[1:] {
		switch c.id {
		case "ANIM":
			if anim != nil || frames > 0 || len(c.payload) != 6 {
				return nil, 0, 0, errInvalidSticker
			}
			anim = c.payload
			body = appendChunk(body, "ANIM", anim)
		case "ANMF":
			if anim == nil {
				return nil, 0, 0, errInvalidSticker
			}
			frames++
			if frames > maxStickerFrames {
				return nil, 0, 0, errInvalidSticker
			}
			frame, ok := cleanFrame(c.payload, canvasW, canvasH)
			if !ok {
				return nil, 0, 0, errInvalidSticker
			}
			body = appendChunk(body, "ANMF", frame)
		case "VP8 ", "VP8L", "ALPH":
			// A bare bitstream next to an animation is malformed.
			return nil, 0, 0, errInvalidSticker
		default: // ICCP, EXIF, XMP and unknown chunks are dropped
		}
	}
	if frames == 0 {
		return nil, 0, 0, errInvalidSticker
	}
	out := append([]byte("RIFF"), binary.LittleEndian.AppendUint32(nil, uint32(len(body)))...)
	out = append(out, body...)
	if len(out) > maxStickerBytes {
		return nil, 0, 0, errInvalidSticker
	}
	return out, canvasW, canvasH, nil
}
