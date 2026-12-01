//go:build linux

package main

import (
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"
	"testing"
)

// These tests need root, as in a container; elsewhere they skip. Dropping root cannot be undone, so each case runs
// in a child process that calls dropPrivileges and reports what it became.
func TestPrivdropHelper(t *testing.T) {
	dir := os.Getenv("FILEAPEX_PRIVDROP_HELPER")
	if dir == "" {
		t.Skip("helper only")
	}
	if err := dropPrivileges(dir); err != nil {
		fmt.Printf("RESULT error=%v\n", err)
		return
	}
	writeErr := os.WriteFile(filepath.Join(dir, "after-drop.txt"), []byte("x"), 0o600)
	wrote := writeErr == nil
	read := true
	var readErr error
	if name := os.Getenv("FILEAPEX_PRIVDROP_READ"); name != "" {
		_, readErr = os.ReadFile(name)
		read = readErr == nil
	}
	fmt.Printf("DETAIL writeErr=%v readErr=%v\n", writeErr, readErr)
	regain := syscall.Setuid(0) == nil
	fmt.Printf("RESULT uid=%d gid=%d groups=%d home=%s wrote=%t read=%t regain=%t\n",
		os.Geteuid(), os.Getegid(), groupCount(), os.Getenv("HOME"), wrote, read, regain)
}

func groupCount() int {
	groups, err := os.Getgroups()
	if err != nil {
		return -1
	}
	return len(groups)
}

func runDrop(t *testing.T, dir string, env ...string) string {
	t.Helper()
	cmd := exec.Command(os.Args[0], "-test.run=^TestPrivdropHelper$", "-test.v")
	cmd.Env = append(os.Environ(), append([]string{"FILEAPEX_PRIVDROP_HELPER=" + dir}, env...)...)
	out, _ := cmd.CombinedOutput()
	for _, line := range strings.Split(string(out), "\n") {
		if strings.HasPrefix(line, "DETAIL ") {
			t.Log(strings.TrimSpace(line))
		}
	}
	for _, line := range strings.Split(string(out), "\n") {
		if strings.HasPrefix(line, "RESULT ") {
			return strings.TrimSpace(line)
		}
	}
	t.Fatalf("no result from the child: %s", out)
	return ""
}

func ownerIDs(t *testing.T, path string) (uint32, uint32) {
	t.Helper()
	st, err := ownerOf(path)
	if err != nil {
		t.Fatal(err)
	}
	return st.Uid, st.Gid
}

// dataDir is a data folder every level of which any user can enter, as /app/data is in the image; t.TempDir sits under a
// folder private to root, which would stop the account the daemon drops to from reaching it.
func dataDir(t *testing.T) string {
	t.Helper()
	parent, err := os.MkdirTemp("", "privdrop")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { os.RemoveAll(parent) })
	if err := os.Chmod(parent, 0o755); err != nil {
		t.Fatal(err)
	}
	dir := filepath.Join(parent, "data")
	if err := os.Mkdir(dir, 0o755); err != nil {
		t.Fatal(err)
	}
	return dir
}

func needRoot(t *testing.T) {
	if os.Geteuid() != 0 {
		t.Skip("needs root, as in a container")
	}
}

