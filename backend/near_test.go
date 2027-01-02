package main

import (
	"strings"
	"testing"
)

func TestNearURL(t *testing.T) {
	for raw, want := range map[string]string{
		"": "", "https://near.example": "https://near.example", " https://near.example/ ": "https://near.example",
		"http://near.example": "", "https://near.example/x": "", "https://a@near.example": "", "https://near.example?x=1": "", "near.example": "",
	} {
		t.Setenv("BLISS_NEAR_URL", raw)
		if got := nearURL(); got != want {
			t.Errorf("%q: got %q, want %q", raw, got, want)
		}
	}
}

func TestPlatformNamesTheForwarder(t *testing.T) {
	s := fixture(t)
	if body := request(t, s, "GET", "/platform", "", "", 200).Body.String(); strings.Contains(body, "near") {
		t.Fatal(body)
	}
	t.Setenv("BLISS_NEAR_URL", "https://near.example")
	if body := request(t, s, "GET", "/platform", "", "", 200).Body.String(); !strings.Contains(body, `"near":"https://near.example"`) {
		t.Fatal(body)
	}
}
