package main

import (
	"errors"
	"io"
	"log"
	"net/http"
	"os"
	"strings"
	"sync"
	"time"
)

const uploadIdleTimeout = 60 * time.Second

var (
	errUploadSuperseded = errors.New("a newer request took over this upload")
	errUploadCancelled  = errors.New("the sender cancelled this upload")
)

// uploadTurns runs requests for one transfer one after the other. Different transfers never wait for each other.
type uploadTurns struct {
	mu      sync.Mutex
	entries map[string]*uploadTurnEntry
}

type uploadTurnEntry struct {
	gate      sync.Mutex
	users     int
	newest    int
	receiving *uploadBody
}

type uploadTurn struct {
	turns  *uploadTurns
	entry  *uploadTurnEntry
	key    string
	number int
}

// take waits for the transfer. With takeOver an earlier request that is still reading its body stops first: a sender asks
// again only after giving up on it. One that is already checking or storing the file is always waited for.
func (t *uploadTurns) take(key string, takeOver bool) *uploadTurn {
	t.mu.Lock()
	entry := t.entries[key]
	if entry == nil {
		entry = &uploadTurnEntry{}
		if t.entries == nil {
			t.entries = map[string]*uploadTurnEntry{}
		}
		t.entries[key] = entry
	}
	entry.users++
	if takeOver {
		entry.newest++
		if entry.receiving != nil {
			entry.receiving.stop()
		}
	}
	turn := &uploadTurn{turns: t, entry: entry, key: key, number: entry.newest}
	t.mu.Unlock()
	entry.gate.Lock()
	return turn
}

func (t *uploadTurns) taken(key string) bool {
	t.mu.Lock()
	defer t.mu.Unlock()
	return t.entries[key] != nil
}

func (u *uploadTurn) release() {
	u.entry.gate.Unlock()
	u.turns.mu.Lock()
	defer u.turns.mu.Unlock()
	u.entry.users--
	if u.entry.users == 0 {
		delete(u.turns.entries, u.key)
	}
}

// receive copies the body into dst and fails with errUploadSuperseded when a newer request took over.
func (u *uploadTurn) receive(dst io.Writer, body *uploadBody) (int64, error) {
	u.turns.mu.Lock()
	if u.entry.newest != u.number {
		u.turns.mu.Unlock()
		return 0, errUploadSuperseded
	}
	u.entry.receiving = body
	u.turns.mu.Unlock()

	received, err := io.Copy(dst, body)

	u.turns.mu.Lock()
	u.entry.receiving = nil
	u.turns.mu.Unlock()
	if body.finish(err == nil) {
		return received, errUploadSuperseded
	}
	return received, err
}

// uploadBody ends when the sender is silent for too long, and can be stopped from another request.
type uploadBody struct {
	mu      sync.Mutex
	reader  io.Reader
	conn    *http.ResponseController
	idle    time.Duration
	stopped bool
}

func (n *Node) uploadBody(w http.ResponseWriter, r *http.Request) *uploadBody {
	return &uploadBody{reader: r.Body, conn: http.NewResponseController(w), idle: n.uploadIdle}
}

func (b *uploadBody) Read(p []byte) (int, error) {
	b.mu.Lock()
	if b.stopped {
		b.mu.Unlock()
		return 0, errUploadSuperseded
	}
	err := b.conn.SetReadDeadline(time.Now().Add(b.idle))
	b.mu.Unlock()
	if err != nil {
		return 0, err
	}
	return b.reader.Read(p)
}

func (b *uploadBody) stop() {
	b.mu.Lock()
	defer b.mu.Unlock()
	b.stopped = true
	_ = b.conn.SetReadDeadline(time.Unix(1, 0))
}

// finish reports whether the body was stopped. The deadline is lifted only after a whole body, so the connection outlives a
// long checksum. After a broken one it stays, or the server would wait for the missing bytes before it sends the answer.
func (b *uploadBody) finish(whole bool) bool {
	b.mu.Lock()
	defer b.mu.Unlock()
	if whole && !b.stopped {
		_ = b.conn.SetReadDeadline(time.Time{})
	}
	return b.stopped
}

// uploadTurnKey is the transfer, not the part: once a file is stored, a repeated request resolves to the next free name.
func uploadTurnKey(sender, tx, part string) string {
	if tx == "" {
		return part
	}
	return strings.ToLower(sender) + "|" + tx
}

// keepDate gives a received file the date it had on the sending device, in epoch milliseconds. A date that is missing or
// far in the future is left out.
func keepDate(path string, modified int64) {
	if modified <= 0 || modified > time.Now().Add(24*time.Hour).UnixMilli() {
		return
	}
	when := time.UnixMilli(modified)
	if err := os.Chtimes(path, when, when); err != nil {
		log.Printf("Could not keep the date of a received file: %v", errors.Unwrap(err))
	}
}

// storeUpload puts a checked part in place and remembers its transfer.
func (n *Node) storeUpload(part, finalPath string, backup bool, tx, sender string, size, modified int64) (string, error) {
	n.uploadMu.Lock()
	if n.cancelledUploads.has(sender, tx) {
		_ = os.Remove(part)
		n.uploadMu.Unlock()
		return "", errUploadCancelled
	}
	if !backup {
		finalPath = uniqueName(finalPath)
	}
	err := os.Rename(part, finalPath)
	n.uploadMu.Unlock()
	if err != nil {
		return "", err
	}
	keepDate(finalPath, modified)
	if tx != "" {
		n.rememberCompleted(diskTx{TransactionID: tx, SenderID: sender, FinalPath: finalPath, Size: size})
	}
	return finalPath, nil
}
