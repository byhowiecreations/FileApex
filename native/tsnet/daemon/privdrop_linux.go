//go:build linux

package main

import (
	"fmt"
	"io/fs"
	"log"
	"os"
	"path/filepath"
	"strings"
	"syscall"
)

// dropPrivileges gives up root before the daemon reads or writes any state. The container starts as root only so an
// existing volume can be handed to the service account once; after this call no root rights are left in the process.
func dropPrivileges(dataDir string) error {
	if os.Geteuid() != 0 {
		return nil
	}
	if wantsToStayRoot(os.Getenv("FILEAPEX_RUN_AS_ROOT")) {
		log.Printf("Staying root because FILEAPEX_RUN_AS_ROOT is set.")
		return nil
	}
	if err := os.MkdirAll(dataDir, 0o755); err != nil {
		return fmt.Errorf("create the data folder: %w", err)
	}
	real, err := filepath.EvalSymlinks(dataDir)
	if err != nil {
		return fmt.Errorf("resolve the data folder: %w", err)
	}
	owner, err := ownerOf(real)
	if err != nil {
		return fmt.Errorf("read the data folder owner: %w", err)
	}
	plan := privilegeTarget(0, owner.Uid, owner.Gid)
	handed, err := handOver(real, plan.UID, plan.GID)
	if err != nil {
		return fmt.Errorf("hand the data folder to uid %d (set FILEAPEX_RUN_AS_ROOT=1 to keep running as root): %w", plan.UID, err)
	}
	if handed > 0 {
		log.Printf("Handed %d root-owned entries in the data folder to uid %d.", handed, plan.UID)
	}
	handOverExternalInbox(real, plan)
	return becomeUser(plan.UID, plan.GID, real)
}

func ownerOf(path string) (*syscall.Stat_t, error) {
	info, err := os.Lstat(path)
	if err != nil {
		return nil, err
	}
	st, ok := info.Sys().(*syscall.Stat_t)
	if !ok {
		return nil, fmt.Errorf("no owner information for %s", path)
	}
	return st, nil
}

// handOver gives everything under root that root owns to the target, and returns how many entries it changed. What
// another user owns is left alone, and a symbolic link is changed itself, never followed.
func handOver(root string, uid, gid uint32) (int, error) {
	handed := 0
	err := filepath.WalkDir(root, func(path string, entry fs.DirEntry, walkErr error) error {
		if walkErr != nil {
			return walkErr
		}
		st, err := ownerOf(path)
		if err != nil {
			return err
		}
		if st.Uid != 0 {
			return nil
		}
		if err := os.Lchown(path, int(uid), int(gid)); err != nil {
			return err
		}
		handed++
		return nil
	})
	return handed, err
}

// handOverExternalInbox covers a backup folder mounted from outside the data folder. Only the folder itself is changed,
// and only when root owns it: its contents may be a large library that is not ours to re-own.
func handOverExternalInbox(dataDir string, plan privilegePlan) {
	inbox := strings.TrimSpace(os.Getenv("FILEAPEX_INBOX"))
	if inbox == "" {
		return
	}
	real, err := filepath.EvalSymlinks(inbox)
	if err != nil || real == dataDir || strings.HasPrefix(real, dataDir+string(os.PathSeparator)) {
		return
	}
	st, err := ownerOf(real)
	if err != nil || st.Uid != 0 {
		return
	}
	if err := os.Lchown(real, int(plan.UID), int(plan.GID)); err != nil {
		log.Printf("Could not hand the backup folder to uid %d: %v", plan.UID, err)
	}
}

func becomeUser(uid, gid uint32, home string) error {
	if err := syscall.Setgroups([]int{}); err != nil {
		return fmt.Errorf("clear groups: %w", err)
	}
	if err := syscall.Setgid(int(gid)); err != nil {
		return fmt.Errorf("set gid %d: %w", gid, err)
	}
	if err := syscall.Setuid(int(uid)); err != nil {
		return fmt.Errorf("set uid %d: %w", uid, err)
	}
	if err := syscall.Setuid(0); err == nil {
		return fmt.Errorf("root could be regained after dropping to uid %d", uid)
	}
	if err := os.Setenv("HOME", home); err != nil {
		return err
	}
	log.Printf("Running as uid %d gid %d.", uid, gid)
	return nil
}
