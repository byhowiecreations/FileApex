package main

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"mime"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"
)

func (n *Node) serve() error {
	if err := n.serveHTTP(); err != nil {
		return err
	}
	n.serveTLS()
	n.serveHello()
	return nil
}

func (n *Node) serveHTTP() error {
	n.mu.Lock()
	defer n.mu.Unlock()
	if n.httpServer != nil {
		return nil
	}
	ln, err := net.Listen("tcp", fmt.Sprintf(":%d", n.port))
	if err != nil {
		if errors.Is(err, syscall.EADDRINUSE) {
			return fmt.Errorf("port %d is already in use on this host. Set FILEAPEX_PORT to a free port and publish that same port and the next one (-p N-N+1:N-N+1): %w", n.port, err)
		}
		return fmt.Errorf("listen on TCP %d: %w", n.port, err)
	}
	tcp, ok := ln.Addr().(*net.TCPAddr)
	if !ok {
		ln.Close()
		return fmt.Errorf("unexpected listen address %s", ln.Addr())
	}
	n.port = tcp.Port
	if err := writeJSONFile(filepath.Join(n.dataDir, defaultPortFile), n.defaultPort); err != nil {
		log.Printf("Could not save the port: %v", err)
	}
	srv := &http.Server{
		Handler:           n.guard(n.routes(), false),
		ReadHeaderTimeout: 30 * time.Second,
		IdleTimeout:       idleConnectionTimeout,
	}
	n.httpServer = srv
	go func() {
		err := srv.Serve(ln)
		if err != nil && !errors.Is(err, http.ErrServerClosed) {
			log.Printf("HTTP server stopped: %v", err)
		}
	}()
	log.Printf("File API listening on %s", ln.Addr())
	return nil
}

func (n *Node) shutdown(timeout time.Duration) {
	n.mu.Lock()
	srv := n.httpServer
	hello := n.helloConn
	n.helloConn = nil
	n.mu.Unlock()
	if hello != nil {
		_ = hello.Close()
	}
	if srv == nil {
		return
	}
	if timeout <= 0 {
		timeout = 2 * time.Second
	}
	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()
	_ = srv.Shutdown(ctx)
	n.shutdownTLS(timeout)
}

func (n *Node) routes() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/api/v1/health", n.handleHealth)
	mux.HandleFunc("/api/v1/identity", n.handleIdentity)
	mux.HandleFunc("/api/v1/membership/chain", n.handleChain)
	mux.HandleFunc("/api/v1/membership/chain/join", n.handleChainJoin)
	mux.HandleFunc("/api/v1/identity/rename", n.handleRename)
	mux.HandleFunc("/api/v1/files/capabilities", n.handleCapabilities)
	mux.HandleFunc("/api/v1/files/list", n.handleList)
	mux.HandleFunc("/api/v1/files/stream", n.handleStream)
	mux.HandleFunc("/api/v1/files/digest", n.handleDigest)
	mux.HandleFunc("/api/v1/files/resume", n.handleResume)
	mux.HandleFunc("/api/v1/files/upload", n.handleUpload)
	mux.HandleFunc("/api/v1/files/upload-cancel", n.handleUploadCancel)
	mux.HandleFunc("/api/v1/files/mkdir", n.handleMkdir)
	mux.HandleFunc("/api/v1/files/delete", n.handleDelete)
	mux.HandleFunc("/api/v1/diagnostics", n.handleDiagnostics)
	mux.HandleFunc("/api/v1/tls/pin", n.handleTLSPin)
	mux.HandleFunc("/api/v1/clipboard/status", n.handleClipboardStatus)
	mux.HandleFunc("/api/v1/clipboard/send", n.handleClipboardSend)
	return mux
}

func (n *Node) handleHealth(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "open") {
		return
	}
	// A paired peer that proved who it is gets this node's chain state and may show its own; a stranger gets nothing.
	if caller, _, ok := n.chainCaller(r); ok && n.onRoster(caller) && !n.tls.isRevoked(caller) {
		w.Header().Set(chainStateHeader, n.ownChainState().encode())
		if shown, ok := parseChainState(r.URL.Query().Get("cs")); ok {
			n.watch.observe(caller, shown)
		}
	}
	writeText(w, http.StatusOK, "ok")
}

