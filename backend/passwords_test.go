package main

import "testing"

func TestWeakPassword(t *testing.T) {
	for pw, want := range map[string]bool{
		"password1": true, "Password123": true, "12345678": true, "87654321": true, "abcdefgh": true,
		"aaaaaaaa": true, "sirajju123": true, "Sirajju": true, "iloveyou": true,
		"blue-river-42": false, "Tr0ub4dor&3": false, "correct horse battery": false, "sirajju-k9!x": false,
	} {
		if got := weakPassword(pw, "sirajju@example.com"); got != want {
			t.Errorf("%q: got %v, want %v", pw, got, want)
		}
	}
}
