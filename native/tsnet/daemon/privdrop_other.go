//go:build !linux

package main

func dropPrivileges(dataDir string) error { return nil }
