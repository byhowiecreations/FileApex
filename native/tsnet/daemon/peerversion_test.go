package main

import (
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestPeerBeforePostQuantumOnlyRequiresAnUpdate(t *testing.T) {
	for version, want := range map[string]bool{
		"0.22.0": true, "v0.21.15": true, "0.9.9": true,
		"0.22.1": false, "0.23.0": false, "1.0.0": false, "v0.22.1": false,
		"": false, "docker": false, "garbage": false,
	} {
		if got := requiresUpdate(version); got != want {
			t.Errorf("requiresUpdate(%q) = %v, want %v", version, got, want)
		}
	}
}

func peerRoutesStatus(t *testing.T, node *Node) (int, string) {
	t.Helper()
	server := httptest.NewServer(node.routes())
	defer server.Close()
	resp, err := http.Get(server.URL + "/api/v1/files/capabilities?from=host-1")
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	buf := make([]byte, 64)
	n, _ := resp.Body.Read(buf)
	return resp.StatusCode, string(buf[:n])
}

func TestAPairedPeerOnAnOlderBuildGets426OnPeerRoutes(t *testing.T) {
	node := nodeWithHost(t)
	node.mu.Lock()
	peer := node.peers["host-1"]
	peer.ClientVersion = "0.22.0"
	node.peers["host-1"] = peer
	node.mu.Unlock()
	status, body := peerRoutesStatus(t, node)
	if status != http.StatusUpgradeRequired || body[:len("peer_update_required")] != "peer_update_required" {
		t.Fatalf("status %d body %q", status, body)
	}
}

func TestAPairedPeerOnTheCurrentOrUnknownBuildIsServed(t *testing.T) {
	for _, version := range []string{"0.22.1", "", "docker"} {
		node := nodeWithHost(t)
		node.mu.Lock()
		peer := node.peers["host-1"]
		peer.ClientVersion = version
		node.peers["host-1"] = peer
		node.mu.Unlock()
		if status, _ := peerRoutesStatus(t, node); status != http.StatusOK {
			t.Errorf("version %q: status %d", version, status)
		}
	}
}

func TestOpenRoutesStayReachableForAnOlderPeer(t *testing.T) {
	node := nodeWithHost(t)
	node.mu.Lock()
	peer := node.peers["host-1"]
	peer.ClientVersion = "0.21.0"
	node.peers["host-1"] = peer
	node.mu.Unlock()
	server := httptest.NewServer(node.routes())
	defer server.Close()
	resp, err := http.Get(server.URL + "/api/v1/health?from=host-1")
	if err != nil {
		t.Fatal(err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("health status %d", resp.StatusCode)
	}
}
