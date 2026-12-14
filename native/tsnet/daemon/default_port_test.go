package main

import (
	"os"
	"path/filepath"
	"testing"
)

func TestNewDataFolderGetsTheUnlikelyDefaultPort(t *testing.T) {
	n, err := newNode(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	if n.port != defaultFilePort {
		t.Fatalf("new data folder port = %d, want %d", n.port, defaultFilePort)
	}
	if defaultFilePort == 8080 || defaultFilePort == 8081 {
		t.Fatalf("default port %d is one of the commonly used ones", defaultFilePort)
	}
}

func TestExistingDataFolderKeepsPort8080ForItsPublishedMapping(t *testing.T) {
	dir := t.TempDir()
	first, err := newNode(dir)
	if err != nil {
		t.Fatal(err)
	}
	_ = first
	if _, err := os.Stat(filepath.Join(dir, "identity.json")); err != nil {
		t.Fatal(err)
	}
	again, err := newNode(dir)
	if err != nil {
		t.Fatal(err)
	}
	if again.port != legacyFilePort {
		t.Fatalf("existing data folder port = %d, want %d", again.port, legacyFilePort)
	}
}

func TestEnvPortStillOverridesTheDefault(t *testing.T) {
	t.Setenv("FILEAPEX_PORT", "31234")
	n, err := newNode(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	if err := applyEnv(n); err != nil {
		t.Fatal(err)
	}
	if n.port != 31234 {
		t.Fatalf("port = %d, want 31234", n.port)
	}
}
