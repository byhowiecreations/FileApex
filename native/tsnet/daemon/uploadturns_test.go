package main

import (
	"bytes"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"sync"
	"testing"
	"time"
)

func uploadServer(t *testing.T) (*Node, *httptest.Server) {
	t.Helper()
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	t.Cleanup(server.Close)
	return node, server
}

func pattern(size, seed int) []byte {
	out := make([]byte, size)
	for i := range out {
		out[i] = byte(i * seed % 251)
	}
	return out
}

func inboxNames(t *testing.T, node *Node) []string {
	t.Helper()
	entries, err := os.ReadDir(node.inboxDir())
	if err != nil {
		t.Fatal(err)
	}
	names := []string{}
	for _, e := range entries {
		names = append(names, e.Name())
	}
	return names
}

// stalledUpload sends the first sent bytes and then goes quiet, like a connection that died. The answer arrives on the channel.
func stalledUpload(t *testing.T, node *Node, base, target, tx string, body []byte, sent int) <-chan int {
	t.Helper()
	q := url.Values{"targetPath": {target}, "from": {"host-1"}, "totalSize": {strconv.Itoa(len(body))}, "sha256": {sha256Hex(body)}}
	if tx != "" {
		q.Set("txId", tx)
	}
	reader, writer := io.Pipe()
	t.Cleanup(func() { _ = writer.Close() })
	req, err := http.NewRequest(http.MethodPost, base+"/api/v1/files/upload?"+q.Encode(), reader)
	if err != nil {
		t.Fatal(err)
	}
	req.ContentLength = int64(len(body))
	answer := make(chan int, 1)
	go func() {
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			answer <- 0
			return
		}
		resp.Body.Close()
		answer <- resp.StatusCode
	}()
	if _, err := writer.Write(body[:sent]); err != nil {
		t.Fatal(err)
	}
	part := partPathForTx(target, tx)
	for end := time.Now().Add(5 * time.Second); fileSize(part) < int64(sent); time.Sleep(5 * time.Millisecond) {
		if time.Now().After(end) {
			t.Fatalf("only %d bytes arrived", fileSize(part))
		}
	}
	return answer
}

func waitAnswer(t *testing.T, answer <-chan int) int {
	t.Helper()
	select {
	case status := <-answer:
		return status
	case <-time.After(5 * time.Second):
		t.Fatal("the request was never answered")
		return 0
	}
}

func TestARetryTakesOverFromARequestThatStalled(t *testing.T) {
	node, server := uploadServer(t)
	target := filepath.Join(node.inboxDir(), "a.bin")
	body := pattern(100_000, 7)
	first := stalledUpload(t, node, server.URL, target, "tx-1", body, 40_000)

	if status := postTxUpload(t, server.URL, target, "tx-1", false, body, 0); status != http.StatusCreated {
		t.Fatalf("retry = %d", status)
	}
	if status := waitAnswer(t, first); status != http.StatusConflict && status != 0 {
		t.Fatalf("the request that lost its turn = %d", status)
	}
	if got, err := os.ReadFile(target); err != nil || !bytes.Equal(got, body) {
		t.Fatalf("stored file is wrong (%v)", err)
	}
	if names := inboxNames(t, node); len(names) != 1 {
		t.Fatalf("inbox = %v", names)
	}
}

func TestAskingWhereToResumeStopsTheStalledRequest(t *testing.T) {
	node, server := uploadServer(t)
	target := filepath.Join(node.inboxDir(), "a.bin")
	body := pattern(100_000, 7)
	first := stalledUpload(t, node, server.URL, target, "tx-1", body, 40_000)

	got := resumeOffsetWithHash(t, server.URL, target, "tx-1", false, int64(len(body)), sha256Hex(body))
	if got["offset"] != float64(40_000) || got["complete"] != false {
		t.Fatalf("resume = %+v", got)
	}
	if status := waitAnswer(t, first); status != http.StatusConflict && status != 0 {
		t.Fatalf("stalled request = %d", status)
	}
}

func TestSimultaneousRequestsForOneTransferLeaveOneWholeFile(t *testing.T) {
	node, server := uploadServer(t)
	target := filepath.Join(node.inboxDir(), "a.bin")
	body := pattern(4_000_000, 7)
	statuses := make([]int, 6)
	var wg sync.WaitGroup
	for i := range statuses {
		wg.Add(1)
		go func() {
			defer wg.Done()
			q := url.Values{"targetPath": {target}, "from": {"host-1"}, "txId": {"tx-1"}, "totalSize": {strconv.Itoa(len(body))}, "sha256": {sha256Hex(body)}}
			resp, err := http.Post(server.URL+"/api/v1/files/upload?"+q.Encode(), "application/octet-stream", bytes.NewReader(body))
			if err != nil {
				return // the receiver may close on the one that lost its turn
			}
			resp.Body.Close()
			statuses[i] = resp.StatusCode
		}()
	}
	wg.Wait()
	stored := 0
	for _, status := range statuses {
		if status == http.StatusCreated {
			stored++
		} else if status != http.StatusConflict && status != 0 {
			t.Fatalf("statuses = %v", statuses)
		}
	}
	if stored == 0 {
		t.Fatalf("statuses = %v", statuses)
	}
	if names := inboxNames(t, node); len(names) != 1 || names[0] != "a.bin" {
		t.Fatalf("inbox = %v", names)
	}
	if got, err := os.ReadFile(target); err != nil || !bytes.Equal(got, body) {
		t.Fatalf("stored file is wrong (%v)", err)
	}
}

