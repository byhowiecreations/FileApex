//go:build linux

package main

import "syscall"

// Windows/SMB/FAT/NTFS filesystem magic numbers reported by Linux statfs(2).
const (
	fsMagicSMB   = 0x517b
	fsMagicSMB2  = 0xfe534d42
	fsMagicCIFS  = 0xff534d42
	fsMagicMSDOS = 0x4d44
	fsMagicExFAT = 0x2011bab0
	fsMagicNTFS  = 0x5346544e
	fsMagicNTFS3 = 0x7366746e
)

func isWindowsFilesystem(path string) bool {
	var st syscall.Statfs_t
	if err := syscall.Statfs(path, &st); err != nil {
		return false
	}
	switch uint64(st.Type) {
	case fsMagicSMB, fsMagicSMB2, fsMagicCIFS, fsMagicMSDOS, fsMagicExFAT, fsMagicNTFS, fsMagicNTFS3:
		return true
	default:
		return false
	}
}
