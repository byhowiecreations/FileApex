package main

import (
	"crypto/tls"
	"net"
	"net/http"
	"slices"
	"testing"
	"time"
)

const oldIphoneProtocols = `["fileapex.v1.identity","fileapex.v1.files","fileapex.v1.tls.classical"]`

// callFrom makes one request from a to b offering only groups; it returns the status, or 0 when b closed the connection.
func callFrom(t *testing.T, a, b *Node, bTLS int, groups ...tls.CurveID) (status int, group tls.CurveID) {
	t.Helper()
	cfg := a.tls.clientConfig(map[string]bool{b.tlsPinValue(): true})
	cfg.CurvePreferences = groups
	client := &http.Client{Transport: &http.Transport{TLSClientConfig: cfg, DisableKeepAlives: true}, Timeout: 5 * time.Second}
	resp, err := client.Get("https://127.0.0.1:" + itoa(bTLS) + "/api/v1/identity?from=" + a.identity.DeviceID)
	if err != nil {
		return 0, 0
	}
	defer resp.Body.Close()
	return resp.StatusCode, resp.TLS.CurveID
}

func pairedNodes(t *testing.T) (a, b *Node, bTLS int) {
	t.Helper()
	a, b = newTestNode(t, "dev-a", "A"), newTestNode(t, "dev-b", "B")
	aHTTP, _ := startNode(t, a)
	bHTTP, bTLS := startNode(t, b)
	pairUp(a, b, aHTTP, bHTTP)
	if err := a.announceTLSTo(t.Context(), a.peers["dev-b"], time.Now()); err != nil {
		t.Fatal(err)
	}
	return a, b, bTLS
}

func setProfile(n *Node, id, os, protocols string) {
	n.mu.Lock()
	defer n.mu.Unlock()
	rec := n.peers[id]
	rec.DeviceID, rec.OS, rec.SupportedProtocolsJSON = id, os, protocols
	n.peers[id] = rec
}

func TestOnlyAPairedOldIphoneIsServedOverX25519(t *testing.T) {
	for name, c := range map[string]struct {
		os, protocols string
		served        bool
	}{
		"old iPhone":                 {"ios", oldIphoneProtocols, true},
		"old iPad":                   {"iPadOS", oldIphoneProtocols, true},
		"iPhone that never said it":  {"ios", `["fileapex.v1.files"]`, false},
		"Android that claims it":     {"android", oldIphoneProtocols, false},
		"computer that claims it":    {"macos", oldIphoneProtocols, false},
		"unknown system claiming it": {"", oldIphoneProtocols, false},
	} {
		t.Run(name, func(t *testing.T) {
			a, b, bTLS := pairedNodes(t)
			setProfile(b, "dev-a", c.os, c.protocols)
			status, group := callFrom(t, a, b, bTLS, tls.X25519)
			if (status == http.StatusOK) != c.served {
				t.Fatalf("status %d, served should be %v", status, c.served)
			}
			if c.served && group != tls.X25519 {
				t.Fatalf("group = %v", group)
			}
		})
	}
}

func TestAnotherDeviceIsRefusedOverX25519WhileAnOldIphoneIsPaired(t *testing.T) {
	a, b, bTLS := pairedNodes(t)
	setProfile(b, "dev-phone", "ios", oldIphoneProtocols)
	setProfile(b, "dev-a", "android", `[]`)
	if status, _ := callFrom(t, a, b, bTLS, tls.X25519); status != 0 {
		t.Fatalf("another device was served with %d", status)
	}
}

func TestAPeerThatOffersAHybridGetsItWhateverItSaid(t *testing.T) {
	a, b, bTLS := pairedNodes(t)
	setProfile(b, "dev-a", "ios", oldIphoneProtocols)
	status, group := callFrom(t, a, b, bTLS, tls.X25519, tls.X25519MLKEM768)
	if status != http.StatusOK || group != tls.X25519MLKEM768 {
		t.Fatalf("status %d, group %v", status, group)
	}
}

func TestX25519IsOfferedOnlyToADeviceThatSaidItHasNothingElse(t *testing.T) {
	a, b, _ := pairedNodes(t)
	ln, err := tls.Listen("tcp", "127.0.0.1:0", &tls.Config{
		Certificates: []tls.Certificate{b.tls.current().cert}, CurvePreferences: []tls.CurveID{tls.X25519}, MinVersion: tls.VersionTLS13,
	})
	if err != nil {
		t.Fatal(err)
	}
	srv := &http.Server{Handler: http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(http.StatusNoContent) })}
	go srv.Serve(ln)
	t.Cleanup(func() { srv.Close() })
	a.tls.record("dev-b", b.tlsPinValue(), ln.Addr().(*net.TCPAddr).Port)
	peer := a.peers["dev-b"]
	call := func() int {
		req, _ := http.NewRequest(http.MethodGet, peerURL(peer.LastKnownIP, peer.Port, "/api/v1/identity", nil), nil)
		_, status, err := a.do(req, 5*time.Second)
		if err != nil {
			return 0
		}
		return status
	}
	if status := call(); status != 0 {
		t.Fatalf("a device that never said it was reached over X25519 (%d)", status)
	}
	setProfile(a, "dev-b", "", oldIphoneProtocols)
	if status := call(); status != http.StatusNoContent {
		t.Fatalf("an old iPhone was not reached: %d", status)
	}
}

func TestWithoutAnOldIphoneTheServerNeverOffersX25519(t *testing.T) {
	st := &tlsState{}
	cfg, err := st.serverConfig().GetConfigForClient(&tls.ClientHelloInfo{SupportedCurves: []tls.CurveID{tls.X25519}})
	if err != nil {
		t.Fatal(err)
	}
	if cfg != nil && !slices.Equal(cfg.CurvePreferences, postQuantumOnly) {
		t.Fatalf("groups = %v", cfg.CurvePreferences)
	}
}

// Before the pairing a host hides its system, so what this node stores must follow from what the host said instead.
func TestAnOldIphoneThatHostsThePairingMayConnectAfterwards(t *testing.T) {
	stranger := nodeState{DeviceID: "phone", SupportedProtocols: []string{"fileapex.v1.files", classicalKeyExchange}}
	silent := nodeState{DeviceID: "phone", SupportedProtocols: []string{"fileapex.v1.files"}}
	android := nodeState{DeviceID: "phone", OS: "android", SupportedProtocols: []string{classicalKeyExchange}}
	beacon, ok := parseBeacon(`FA_PAIR:{"deviceName":"iPhone","ipAddress":"192.168.1.9","port":8080,"deviceId":"phone","classicalKeyExchange":true}`)
	if !ok {
		t.Fatal("beacon not read")
	}
	for name, c := range map[string]struct {
		state   nodeState
		beacon  pairingBeacon
		allowed bool
	}{
		"said in its identity":            {stranger, pairingBeacon{}, true},
		"identity unread, said in beacon": {nodeState{}, beacon, true},
		"never said it":                   {silent, pairingBeacon{}, false},
		"another system that claims it":   {android, beacon, false},
	} {
		if got := pairingHost(c.state, c.beacon).mayConnectClassical(); got != c.allowed {
			t.Errorf("%s: allowed = %v", name, got)
		}
	}
}
