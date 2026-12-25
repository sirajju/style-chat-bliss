package main

import (
	"encoding/base64"
	"bytes"
	"io"
	"mime"
	"mime/multipart"
	"net/mail"
	"strings"
	"testing"
	"time"
)

func TestMailTemplateEscapesAndHasBothParts(t *testing.T) {
	t.Setenv("BLISS_PUBLIC_URL", "https://chat.example.com")
	m := requestMail(`<script>alert(1)</script> Sam`, `sam"@example.com`)
	raw := mailMessage("Bliss <bliss@example.com>", "owner@example.com", m, time.Unix(1700000000, 0))
	for _, line := range bytes.Split(raw, []byte("\r\n")) {
		if len(line) > 998 {
			t.Fatalf("line longer than SMTP allows: %d", len(line))
		}
	}
	msg, err := mail.ReadMessage(bytes.NewReader(raw))
	if err != nil {
		t.Fatal(err)
	}
	subject, _ := new(mime.WordDecoder).DecodeHeader(msg.Header.Get("Subject"))
	if !strings.HasPrefix(subject, "New request to join Bliss") {
		t.Fatalf("subject %q", subject)
	}
	_, params, err := mime.ParseMediaType(msg.Header.Get("Content-Type"))
	if err != nil {
		t.Fatal(err)
	}
	parts := map[string]string{}
	r := multipart.NewReader(msg.Body, params["boundary"])
	for {
		p, err := r.NextPart()
		if err == io.EOF {
			break
		}
		if err != nil {
			t.Fatal(err)
		}
		body, _ := io.ReadAll(p) // multipart decodes base64 only for quoted-printable; decode by hand
		kind, _, _ := mime.ParseMediaType(p.Header.Get("Content-Type"))
		parts[kind] = decodeBase64Lines(t, string(body))
	}
	html, text := parts["text/html"], parts["text/plain"]
	if html == "" || text == "" {
		t.Fatalf("missing part: %v", parts)
	}
	if strings.Contains(html, "<script>") || !strings.Contains(html, "&lt;script&gt;") {
		t.Fatal("name was not escaped in the HTML part")
	}
	if !strings.Contains(html, `href="https://chat.example.com"`) || !strings.Contains(html, "https://chat.example.com/bliss-192.png") {
		t.Fatal("missing button link or logo")
	}
	if !strings.Contains(text, "Review in Bliss: https://chat.example.com") || !strings.Contains(text, `sam"@example.com`) {
		t.Fatalf("plain text part incomplete:\n%s", text)
	}
}

func TestCodeMailShowsCodeAndSafetyLine(t *testing.T) {
	t.Setenv("BLISS_PUBLIC_URL", "")
	t.Setenv("BLISS_PASSKEY_RP_ID", "")
	t.Setenv("BLISS_ORIGIN", "http://localhost:8090")
	for _, purpose := range []string{"register", "reset", "verify"} {
		m := codeMail(purpose, "482913")
		html, text := renderMail(m)
		if !strings.Contains(m.Subject, "482913") || !strings.Contains(html, ">482913<") || !strings.Contains(text, "Your code: 482913") {
			t.Fatalf("%s: code missing", purpose)
		}
		if !strings.Contains(text, "Never share this code") {
			t.Fatalf("%s: safety line missing", purpose)
		}
		if strings.Contains(html, "href=\"http://") || strings.Contains(html, "<img") {
			t.Fatalf("%s: links to a non-HTTPS origin", purpose)
		}
	}
}

func TestMailRefusesHeaderInjection(t *testing.T) {
	c := mailConfig{Host: "127.0.0.1", Port: "1", From: "bliss@example.com"}
	if err := c.message("a@example.com\r\nBcc: x@example.com", approvedMail("Sam")); err == nil || err.Error() != "invalid header" {
		t.Fatalf("expected invalid header, got %v", err)
	}
	m := approvedMail("Sam")
	m.Subject = "Hi\r\nBcc: x@example.com"
	if err := c.message("a@example.com", m); err == nil || err.Error() != "invalid header" {
		t.Fatalf("expected invalid header, got %v", err)
	}
}

func decodeBase64Lines(t *testing.T, s string) string {
	t.Helper()
	out, err := io.ReadAll(base64Reader(strings.NewReader(strings.ReplaceAll(strings.ReplaceAll(s, "\r", ""), "\n", ""))))
	if err != nil {
		t.Fatal(err)
	}
	return string(out)
}

func base64Reader(r io.Reader) io.Reader { return base64.NewDecoder(base64.StdEncoding, r) }
