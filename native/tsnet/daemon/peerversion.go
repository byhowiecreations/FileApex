package main

import (
	"strconv"
	"strings"
)

// minimumPeerVersion is the first build whose LAN key exchange is post-quantum only; it matches PeerVersionGate.kt.
var minimumPeerVersion = [3]int{0, 22, 1}

// requiresUpdate is true only for a version that parses and is older than the minimum, so a blank or non-numeric
// version (a Docker node reports "docker") is never refused on a guess.
func requiresUpdate(version string) bool {
	parsed, ok := parseVersion(version)
	if !ok {
		return false
	}
	for i := range parsed {
		if parsed[i] != minimumPeerVersion[i] {
			return parsed[i] < minimumPeerVersion[i]
		}
	}
	return false
}

func parseVersion(version string) ([3]int, bool) {
	var out [3]int
	parts := strings.SplitN(strings.TrimPrefix(strings.TrimSpace(version), "v"), ".", 3)
	if len(parts) != 3 {
		return out, false
	}
	for i, part := range parts {
		if cut := strings.IndexAny(part, "-+ "); cut >= 0 {
			part = part[:cut]
		}
		value, err := strconv.Atoi(part)
		if err != nil || value < 0 {
			return out, false
		}
		out[i] = value
	}
	return out, true
}
