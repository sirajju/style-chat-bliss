package main

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestAndroidDevicesAndRelease(t *testing.T) {
	s := fixture(t)
	if err := migrateAndroidSchema(s.db); err != nil {
		t.Fatalf("repeat migration: %v", err)
	}

	// Unauthenticated requests rejected.
	request(t, s, "POST", "/android/challenge", "", "", 401)
	request(t, s, "GET", "/android/devices", "", "", 401)
	request(t, s, "GET", "/android/release", "", "", 401)

	// Challenge returns a 64-hex challenge and keeps view-once gate off by default.
	cw := request(t, s, "POST", "/android/challenge", "a", "", 201)
	var ch struct {
		ID           string `json:"id"`
		Challenge    string `json:"challenge"`
		Expires      int64  `json:"expires"`
		ViewOnceGate bool   `json:"viewOnceGate"`
	}
	if err := json.Unmarshal(cw.Body.Bytes(), &ch); err != nil {
		t.Fatalf("decode challenge: %v", err)
	}
	if len(ch.Challenge) != 64 || ch.ViewOnceGate || ch.Expires <= 0 {
		t.Fatalf("unexpected challenge: %+v", ch)
	}

	// Seed an enrolled device for user a and verify isolation + revocation.
	_, err := s.db.Exec("INSERT INTO android_devices(id,user_id,label,capability_version,attested,revoked,created,expires) VALUES(?,?,?,?,1,0,unixepoch(),unixepoch()+3600)",
		"ad_testdevice01", "a", "Pixel", 1)
	if err != nil {
		t.Fatalf("seed device: %v", err)
	}
	if listA := request(t, s, "GET", "/android/devices", "a", "", 200).Body.String(); !strings.Contains(listA, "ad_testdevice01") {
		t.Fatalf("user a missing device: %s", listA)
	}
	if listB := request(t, s, "GET", "/android/devices", "b", "", 200).Body.String(); strings.Contains(listB, "ad_testdevice01") {
		t.Fatalf("user b leaked device: %s", listB)
	}
	request(t, s, "DELETE", "/android/devices/ad_testdevice01", "b", "", 404)
	request(t, s, "DELETE", "/android/devices/ad_testdevice01", "a", "", 200)
	request(t, s, "DELETE", "/android/devices/ad_testdevice01", "a", "", 404)

	// Release metadata fails closed when unconfigured.
	t.Setenv("BLISS_ANDROID_RELEASE_VERSION", "")
	t.Setenv("BLISS_ANDROID_RELEASE_URL", "")
	t.Setenv("BLISS_ANDROID_RELEASE_SHA256", "")
	rw := request(t, s, "GET", "/android/release", "a", "", 200)
	if !strings.Contains(rw.Body.String(), `"available":false`) {
		t.Fatalf("expected unavailable release: %s", rw.Body.String())
	}

	// Valid release metadata is returned cleanly; HTTP URL is rejected.
	t.Setenv("BLISS_ANDROID_RELEASE_VERSION", "1.2.3")
	t.Setenv("BLISS_ANDROID_RELEASE_URL", "http://insecure.example/bliss.apk")
	t.Setenv("BLISS_ANDROID_RELEASE_SHA256", strings.Repeat("a", 64))
	rwBad := request(t, s, "GET", "/android/release", "a", "", 200)
	if !strings.Contains(rwBad.Body.String(), `"available":false`) {
		t.Fatalf("expected insecure URL rejected: %s", rwBad.Body.String())
	}
	t.Setenv("BLISS_ANDROID_RELEASE_URL", "https://github.com/sirajju/style-chat-bliss/releases/download/v1.2.3/bliss.apk")
	rwOk := request(t, s, "GET", "/android/release", "a", "", 200)
	if !strings.Contains(rwOk.Body.String(), `"available":true`) || !strings.Contains(rwOk.Body.String(), `"version":"1.2.3"`) {
		t.Fatalf("expected available release: %s", rwOk.Body.String())
	}
}