func (n *Node) handleIdentity(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "open") {
		return
	}
	state := n.selfState()
	// Only a peer that presented its pinned TLS certificate learns the hardware and the shared folder.
	if r.TLS == nil {
		state = strangerIdentity(state)
	}
	writeJSON(w, http.StatusOK, state)
}

func strangerIdentity(state nodeState) nodeState {
	state.IPAddress = ""
	state.LastKnownIP = ""
	state.Platform = ""
	state.OS = ""
	state.DeviceMake = ""
	state.DeviceModel = ""
	state.RootPath = "/"
	return state
}

func (n *Node) handleCapabilities(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "peer") {
		return
	}
	// Single-stream uploads cover backup copies, including large files.
	writeJSON(w, http.StatusOK, map[string]bool{
		"rangedStream":    false,
		"segmentedUpload": false,
		"backupSync":      true,
		"digest":          true,
	})
}

func (n *Node) handleRename(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "peer") {
		return
	}
	body, err := io.ReadAll(io.LimitReader(r.Body, 64<<10))
	if err != nil {
		http.Error(w, "rename_failed", http.StatusBadRequest)
		return
	}
	var req struct {
		DeviceName string `json:"deviceName"`
	}
	if err := json.Unmarshal(body, &req); err != nil {
		http.Error(w, "rename_failed", http.StatusBadRequest)
		return
	}
	name := strings.TrimSpace(req.DeviceName)
	if name == "" {
		http.Error(w, "empty_name", http.StatusBadRequest)
		return
	}
	n.renameSelf(name)
	log.Printf("Device name is now %s", name)
	w.WriteHeader(http.StatusOK)
	go n.announceChain(context.Background())
}

func (n *Node) handleList(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "peer") {
		return
	}
	raw := strings.TrimSpace(r.URL.Query().Get("path"))
	resolved, err := n.resolvePath(raw, true)
	if err != nil {
		http.Error(w, "Path outside shared root", http.StatusForbidden)
		return
	}
	entries, err := os.ReadDir(resolved)
	if err != nil {
		if os.IsNotExist(err) {
			http.NotFound(w, r)
		} else {
			http.Error(w, "list_failed", http.StatusBadRequest)
		}
		return
	}
	items := make([]fileItem, 0, len(entries))
	for _, entry := range entries {
		if isScratch(entry.Name()) {
			continue
		}
		info, err := entry.Info()
		if err != nil {
			continue
		}
		abs := filepath.Join(resolved, entry.Name())
		item := fileItem{
			ID:           abs,
			Name:         entry.Name(),
			AbsolutePath: abs,
			LastModified: info.ModTime().UnixMilli(),
			IsDirectory:  entry.IsDir(),
			MimeType:     mimeFor(entry.Name(), entry.IsDir()),
		}
		if !entry.IsDir() {
			item.SizeBytes = info.Size()
		}
		items = append(items, item)
	}
	writeJSON(w, http.StatusOK, items)
}

func (n *Node) handleStream(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "peer") {
		return
	}
	raw := strings.TrimSpace(r.URL.Query().Get("path"))
	if raw == "" {
		http.Error(w, "Missing path", http.StatusBadRequest)
		return
	}
	resolved, err := n.resolvePath(raw, false)
	if err != nil {
		http.Error(w, "Path outside shared root", http.StatusForbidden)
		return
	}
	file, err := os.Open(resolved)
	if err != nil {
		http.NotFound(w, r)
		return
	}
	defer file.Close()
	info, err := file.Stat()
	if err != nil || info.IsDir() {
		http.NotFound(w, r)
		return
	}
	size := info.Size()
	offset := queryInt64(r, "offset")
	if offset < 0 {
		offset = 0
	}
	if offset > size {
		w.Header().Set("Content-Range", fmt.Sprintf("bytes */%d", size))
		w.WriteHeader(http.StatusRequestedRangeNotSatisfiable)
		return
	}
	length := size - offset
	if want := queryInt64(r, "length"); want > 0 && want < length {
		length = want
	}
	partial := offset > 0 || length < size
	w.Header().Set("Accept-Ranges", "bytes")
	w.Header().Set("Content-Type", "application/octet-stream")
	w.Header().Set("Content-Length", strconv.FormatInt(length, 10))
	status := http.StatusOK
	if partial && length > 0 {
		status = http.StatusPartialContent
		w.Header().Set("Content-Range", fmt.Sprintf("bytes %d-%d/%d", offset, offset+length-1, size))
	}
	w.WriteHeader(status)
	if length == 0 {
		return
	}
	if _, err := file.Seek(offset, io.SeekStart); err != nil {
		return
	}
	_, _ = io.CopyN(w, file, length)
}

