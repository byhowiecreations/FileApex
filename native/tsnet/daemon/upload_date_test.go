package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/hex"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"testing"
	"time"
)

func TestReceivedFilesKeepTheirDate(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	body := []byte("photo")
	sum := sha256.Sum256(body)
	taken := int64(1_500_000_000_123)
	query := func(name, mtime string) string {
		return url.Values{
			"targetPath": {filepath.Join(node.inboxDir(), name)}, "from": {"host-1"}, "txId": {"tx-" + name},
			"totalSize": {strconv.Itoa(len(body))}, "expectedSize": {strconv.Itoa(len(body))}, "sha256": {hex.EncodeToString(sum[:])}, "mtime": {mtime},
		}.Encode()
	}
	modified := func(name string) time.Time {
		info, err := os.Stat(filepath.Join(node.inboxDir(), name))
		if err != nil {
			t.Fatal(err)
		}
		return info.ModTime()
	}
	post := func(name, mtime string) {
		resp, err := http.Post(server.URL+"/api/v1/files/upload?"+query(name, mtime), "application/octet-stream", bytes.NewReader(body))
		if err != nil {
			t.Fatal(err)
		}
		resp.Body.Close()
		if resp.StatusCode != http.StatusCreated {
			t.Fatalf("%s: %d", name, resp.StatusCode)
		}
	}
	post("a.jpg", strconv.FormatInt(taken, 10))
	if got := modified("a.jpg").UnixMilli(); got != taken {
		t.Fatalf("date = %d", got)
	}

	// A part that is already whole is stored by the question for the next byte.
	target := filepath.Join(node.inboxDir(), "b.jpg")
	if err := os.WriteFile(partPathForTx(target, "tx-b.jpg"), body, 0o644); err != nil {
		t.Fatal(err)
	}
	resp, err := http.Get(server.URL + "/api/v1/files/resume?" + query("b.jpg", strconv.FormatInt(taken, 10)))
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if got := modified("b.jpg").UnixMilli(); got != taken {
		t.Fatalf("resumed date = %d", got)
	}

	for i, wrong := range []string{"", "0", "-5", "junk", strconv.FormatInt(time.Now().Add(240*time.Hour).UnixMilli(), 10)} {
		name := "w" + strconv.Itoa(i)
		post(name, wrong)
		if age := time.Since(modified(name)); age > time.Minute || age < -time.Minute {
			t.Fatalf("mtime %q gave a file from %v", wrong, modified(name))
		}
	}
}
