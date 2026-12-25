package main

import (
	"bytes"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"testing"
	"time"
)

func postCancel(t *testing.T, base, target, tx, from string) int {
	t.Helper()
	q := url.Values{"targetPath": {target}, "from": {from}, "txId": {tx}}
	resp, err := http.Post(base+"/api/v1/files/upload-cancel?"+q.Encode(), "text/plain", nil)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	return resp.StatusCode
}

func inboxFiles(t *testing.T, node *Node) []string {
	t.Helper()
	entries, err := os.ReadDir(node.inboxDir())
	if err != nil {
		t.Fatal(err)
	}
	var names []string
	for _, entry := range entries {
		if entry.Type().IsRegular() {
			names = append(names, entry.Name())
		}
	}
	return names
}

func writePart(t *testing.T, target, tx string) string {
	t.Helper()
	part := partPathForTx(target, tx)
	if err := os.WriteFile(part, bytes.Repeat([]byte{1}, 1000), 0o644); err != nil {
		t.Fatal(err)
	}
	return part
}

func TestCancelRemovesOnlyThePartOfThatTransfer(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	target := filepath.Join(node.inboxDir(), "big.bin")
	writePart(t, target, "tx-gone")
	kept := writePart(t, target, "tx-kept")

	if status := postCancel(t, server.URL, target, "tx-gone", "host-1"); status != http.StatusOK {
		t.Fatalf("status %d", status)
	}
	if got := inboxFiles(t, node); len(got) != 1 || got[0] != filepath.Base(kept) {
		t.Fatalf("left %v", got)
	}
}

func TestCancelFindsThePartWhenAnotherFileTookTheName(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	target := filepath.Join(node.inboxDir(), "big.bin")
	if err := os.WriteFile(target, []byte("another file"), 0o644); err != nil {
		t.Fatal(err)
	}
	writePart(t, uniqueName(target), "tx-gone")

	if status := postCancel(t, server.URL, target, "tx-gone", "host-1"); status != http.StatusOK {
		t.Fatalf("status %d", status)
	}
	if got := inboxFiles(t, node); len(got) != 1 || got[0] != "big.bin" {
		t.Fatalf("left %v", got)
	}
}

func TestCancelRefusesBadRequests(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	target := filepath.Join(node.inboxDir(), "big.bin")
	writePart(t, target, "tx-1")

	if status := postCancel(t, server.URL, target, "", "host-1"); status != http.StatusBadRequest {
		t.Fatalf("no transaction: %d", status)
	}
	if status := postCancel(t, server.URL, "", "tx-1", "host-1"); status != http.StatusBadRequest {
		t.Fatalf("no target: %d", status)
	}
	if status := postCancel(t, server.URL, "/etc/hosts", "tx-1", "host-1"); status != http.StatusForbidden {
		t.Fatalf("outside: %d", status)
	}
	if status := postCancel(t, server.URL, target, "tx-1", "stranger"); status != http.StatusForbidden {
		t.Fatalf("stranger: %d", status)
	}
	resp, err := http.Get(server.URL + "/api/v1/files/upload-cancel?from=host-1")
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusMethodNotAllowed {
		t.Fatalf("GET: %d", resp.StatusCode)
	}
	if got := inboxFiles(t, node); len(got) != 1 {
		t.Fatalf("left %v", got)
	}
}

func TestACancelledTransferIsRefusedAfterwards(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	target := filepath.Join(node.inboxDir(), "big.bin")
	if status := postCancel(t, server.URL, target, "tx-gone", "host-1"); status != http.StatusOK {
		t.Fatalf("status %d", status)
	}
	if status := postTxUpload(t, server.URL, target, "tx-gone", false, []byte("late"), 0); status != http.StatusGone {
		t.Fatalf("late upload: %d", status)
	}
	if status := postTxUpload(t, server.URL, target, "tx-new", false, []byte("new"), 0); status != http.StatusCreated {
		t.Fatalf("new upload: %d", status)
	}
	if got := inboxFiles(t, node); len(got) != 1 || got[0] != "big.bin" {
		t.Fatalf("left %v", got)
	}
}

func TestBytesStillArrivingWhenTheCancelLandsAreRemoved(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	target := filepath.Join(node.inboxDir(), "live.bin")
	data := bytes.Repeat([]byte{3}, 200_000)
	q := url.Values{"targetPath": {target}, "from": {"host-1"}, "txId": {"tx-live"}, "totalSize": {strconv.Itoa(len(data))}, "sha256": {sha256Hex(data)}}
	reader, writer := io.Pipe()
	defer writer.Close()
	done := make(chan int, 1)
	go func() {
		resp, err := http.Post(server.URL+"/api/v1/files/upload?"+q.Encode(), "application/octet-stream", reader)
		if err != nil {
			done <- 0
			return
		}
		resp.Body.Close()
		done <- resp.StatusCode
	}()
	if _, err := writer.Write(data[:100_000]); err != nil {
		t.Fatal(err)
	}
	deadline := time.Now().Add(10 * time.Second)
	for len(inboxFiles(t, node)) == 0 && time.Now().Before(deadline) {
		time.Sleep(5 * time.Millisecond)
	}
	if status := postCancel(t, server.URL, target, "tx-live", "host-1"); status != http.StatusOK {
		t.Fatalf("status %d", status)
	}
	_, _ = writer.Write(data[100_000:])
	writer.Close()
	if status := <-done; status != http.StatusGone {
		t.Fatalf("live upload: %d", status)
	}
	if got := inboxFiles(t, node); len(got) != 0 {
		t.Fatalf("left %s", strings.Join(got, ", "))
	}
}