func (n *Node) handleDigest(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "peer") {
		return
	}
	raw := strings.TrimSpace(r.URL.Query().Get("path"))
	if raw == "" {
		http.Error(w, "Missing path", http.StatusBadRequest)
		return
	}
	resolved, err := n.resolvePath(raw, false)
	if err != nil {
		http.Error(w, "Path outside shared root", http.StatusForbidden)
		return
	}
	info, err := os.Stat(resolved)
	if err != nil || info.IsDir() {
		http.NotFound(w, r)
		return
	}
	sum, err := fileSHA256(resolved)
	if err != nil {
		http.Error(w, "digest_failed", http.StatusInternalServerError)
		return
	}
	writeText(w, http.StatusOK, sum)
}

func (n *Node) handleResume(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "peer") {
		return
	}
	raw := strings.TrimSpace(r.URL.Query().Get("targetPath"))
	if raw == "" {
		http.Error(w, "Missing targetPath", http.StatusBadRequest)
		return
	}
	resolved, err := n.resolvePath(raw, false)
	if err != nil {
		http.Error(w, "Path outside shared root", http.StatusForbidden)
		return
	}
	expected := queryInt64(r, "expectedSize")
	tx := strings.TrimSpace(r.URL.Query().Get("txId"))
	sender := requestSender(r)
	backup := r.URL.Query().Get("backup") == "1"
	// A backup replaces the file at the preferred path, so its part sits beside that file.
	// Any other upload lands at the first free numbered name, and only that name's part counts.
	finalPath := resolved
	if !backup {
		finalPath = uniqueName(resolved)
	}
	part := partPathForTx(finalPath, tx)
	key := uploadTurnKey(sender, tx, part)
	if tx == "" && n.uploadTurns.taken(key) {
		// Someone is writing this part. Without an id nobody can tell whether it is this sender, so it is left alone.
		arrived := fileSize(part)
		if arrived >= expected {
			arrived = 0
		}
		writeJSON(w, http.StatusOK, map[string]any{"offset": arrived, "complete": false})
		return
	}
	turn := n.uploadTurns.take(key, tx != "")
	defer turn.release()
	if entry, ok := n.findCompleted(tx, sender, expected); ok {
		writeJSON(w, http.StatusOK, map[string]any{"offset": entry.Size, "complete": true})
		return
	}
	onDisk := fileSize(part)
	if expected > 0 && onDisk > expected {
		writeJSON(w, http.StatusOK, map[string]any{"offset": int64(0), "complete": false})
		return
	}
	if expected > 0 && onDisk == expected {
		// A part of the right length is only a file once its bytes match the sender's hash.
		want := strings.TrimSpace(r.URL.Query().Get("sha256"))
		actual, hashErr := fileSHA256(part)
		if want == "" || hashErr != nil || !strings.EqualFold(actual, want) {
			_ = os.Remove(part)
			writeJSON(w, http.StatusOK, map[string]any{"offset": int64(0), "complete": false})
			return
		}
		if _, err := n.storeUpload(part, finalPath, backup, tx, sender, onDisk, queryInt64(r, "mtime")); errors.Is(err, errUploadCancelled) {
			http.Error(w, cancelledUploadBody, http.StatusGone)
			return
		} else if err != nil {
			http.Error(w, "resume_failed", http.StatusInternalServerError)
			return
		}
		writeJSON(w, http.StatusOK, map[string]any{"offset": onDisk, "complete": true})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"offset": onDisk, "complete": false})
}

