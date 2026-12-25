package main

import (
	"log"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"time"
)

const (
	// The app reads this answer as "stop, do not retry".
	cancelledUploadBody = "cancelled_by_receiver"
	cancelledUploadTTL  = 10 * time.Minute
)

type uploadKey struct{ sender, tx string }

// cancelledUploads holds transfers their sender gave up on, so bytes still on the way are not kept.
type cancelledUploads map[uploadKey]time.Time

func (c *cancelledUploads) mark(sender, tx string) {
	now := time.Now()
	if *c == nil {
		*c = cancelledUploads{}
	}
	for key, at := range *c {
		if now.Sub(at) > cancelledUploadTTL {
			delete(*c, key)
		}
	}
	(*c)[uploadKey{strings.ToLower(sender), tx}] = now
}

func (c cancelledUploads) has(sender, tx string) bool {
	at, ok := c[uploadKey{strings.ToLower(sender), tx}]
	return ok && time.Since(at) <= cancelledUploadTTL
}

func (n *Node) dropIfCancelled(sender, tx, part string) bool {
	n.uploadMu.Lock()
	defer n.uploadMu.Unlock()
	if !n.cancelledUploads.has(sender, tx) {
		return false
	}
	_ = os.Remove(part)
	return true
}

// handleUploadCancel removes what arrived of a transfer the sender will not resume. A finished file is never touched.
func (n *Node) handleUploadCancel(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "peer") {
		return
	}
	raw := strings.TrimSpace(r.URL.Query().Get("targetPath"))
	tx := strings.TrimSpace(r.URL.Query().Get("txId"))
	if raw == "" || tx == "" {
		http.Error(w, "Missing targetPath or txId", http.StatusBadRequest)
		return
	}
	resolved, err := n.resolvePath(raw, false)
	if err != nil {
		http.Error(w, "Path outside shared root", http.StatusForbidden)
		return
	}
	n.uploadMu.Lock()
	defer n.uploadMu.Unlock()
	n.cancelledUploads.mark(requestSender(r), tx)
	// The part may carry a numbered name, so it is found by its transaction.
	suffix := partPathForTx("", tx)
	entries, err := os.ReadDir(filepath.Dir(resolved))
	if err != nil && !os.IsNotExist(err) {
		log.Printf("Could not clean up a cancelled upload: %v", err)
		http.Error(w, "cancel_failed", http.StatusInternalServerError)
		return
	}
	for _, entry := range entries {
		if entry.Type().IsRegular() && strings.HasSuffix(entry.Name(), suffix) {
			_ = os.Remove(filepath.Join(filepath.Dir(resolved), entry.Name()))
		}
	}
	writeText(w, http.StatusOK, "ok")
}
