package main

import (
	"regexp"
	"strings"
)

var windowsDeviceName = regexp.MustCompile(`(?i)^(con|prn|aux|nul|(com|lpt)[1-9])$`)

const maxWindowsSegmentLen = 160

// sanitizeWindowsSegment turns one path segment into a name a Windows/SMB/FAT/NTFS
// share can store, replacing forbidden characters with '_' and keeping the extension.
func sanitizeWindowsSegment(raw string) string {
	var b strings.Builder
	b.Grow(len(raw))
	for _, r := range raw {
		if r < 0x20 || strings.ContainsRune(`<>:"/\|?*`, r) {
			b.WriteByte('_')
		} else {
			b.WriteRune(r)
		}
	}
	name := strings.TrimRight(b.String(), ". ")
	if name == "" || name == "." || name == ".." {
		return "file"
	}
	if len(name) > maxWindowsSegmentLen {
		name = truncateKeepingExt(name, maxWindowsSegmentLen)
	}
	base := name
	if dot := strings.IndexByte(name, '.'); dot >= 0 {
		base = name[:dot]
	}
	if windowsDeviceName.MatchString(strings.TrimSpace(base)) {
		name = "file_" + name
		if len(name) > maxWindowsSegmentLen {
			name = truncateKeepingExt(name, maxWindowsSegmentLen)
		}
	}
	if name == "" || name == "." || name == ".." {
		return "file"
	}
	return name
}

func truncateKeepingExt(name string, maxLen int) string {
	dot := strings.LastIndexByte(name, '.')
	if dot > 0 && len(name)-dot >= 2 && len(name)-dot <= 20 && len(name)-dot < maxLen {
		ext := name[dot:]
		base := strings.TrimRight(name[:maxLen-len(ext)], ". ")
		if base == "" {
			return "file" + ext
		}
		return base + ext
	}
	return strings.TrimRight(name[:maxLen], ". ")
}

func sanitizeWindowsRelativePath(rel string) string {
	parts := strings.FieldsFunc(rel, func(r rune) bool { return r == '/' || r == '\\' })
	for i, p := range parts {
		if p == ".." {
			continue
		}
		parts[i] = sanitizeWindowsSegment(p)
	}
	return strings.Join(parts, "/")
}