func (n *Node) handleUpload(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	sender := requestSender(r)
	if !n.pass(w, r, "peer") {
		return
	}
	raw := strings.TrimSpace(r.URL.Query().Get("targetPath"))
	if raw == "" {
		http.Error(w, "Missing targetPath", http.StatusBadRequest)
		return
	}
	resolved, err := n.resolvePath(raw, false)
	if err != nil {
		http.Error(w, "Path outside shared root", http.StatusForbidden)
		return
	}
	if strings.TrimSpace(r.URL.Query().Get("sha256")) == "" {
		http.Error(w, "sha256_required", http.StatusBadRequest)
		return
	}
	if !hasRoomFor(filepath.Dir(resolved), incomingBytes(r)) {
		http.Error(w, "insufficient_storage", http.StatusInsufficientStorage)
		return
	}
	tx := strings.TrimSpace(r.URL.Query().Get("txId"))
	totalSize := queryInt64(r, "totalSize")
	if entry, ok := n.findCompleted(tx, sender, totalSize); ok {
		_, _ = io.Copy(io.Discard, n.uploadBody(w, r))
		log.Printf("Upload already stored tx=%s file=%s", tx, filepath.Base(entry.FinalPath))
		writeText(w, http.StatusCreated, "ok")
		return
	}
	offset := queryInt64(r, "offset")
	if offset < 0 {
		offset = 0
	}
	// Folder backup (backup=1) replaces an older copy in place; every other upload is numbered.
	backup := r.URL.Query().Get("backup") == "1"
	finalPath := resolved
	if !backup {
		finalPath = uniqueName(resolved)
	}
	// One part per transaction: a retry resumes its own bytes, a different upload of the
	// same name never writes into it. Uploads with no transaction keep the shared path.
	part := partPathForTx(finalPath, tx)
	turn := n.uploadTurns.take(uploadTurnKey(sender, tx, part), tx != "")
	defer turn.release()
	if entry, ok := n.findCompleted(tx, sender, totalSize); ok {
		_, _ = io.Copy(io.Discard, n.uploadBody(w, r))
		log.Printf("Upload already stored tx=%s file=%s", tx, filepath.Base(entry.FinalPath))
		writeText(w, http.StatusCreated, "ok")
		return
	}
	n.uploadMu.Lock()
	if n.cancelledUploads.has(sender, tx) {
		n.uploadMu.Unlock()
		http.Error(w, cancelledUploadBody, http.StatusGone)
		return
	}
	if err := os.MkdirAll(filepath.Dir(finalPath), 0o755); err != nil {
		n.uploadMu.Unlock()
		http.Error(w, "upload_failed", http.StatusInternalServerError)
		return
	}
	partFile, err := os.OpenFile(part, os.O_CREATE|os.O_RDWR, 0o644)
	if err != nil {
		n.uploadMu.Unlock()
		http.Error(w, "upload_failed", http.StatusInternalServerError)
		return
	}
	info, err := partFile.Stat()
	if err != nil {
		partFile.Close()
		n.uploadMu.Unlock()
		http.Error(w, "upload_failed", http.StatusInternalServerError)
		return
	}
	if offset > info.Size() {
		partFile.Close()
		n.uploadMu.Unlock()
		http.Error(w, "resume_offset_invalid", http.StatusBadRequest)
		return
	}
	if err := partFile.Truncate(offset); err != nil {
		partFile.Close()
		n.uploadMu.Unlock()
		http.Error(w, "upload_failed", http.StatusInternalServerError)
		return
	}
	if _, err := partFile.Seek(offset, io.SeekStart); err != nil {
		partFile.Close()
		n.uploadMu.Unlock()
		http.Error(w, "upload_failed", http.StatusInternalServerError)
		return
	}
	n.uploadMu.Unlock()

	received, copyErr := turn.receive(partFile, n.uploadBody(w, r))
	_ = partFile.Sync()
	_ = partFile.Close()
	if n.dropIfCancelled(sender, tx, part) {
		http.Error(w, cancelledUploadBody, http.StatusGone)
		return
	}
	if errors.Is(copyErr, errUploadSuperseded) {
		log.Printf("Upload continued by a newer request file=%s", filepath.Base(part))
		http.Error(w, "upload_superseded", http.StatusConflict)
		return
	}
	total := offset + received
	session := r.ContentLength
	complete := false
	switch {
	case copyErr != nil:
		complete = false
	case received <= 0 && offset == 0:
		complete = false
	case totalSize > 0:
		complete = total == totalSize
	case session >= 0:
		complete = received == session
	default:
		complete = received > 0
	}
	if !complete {
		if total <= 0 {
			_ = os.Remove(part)
		}
		reason := "upload_incomplete"
		if total <= 0 {
			reason = "upload_empty"
		}
		log.Printf("Upload paused file=%s offset=%d received=%d reason=%s", filepath.Base(part), offset, received, reason)
		http.Error(w, reason, http.StatusBadRequest)
		return
	}
	expectedSum := strings.TrimSpace(r.URL.Query().Get("sha256"))
	actualSum, hashErr := fileSHA256(part)
	if expectedSum != "" && (hashErr != nil || !strings.EqualFold(actualSum, expectedSum)) {
		log.Printf("Upload checksum mismatch expected=%s got=%s", expectedSum, actualSum)
		// A part that fails its hash is useless to resume: drop it so the retry starts clean.
		_ = os.Remove(part)
		http.Error(w, "checksum_mismatch", http.StatusBadRequest)
		return
	}
	dest, renameErr := n.storeUpload(part, finalPath, backup, tx, sender, total, queryInt64(r, "mtime"))
	if errors.Is(renameErr, errUploadCancelled) {
		http.Error(w, cancelledUploadBody, http.StatusGone)
		return
	}
	if renameErr != nil {
		cause := renameErr
		if linkErr, ok := renameErr.(*os.LinkError); ok {
			cause = linkErr.Err
		}
		log.Printf("Could not finish upload %s: %v", filepath.Base(finalPath), cause)
		http.Error(w, "upload_failed", http.StatusInternalServerError)
		return
	}
	log.Printf("Received %s (%d bytes) from %s", filepath.Base(dest), total, n.peerLabel(sender))
	writeText(w, http.StatusCreated, "ok")
}

