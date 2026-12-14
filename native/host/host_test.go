package main

import (
	"bytes"
	"encoding/binary"
	"os"
	"path/filepath"
	"testing"
)

const extID = "fileapex@local.fileapex"

func frame(body string) []byte {
	buf := make([]byte, 4, 4+len(body))
	binary.NativeEndian.PutUint32(buf, uint32(len(body)))
	return append(buf, body...)
}

func unframe(t *testing.T, data []byte) string {
	t.Helper()
	if len(data) < 4 {
		t.Fatalf("short reply %v", data)
	}
	n := binary.NativeEndian.Uint32(data)
	if int(n) != len(data)-4 {
		t.Fatalf("length prefix %d does not match body %d", n, len(data)-4)
	}
	return string(data[4:])
}

func portFile(t *testing.T, content string) string {
	t.Helper()
	path := filepath.Join(t.TempDir(), "share-port.json")
	if content != "" {
		if err := os.WriteFile(path, []byte(content), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	return path
}

func TestAnswersWithThePortOnly(t *testing.T) {
	var out bytes.Buffer
	err := run(bytes.NewReader(frame(`{"type":"port"}`)), &out, []string{"manifest.json", extID}, portFile(t, `{"port":24680}`))
	if err != nil {
		t.Fatal(err)
	}
	if got := unframe(t, out.Bytes()); got != `{"port":24680}` {
		t.Fatalf("got %s", got)
	}
}

func TestAnswersForAnyRequestBodyItCanRead(t *testing.T) {
	var out bytes.Buffer
	if err := run(bytes.NewReader(frame(`{"anything":1}`)), &out, []string{"m", extID}, portFile(t, `{"port":31999}`)); err != nil {
		t.Fatal(err)
	}
	if got := unframe(t, out.Bytes()); got != `{"port":31999}` {
		t.Fatalf("got %s", got)
	}
}

func TestNoPortFileMeansAppNotRunning(t *testing.T) {
	var out bytes.Buffer
	if err := run(bytes.NewReader(frame(`{}`)), &out, []string{"m", extID}, portFile(t, "")); err != nil {
		t.Fatal(err)
	}
	if got := unframe(t, out.Bytes()); got != `{"error":"app not running"}` {
		t.Fatalf("got %s", got)
	}
}

func TestCorruptOrOutOfRangePortFileIsNoPort(t *testing.T) {
	for _, content := range []string{`{not json`, `{"port":80}`, `{"port":70000}`, `{"port":"24680"}`, `{}`} {
		var out bytes.Buffer
		if err := run(bytes.NewReader(frame(`{}`)), &out, []string{"m", extID}, portFile(t, content)); err != nil {
			t.Fatal(err)
		}
		if got := unframe(t, out.Bytes()); got != `{"error":"app not running"}` {
			t.Fatalf("content %q gave %s", content, got)
		}
	}
}

func TestOnlyTheFileApexExtensionIsAnswered(t *testing.T) {
	for _, args := range [][]string{{"m"}, {"m", "other@example.org"}, {"m", "xfileapex@local.fileapex"}} {
		var out bytes.Buffer
		if err := run(bytes.NewReader(frame(`{}`)), &out, args, portFile(t, `{"port":24680}`)); err == nil {
			t.Fatalf("args %v were answered", args)
		}
		if out.Len() != 0 {
			t.Fatalf("args %v leaked %q", args, out.Bytes())
		}
	}
}

func TestOversizedOrTruncatedRequestsAreRefused(t *testing.T) {
	huge := make([]byte, 4)
	binary.NativeEndian.PutUint32(huge, 1<<20)
	for name, in := range map[string][]byte{"huge": huge, "short header": {1, 0}, "short body": frame(`{"a":1}`)[:6], "empty": nil} {
		var out bytes.Buffer
		if err := run(bytes.NewReader(in), &out, []string{"m", extID}, portFile(t, `{"port":24680}`)); err == nil {
			t.Fatalf("%s was answered", name)
		}
		if out.Len() != 0 {
			t.Fatalf("%s leaked %q", name, out.Bytes())
		}
	}
}

func TestPortFilePerSystem(t *testing.T) {
	cases := []struct{ goos, home, local, xdg, want string }{
		{"darwin", "/Users/a", "", "", "/Users/a/Library/Application Support/com.fileapex/share-port.json"},
		{"linux", "/home/a", "", "", "/home/a/.local/share/FileApex/share-port.json"},
		{"linux", "/home/a", "", "/data", "/data/FileApex/share-port.json"},
		{"windows", `C:\Users\a`, `C:\Users\a\AppData\Local`, "", `C:\Users\a\AppData\Local\FileApex\share-port.json`},
	}
	for _, c := range cases {
		if got := portFilePath(c.goos, c.home, c.local, c.xdg); got != c.want {
			t.Fatalf("%s: got %s want %s", c.goos, got, c.want)
		}
	}
}