func TestTwoFilesOfOneNameWithoutAnIDAreBothStored(t *testing.T) {
	node, server := uploadServer(t)
	target := filepath.Join(node.inboxDir(), "a.bin")
	bodies := [][]byte{pattern(4_000_000, 3), pattern(4_000_000, 5)}
	statuses := make([]int, len(bodies))
	var wg sync.WaitGroup
	for i, body := range bodies {
		wg.Add(1)
		go func() {
			defer wg.Done()
			statuses[i] = postTxUpload(t, server.URL, target, "", false, body, 0)
		}()
	}
	wg.Wait()
	if statuses[0] != http.StatusCreated || statuses[1] != http.StatusCreated {
		t.Fatalf("statuses = %v", statuses)
	}
	stored := map[string]bool{}
	for _, name := range inboxNames(t, node) {
		sum, err := fileSHA256(filepath.Join(node.inboxDir(), name))
		if err != nil {
			t.Fatal(err)
		}
		stored[sum] = true
	}
	if len(stored) != 2 || !stored[sha256Hex(bodies[0])] || !stored[sha256Hex(bodies[1])] {
		t.Fatalf("inbox = %v", inboxNames(t, node))
	}
}

func TestASilentSenderIsLetGoAndWhatArrivedIsKept(t *testing.T) {
	node, server := uploadServer(t)
	node.uploadIdle = 200 * time.Millisecond
	target := filepath.Join(node.inboxDir(), "a.bin")
	first := stalledUpload(t, node, server.URL, target, "tx-1", pattern(100_000, 7), 40_000)
	if status := waitAnswer(t, first); status != http.StatusBadRequest && status != 0 {
		t.Fatalf("silent upload = %d", status)
	}
	if size := fileSize(partPathForTx(target, "tx-1")); size != 40_000 {
		t.Fatalf("part = %d bytes", size)
	}
}

func TestAFileFinishedByTheResumeQuestionIsNotStoredAgain(t *testing.T) {
	node, server := uploadServer(t)
	target := filepath.Join(node.inboxDir(), "a.bin")
	body := pattern(4_000, 7)
	if err := os.WriteFile(partPathForTx(target, "tx-1"), body, 0o644); err != nil {
		t.Fatal(err)
	}
	if got := resumeOffsetWithHash(t, server.URL, target, "tx-1", false, 4_000, sha256Hex(body)); got["complete"] != true {
		t.Fatalf("resume = %+v", got)
	}
	if status := postTxUpload(t, server.URL, target, "tx-1", false, body, 0); status != http.StatusCreated {
		t.Fatalf("repeat = %d", status)
	}
	if names := inboxNames(t, node); len(names) != 1 {
		t.Fatalf("inbox = %v", names)
	}
}

func TestACancelAlsoEndsTheRetryAndTheStalledRequestBeforeIt(t *testing.T) {
	node, server := uploadServer(t)
	target := filepath.Join(node.inboxDir(), "a.bin")
	body := pattern(100_000, 7)
	first := stalledUpload(t, node, server.URL, target, "tx-1", body, 40_000)
	if status := postCancel(t, server.URL, target, "tx-1", "host-1"); status != http.StatusOK {
		t.Fatalf("cancel = %d", status)
	}
	if status := postTxUpload(t, server.URL, target, "tx-1", false, body, 0); status != http.StatusGone {
		t.Fatalf("retry = %d", status)
	}
	if status := waitAnswer(t, first); status != http.StatusGone && status != 0 {
		t.Fatalf("stalled request = %d", status)
	}
	if names := inboxNames(t, node); len(names) != 0 {
		t.Fatalf("left %v", names)
	}
}

func TestATransferCancelledDuringItsChecksumIsNotStored(t *testing.T) {
	node := nodeWithHost(t)
	target := filepath.Join(node.inboxDir(), "a.bin")
	part := writePart(t, target, "tx-1")
	node.cancelledUploads.mark("host-1", "tx-1")
	if _, err := node.storeUpload(part, target, false, "tx-1", "host-1", 1000, 0); !errors.Is(err, errUploadCancelled) {
		t.Fatalf("err = %v", err)
	}
	if names := inboxNames(t, node); len(names) != 0 {
		t.Fatalf("left %v", names)
	}
}