func (n *Node) handleMkdir(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "peer") {
		return
	}
	raw := strings.TrimSpace(r.URL.Query().Get("targetPath"))
	if raw == "" {
		http.Error(w, "Missing targetPath", http.StatusBadRequest)
		return
	}
	resolved, err := n.resolvePath(raw, true)
	if err != nil {
		http.Error(w, "Path outside shared root", http.StatusForbidden)
		return
	}
	if err := os.MkdirAll(resolved, 0o755); err != nil {
		http.Error(w, "mkdir_failed", http.StatusInternalServerError)
		return
	}
	writeText(w, http.StatusCreated, "ok")
}

// handleDelete removes a file or folder inside the inbox on behalf of a paired device. There is no
// trash here, so it is permanent; the sender confirms first. Set FILEAPEX_ALLOW_REMOTE_DELETE=0 to refuse.
func (n *Node) handleDelete(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if !n.pass(w, r, "peer") {
		return
	}
	switch strings.ToLower(strings.TrimSpace(os.Getenv("FILEAPEX_ALLOW_REMOTE_DELETE"))) {
	case "0", "false", "no", "off":
		http.Error(w, "remote_delete_disabled", http.StatusForbidden)
		return
	}
	raw := strings.TrimSpace(r.URL.Query().Get("targetPath"))
	if raw == "" {
		http.Error(w, "Missing targetPath", http.StatusBadRequest)
		return
	}
	// allowRoot=false: the inbox itself can never be deleted.
	resolved, err := n.resolvePath(raw, false)
	if err != nil {
		http.Error(w, "Path outside shared root", http.StatusForbidden)
		return
	}
	if err := os.RemoveAll(resolved); err != nil {
		log.Printf("Remote delete failed %s: %v", resolved, err)
		http.Error(w, "delete_failed", http.StatusInternalServerError)
		return
	}
	sender := requestSender(r)
	log.Printf("Deleted %s at the request of %s", resolved, n.peerLabel(sender))
	writeText(w, http.StatusOK, "ok")
}