func TestRootOwnedFolderIsHandedOverAndRootIsGivenUp(t *testing.T) {
	needRoot(t)
	dir := dataDir(t)
	existing := filepath.Join(dir, "chain_signing.key")
	if err := os.WriteFile(existing, []byte("key"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(filepath.Join(dir, "inbox"), 0o755); err != nil {
		t.Fatal(err)
	}
	got := runDrop(t, dir, "FILEAPEX_PRIVDROP_READ="+existing)
	want := fmt.Sprintf("RESULT uid=%d gid=%d groups=0 home=%s wrote=true read=true regain=false", serviceID, serviceID, dir)
	if got != want {
		t.Fatalf("got %q, want %q", got, want)
	}
	for _, p := range []string{dir, existing, filepath.Join(dir, "inbox")} {
		if uid, gid := ownerIDs(t, p); uid != serviceID || gid != serviceID {
			t.Errorf("%s is owned by %d:%d, want %d:%d", p, uid, gid, serviceID, serviceID)
		}
	}
}

func TestFolderAUserOwnsKeepsItsOwnerAndNothingIsRenamed(t *testing.T) {
	needRoot(t)
	dir := dataDir(t)
	if err := os.Chown(dir, 99, 100); err != nil {
		t.Skipf("cannot chown to 99:100 here: %v", err)
	}
	file := filepath.Join(dir, "tls_key.pem")
	if err := os.WriteFile(file, []byte("k"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.Chown(file, 99, 100); err != nil {
		t.Fatal(err)
	}
	got := runDrop(t, dir, "FILEAPEX_PRIVDROP_READ="+file)
	want := fmt.Sprintf("RESULT uid=99 gid=100 groups=0 home=%s wrote=true read=true regain=false", dir)
	if got != want {
		t.Fatalf("got %q, want %q", got, want)
	}
	if uid, gid := ownerIDs(t, file); uid != 99 || gid != 100 {
		t.Errorf("an existing file was re-owned to %d:%d", uid, gid)
	}
}

func TestRootOwnedFilesInAFolderAUserOwnsAreHandedToThatUser(t *testing.T) {
	needRoot(t)
	dir := dataDir(t)
	if err := os.Chown(dir, 1000, 100); err != nil {
		t.Skipf("cannot chown to 1000:100 here: %v", err)
	}
	identity := filepath.Join(dir, "identity.json")
	if err := os.WriteFile(identity, []byte("id"), 0o600); err != nil {
		t.Fatal(err)
	}
	nested := filepath.Join(dir, "inbox", "backup.bin")
	if err := os.MkdirAll(filepath.Dir(nested), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(nested, []byte("data"), 0o600); err != nil {
		t.Fatal(err)
	}
	other := filepath.Join(dir, "someone-elses.txt")
	if err := os.WriteFile(other, []byte("theirs"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.Chown(other, 500, 500); err != nil {
		t.Fatal(err)
	}
	got := runDrop(t, dir, "FILEAPEX_PRIVDROP_READ="+identity)
	want := fmt.Sprintf("RESULT uid=1000 gid=100 groups=0 home=%s wrote=true read=true regain=false", dir)
	if got != want {
		t.Fatalf("got %q, want %q", got, want)
	}
	for _, p := range []string{identity, filepath.Dir(nested), nested} {
		if uid, gid := ownerIDs(t, p); uid != 1000 || gid != 100 {
			t.Errorf("%s is owned by %d:%d, want 1000:100", p, uid, gid)
		}
	}
	if uid, gid := ownerIDs(t, other); uid != 500 || gid != 500 {
		t.Errorf("a file another user owns was re-owned to %d:%d", uid, gid)
	}
}

func TestALinkInsideTheFolderIsRenamedItselfNeverItsTarget(t *testing.T) {
	needRoot(t)
	outside := filepath.Join(t.TempDir(), "outside.txt")
	if err := os.WriteFile(outside, []byte("not ours"), 0o600); err != nil {
		t.Fatal(err)
	}
	beforeUID, beforeGID := ownerIDs(t, outside)
	dir := dataDir(t)
	if err := os.Symlink(outside, filepath.Join(dir, "link")); err != nil {
		t.Fatal(err)
	}
	if got := runDrop(t, dir); !strings.Contains(got, "regain=false") {
		t.Fatalf("unexpected result %q", got)
	}
	if uid, gid := ownerIDs(t, outside); uid != beforeUID || gid != beforeGID {
		t.Errorf("the link target was re-owned to %d:%d", uid, gid)
	}
}

func TestStayingRootIsAnExplicitChoice(t *testing.T) {
	needRoot(t)
	got := runDrop(t, dataDir(t), "FILEAPEX_RUN_AS_ROOT=1")
	if !strings.Contains(got, "uid=0 ") || !strings.Contains(got, "regain=true") {
		t.Fatalf("got %q", got)
	}
}
