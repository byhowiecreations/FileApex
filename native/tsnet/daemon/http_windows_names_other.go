//go:build !linux

package main

func isWindowsFilesystem(path string) bool {
	return false
}
