package main

import (
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strconv"
	"strings"
	"testing"
)

func TestHasRoomForSmallAndHugeUploads(t *testing.T) {
	dir := t.TempDir()
	if !hasRoomFor(dir+"/new/deeper", 1024) {
		t.Fatal("a small upload must fit")
	}
	if hasRoomFor(dir, 1<<62) {
		t.Fatal("an upload larger than the volume must not fit")
	}
}

func TestIncomingBytesFallsBackToTheAnnouncedTotalForChunkedBodies(t *testing.T) {
	chunked := httptest.NewRequest(http.MethodPost, "/api/v1/files/upload?totalSize=1000&offset=400", io.NopCloser(strings.NewReader("x")))
	if chunked.ContentLength != -1 {
		t.Fatalf("test needs a chunked request, got %d", chunked.ContentLength)
	}
	if got := incomingBytes(chunked); got != 600 {
		t.Fatalf("chunked incoming = %d, want 600", got)
	}
	sized := httptest.NewRequest(http.MethodPost, "/api/v1/files/upload?totalSize=1000", strings.NewReader("abc"))
	if got := incomingBytes(sized); got != 3 {
		t.Fatalf("sized incoming = %d, want 3", got)
	}
}

func TestAChunkedUploadAnnouncingMoreThanTheVolumeIsRefused(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	q := url.Values{}
	q.Set("targetPath", "@inbox/huge.bin")
	q.Set("from", "host-1")
	q.Set("totalSize", strconv.FormatInt(1<<62, 10))
	q.Set("sha256", sha256Hex([]byte("x")))
	req, err := http.NewRequest(http.MethodPost, server.URL+"/api/v1/files/upload?"+q.Encode(), io.NopCloser(strings.NewReader("x")))
	if err != nil {
		t.Fatal(err)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusInsufficientStorage {
		t.Fatalf("status %d", resp.StatusCode)
	}
}