// idleConnectionTimeout closes a keep-alive connection that has sent no request for this long, so a silent
// peer cannot hold a socket open forever. It does not apply while a request or transfer is running.
const idleConnectionTimeout = 5 * time.Minute

func (n *Node) pass(w http.ResponseWriter, r *http.Request, kind string) bool {
	id := requestSender(r)
	if id != "" && n.tls != nil && n.tls.isRevoked(id) {
		w.Header().Set("X-FileApex-Status", "revoked")
		http.Error(w, "revoked", http.StatusUnauthorized)
		return false
	}
	if kind == "peer" && !n.allowUpload(id) {
		log.Printf("Rejected %s %s from unpaired device %q", r.Method, r.URL.Path, id)
		http.Error(w, "peer_not_paired", http.StatusForbidden)
		return false
	}
	if kind == "peer" && n.peerNeedsUpdate(id) {
		http.Error(w, "peer_update_required", http.StatusUpgradeRequired)
		return false
	}
	if id != "" {
		n.noteContact(id, r.RemoteAddr)
	}
	return true
}

func (n *Node) peerNeedsUpdate(id string) bool {
	n.mu.Lock()
	defer n.mu.Unlock()
	return requiresUpdate(n.peers[id].ClientVersion)
}

func (n *Node) peerLabel(id string) string {
	for _, peer := range n.roster() {
		if peer.DeviceID == id {
			if peer.DeviceName != "" {
				return peer.DeviceName
			}
			break
		}
	}
	if id == "" {
		return "unknown device"
	}
	return id
}

