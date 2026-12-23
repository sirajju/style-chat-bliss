package main

import (
	"database/sql"
	"testing"
)

// Android pairing revocation depends on user_devices, even on a fresh install.
func TestAndroidPairingSchemaBootstrap(t *testing.T) {
	db, err := sql.Open("sqlite3", ":memory:?_foreign_keys=on")
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	db.SetMaxOpenConns(1)
	for i := 0; i < 2; i++ {
		if err := schema(db); err != nil {
			t.Fatal(err)
		}
		var table string
		if err := db.QueryRow("SELECT tbl_name FROM sqlite_master WHERE type='trigger' AND name='android_retire_e2ee_pairing'").Scan(&table); err != nil || table != "user_devices" {
			t.Fatalf("missing pairing trigger on user_devices: %v", err)
		}
	}
}
