package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"testing"
)

func resumeOffset(t *testing.T, base, target, tx string, backup bool, expected int64) map[string]any {
	t.Helper()
	return resumeOffsetWithHash(t, base, target, tx, backup, expected, "")
}

func resumeOffsetWithHash(t *testing.T, base, target, tx string, backup bool, expected int64, sha string) map[string]any {
	t.Helper()
	q := url.Values{}
	if sha != "" {
		q.Set("sha256", sha)
	}
	q.Set("targetPath", target)
	q.Set("from", "host-1")
	q.Set("expectedSize", strconv.FormatInt(expected, 10))
	if tx != "" {
		q.Set("txId", tx)
	}
	if backup {
		q.Set("backup", "1")
	}
	resp, err := http.Get(base + "/api/v1/files/resume?" + q.Encode())
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	var out map[string]any
	if err := json.NewDecoder(resp.Body).Decode(&out); err != nil {
		t.Fatal(err)
	}
	return out
}

func postTxUpload(t *testing.T, base, target, tx string, backup bool, body []byte, offset int64) int {
	t.Helper()
	q := url.Values{}
	q.Set("targetPath", target)
	q.Set("from", "host-1")
	if tx != "" {
		q.Set("txId", tx)
	}
	if backup {
		q.Set("backup", "1")
	}
	if offset > 0 {
		q.Set("offset", strconv.FormatInt(offset, 10))
	}
	q.Set("totalSize", strconv.FormatInt(offset+int64(len(body)), 10))
	sum := sha256.Sum256(body)
	if offset == 0 {
		q.Set("sha256", hex.EncodeToString(sum[:]))
	}
	req, err := http.NewRequest(http.MethodPost, base+"/api/v1/files/upload?"+q.Encode(), bytes.NewReader(body))
	if err != nil {
		t.Fatal(err)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	_, _ = io.Copy(io.Discard, resp.Body)
	return resp.StatusCode
}

func TestResumeWithBackupLooksAtTheFileBeingReplaced(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()

	target := filepath.Join(node.inboxDir(), "report.txt")
	if err := os.WriteFile(target, bytes.Repeat([]byte{1}, 900), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(partPathForTx(target, "tx-backup"), bytes.Repeat([]byte{7}, 1500), 0o644); err != nil {
		t.Fatal(err)
	}

	backup := resumeOffset(t, server.URL, target, "tx-backup", true, 4000)
	if backup["offset"] != float64(1500) || backup["complete"] != false {
		t.Fatalf("backup resume = %+v", backup)
	}
	fresh := resumeOffset(t, server.URL, target, "tx-backup", false, 4000)
	if fresh["offset"] != float64(0) || fresh["complete"] != false {
		t.Fatalf("fresh resume = %+v", fresh)
	}
}

func TestSameNameUploadsWithDifferentTransactionsDoNotShareAPart(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()

	target := filepath.Join(node.inboxDir(), "same.bin")
	first := bytes.Repeat([]byte{11}, 300_000)
	second := bytes.Repeat([]byte{77}, 300_000)

	statuses := make([]int, 2)
	var wg sync.WaitGroup
	for i, body := range [][]byte{first, second} {
		wg.Add(1)
		go func() {
			defer wg.Done()
			tx := "tx-a"
			if i == 1 {
				tx = "tx-b"
			}
			statuses[i] = postTxUpload(t, server.URL, target, tx, false, body, 0)
		}()
	}
	wg.Wait()
	for _, status := range statuses {
		if status != http.StatusCreated {
			t.Fatalf("statuses = %v", statuses)
		}
	}
	got := map[string]bool{}
	for _, name := range []string{"same.bin", "same (1).bin"} {
		body, err := os.ReadFile(filepath.Join(node.inboxDir(), name))
		if err != nil {
			t.Fatal(err)
		}
		got[string(body)] = true
	}
	if !got[string(first)] || !got[string(second)] {
		t.Fatalf("arrived contents do not match both uploads")
	}
}

func TestPartPathForTxStaysBesideTheTarget(t *testing.T) {
	target := filepath.Join(string(filepath.Separator), "inbox", "photo.jpg")
	hostile := partPathForTx(target, "../../evil")
	if filepath.Dir(hostile) != filepath.Dir(target) {
		t.Fatalf("hostile part path escaped: %s", hostile)
	}
	if partPathForTx(target, "") != target+partSuffix {
		t.Fatalf("no transaction must keep the shared part path")
	}
	if partPathForTx(target, "tx-a") == partPathForTx(target, "tx-b") {
		t.Fatalf("different transactions share a part path")
	}
}

func sha256Hex(b []byte) string {
	sum := sha256.Sum256(b)
	return hex.EncodeToString(sum[:])
}

func TestResumeDropsAFullLengthPartWhoseBytesAreWrong(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	target := filepath.Join(node.inboxDir(), "x.bin")
	part := partPathForTx(target, "tx-1")
	if err := os.WriteFile(part, bytes.Repeat([]byte{9}, 4000), 0o644); err != nil {
		t.Fatal(err)
	}

	got := resumeOffsetWithHash(t, server.URL, target, "tx-1", false, 4000, sha256Hex(bytes.Repeat([]byte{8}, 4000)))

	if got["offset"] != float64(0) || got["complete"] != false {
		t.Fatalf("resume = %+v", got)
	}
	if _, err := os.Stat(target); err == nil {
		t.Fatal("a part with the wrong bytes became the final file")
	}
	if _, err := os.Stat(part); err == nil {
		t.Fatal("the bad part was kept")
	}
}

func TestResumeFinalizesAFullLengthPartWhoseHashMatches(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	target := filepath.Join(node.inboxDir(), "x.bin")
	data := bytes.Repeat([]byte{8}, 4000)
	if err := os.WriteFile(partPathForTx(target, "tx-1"), data, 0o644); err != nil {
		t.Fatal(err)
	}

	got := resumeOffsetWithHash(t, server.URL, target, "tx-1", false, 4000, sha256Hex(data))

	if got["offset"] != float64(4000) || got["complete"] != true {
		t.Fatalf("resume = %+v", got)
	}
	if stored, err := os.ReadFile(target); err != nil || !bytes.Equal(stored, data) {
		t.Fatalf("final file missing or wrong (%v)", err)
	}
}

func TestResumeWithoutAHashNeverFinalizes(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	target := filepath.Join(node.inboxDir(), "x.bin")
	if err := os.WriteFile(partPathForTx(target, "tx-1"), bytes.Repeat([]byte{8}, 4000), 0o644); err != nil {
		t.Fatal(err)
	}

	got := resumeOffset(t, server.URL, target, "tx-1", false, 4000)

	if got["offset"] != float64(0) || got["complete"] != false {
		t.Fatalf("resume = %+v", got)
	}
	if _, err := os.Stat(target); err == nil {
		t.Fatal("a part without a hash became the final file")
	}
}

func TestListingHidesTransferScratchFiles(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	for _, name := range []string{"real.txt", "real.txt.fileapex-part", "big.bin.tx.fileapex-segpart", "big.bin.fileapex-segpart.fileapex-ranges", "other.fileapex-ranges"} {
		if err := os.WriteFile(filepath.Join(node.inboxDir(), name), []byte("x"), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	resp, err := http.Get(server.URL + "/api/v1/files/list?from=host-1&path=" + url.QueryEscape(node.inboxDir()))
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	if !bytes.Contains(raw, []byte("real.txt\"")) || bytes.Contains(raw, []byte("fileapex-part")) || bytes.Contains(raw, []byte("fileapex-segpart")) || bytes.Contains(raw, []byte("fileapex-ranges")) {
		t.Fatalf("listing = %s", raw)
	}
}

func TestDigestRouteReportsTheFileHash(t *testing.T) {
	node := nodeWithHost(t)
	server := httptest.NewServer(node.routes())
	defer server.Close()
	data := bytes.Repeat([]byte{5}, 10_000)
	target := filepath.Join(node.inboxDir(), "d.bin")
	if err := os.WriteFile(target, data, 0o644); err != nil {
		t.Fatal(err)
	}
	resp, err := http.Get(server.URL + "/api/v1/files/digest?from=host-1&path=" + url.QueryEscape(target))
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != http.StatusOK || strings.TrimSpace(string(raw)) != sha256Hex(data) {
		t.Fatalf("status %d body %q", resp.StatusCode, raw)
	}
	caps, err := http.Get(server.URL + "/api/v1/files/capabilities?from=host-1")
	if err != nil {
		t.Fatal(err)
	}
	defer caps.Body.Close()
	body, _ := io.ReadAll(caps.Body)
	if !bytes.Contains(body, []byte(`"digest":true`)) {
		t.Fatalf("capabilities = %s", body)
	}
}