func (n *Node) resolvePath(requested string, allowRoot bool) (string, error) {
	root, err := filepath.Abs(n.inboxDir())
	if err != nil {
		return "", err
	}
	root, err = resolveExisting(root)
	if err != nil {
		return "", err
	}
	requested = strings.TrimSpace(requested)
	// "@inbox/<name>" means "your own receive folder": the receiver decides where that is.
	if requested == "@inbox" || strings.HasPrefix(requested, "@inbox/") || strings.HasPrefix(requested, `@inbox\`) {
		requested = strings.TrimLeft(strings.TrimPrefix(requested, "@inbox"), `/\`)
	}
	var candidate string
	switch {
	case requested == "" || requested == "/" || requested == `\`:
		candidate = root
	case filepath.IsAbs(requested):
		candidate = filepath.Clean(requested)
		if isWindowsFilesystem(root) {
			if rel, err := filepath.Rel(root, candidate); err == nil && !strings.HasPrefix(rel, "..") && rel != "." {
				candidate = filepath.Clean(filepath.Join(root, sanitizeWindowsRelativePath(rel)))
			}
		}
	default:
		if isWindowsFilesystem(root) {
			requested = sanitizeWindowsRelativePath(requested)
		}
		candidate = filepath.Clean(filepath.Join(root, requested))
	}
	resolved, err := resolveExisting(candidate)
	if err != nil {
		return "", err
	}
	if !pathInside(root, resolved) {
		return "", errOutsideRoot
	}
	if !allowRoot && resolved == root {
		return "", errOutsideRoot
	}
	return resolved, nil
}

// resolveExisting evaluates symlinks on the nearest existing ancestor so a
// not-yet-created file is still checked against the real inbox path.
func resolveExisting(path string) (string, error) {
	path = filepath.Clean(path)
	if resolved, err := filepath.EvalSymlinks(path); err == nil {
		return filepath.Clean(resolved), nil
	}
	var suffix []string
	cur := path
	for {
		parent := filepath.Dir(cur)
		if parent == cur {
			return "", errOutsideRoot
		}
		suffix = append([]string{filepath.Base(cur)}, suffix...)
		if resolved, err := filepath.EvalSymlinks(parent); err == nil {
			parts := append([]string{resolved}, suffix...)
			return filepath.Clean(filepath.Join(parts...)), nil
		}
		cur = parent
	}
}

var errOutsideRoot = errors.New("path outside shared root")

func pathInside(root, candidate string) bool {
	rel, err := filepath.Rel(root, candidate)
	if err != nil {
		return false
	}
	return rel == "." || (rel != ".." && !strings.HasPrefix(rel, ".."+string(filepath.Separator)))
}

type fileItem struct {
	ID           string `json:"id"`
	Name         string `json:"name"`
	AbsolutePath string `json:"absolutePath"`
	SizeBytes    int64  `json:"sizeBytes"`
	LastModified int64  `json:"lastModified"`
	IsDirectory  bool   `json:"isDirectory"`
	MimeType     string `json:"mimeType"`
}

func requestSender(r *http.Request) string {
	q := r.URL.Query()
	id := strings.TrimSpace(q.Get("from"))
	if id == "" {
		id = strings.TrimSpace(r.Header.Get("X-FileApex-Device-Id"))
	}
	if id == "" {
		id = strings.TrimSpace(q.Get("senderId"))
	}
	return id
}

func queryInt64(r *http.Request, key string) int64 {
	v, _ := strconv.ParseInt(r.URL.Query().Get(key), 10, 64)
	return v
}

func writeJSON(w http.ResponseWriter, status int, value any) {
	body, err := json.Marshal(value)
	if err != nil {
		http.Error(w, "encode failed", http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Content-Length", strconv.Itoa(len(body)))
	w.WriteHeader(status)
	_, _ = w.Write(body)
}

func writeText(w http.ResponseWriter, status int, text string) {
	body := []byte(text)
	w.Header().Set("Content-Type", "text/plain")
	w.Header().Set("Content-Length", strconv.Itoa(len(body)))
	w.WriteHeader(status)
	_, _ = w.Write(body)
}

func bytesTrim(body []byte) []byte {
	return []byte(strings.TrimSpace(string(body)))
}

func mimeFor(name string, dir bool) string {
	if dir {
		return "inode/directory"
	}
	if t := mime.TypeByExtension(strings.ToLower(filepath.Ext(name))); t != "" {
		return t
	}
	return "application/octet-stream"
}

func isScratch(name string) bool {
	return strings.HasSuffix(name, partSuffix) || strings.Contains(name, ".fileapex-segpart") || strings.HasSuffix(name, ".fileapex-ranges")
}

// partPathForTx names the part file for one transfer. The id comes from a peer, so it is
// cut down to a plain file-name piece beside the target.
func partPathForTx(finalPath, tx string) string {
	key := strings.TrimSpace(tx)
	if len(key) > 64 {
		key = key[:64]
	}
	key = strings.Map(func(r rune) rune {
		if r >= 'a' && r <= 'z' || r >= 'A' && r <= 'Z' || r >= '0' && r <= '9' || r == '-' || r == '_' {
			return r
		}
		return '_'
	}, key)
	if key == "" {
		return finalPath + partSuffix
	}
	return finalPath + "." + key + partSuffix
}

func uniqueName(preferred string) string {
	if _, err := os.Lstat(preferred); err != nil {
		return preferred
	}
	dir := filepath.Dir(preferred)
	name := filepath.Base(preferred)
	for i := 1; i < 10000; i++ {
		candidate := filepath.Join(dir, numberedName(name, i))
		if _, err := os.Lstat(candidate); err != nil {
			return candidate
		}
	}
	return preferred
}

func numberedName(fileName string, index int) string {
	dot := strings.LastIndex(fileName, ".")
	if dot <= 0 {
		return fmt.Sprintf("%s (%d)", fileName, index)
	}
	return fmt.Sprintf("%s (%d)%s", fileName[:dot], index, fileName[dot:])
}

func fileSize(path string) int64 {
	info, err := os.Stat(path)
	if err != nil || info.IsDir() {
		return 0
	}
	if info.Size() < 0 {
		return 0
	}
	return info.Size()
}

// fileSHA256 is the whole-file hash a sender sends as `sha256`, lower-case hex.
func fileSHA256(path string) (string, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer f.Close()
	h := sha256.New()
	if _, err := io.Copy(h, f); err != nil {
		return "", err
	}
	return hex.EncodeToString(h.Sum(nil)), nil
}
