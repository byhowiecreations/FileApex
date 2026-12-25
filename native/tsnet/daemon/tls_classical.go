package main

import (
	"crypto/tls"
	"encoding/json"
	"errors"
	"slices"
	"strings"
)

// The one exception to post-quantum TLS (matches ClassicalKeyExchange.kt): Apple's TLS has no hybrid group below
// version 26, so an iPhone or iPad on such a system says so in its protocol list and may use X25519 alone.
const classicalKeyExchange = "fileapex.v1.tls.classical"

// postQuantumFirst is offered when calling such a device: it still gets a hybrid if it has one after all.
var postQuantumFirst = append(slices.Clone(postQuantumGroups), tls.X25519)

func (d deviceRecord) saysClassical() bool {
	var protocols []string
	return json.Unmarshal([]byte(d.SupportedProtocolsJSON), &protocols) == nil && slices.Contains(protocols, classicalKeyExchange)
}

// mayConnectClassical also asks for the system, because only an iPhone or iPad is excused.
func (d deviceRecord) mayConnectClassical() bool {
	system := strings.ToLower(firstNonEmpty(d.OS, d.Platform))
	return d.saysClassical() && (strings.HasPrefix(system, "ios") || strings.HasPrefix(system, "ipados"))
}

// pairingHost is what this node stores of the device it pairs with in person. A host hides its system from a stranger,
// so one that says it has no hybrid group is taken for what alone says so; its own profile replaces this later.
func pairingHost(remote nodeState, beacon pairingBeacon) deviceRecord {
	if beacon.ClassicalKeyExchange && !slices.Contains(remote.SupportedProtocols, classicalKeyExchange) {
		remote.SupportedProtocols = append(slices.Clone(supportedProtocols), classicalKeyExchange)
	}
	host := deviceFromState(remote)
	if host.saysClassical() && firstNonEmpty(host.OS, host.Platform) == "" {
		host.OS = "ios"
	}
	return host
}

func offersHybrid(groups []tls.CurveID) bool {
	return slices.ContainsFunc(groups, func(g tls.CurveID) bool {
		return g == tls.X25519MLKEM768 || g == tls.SecP256r1MLKEM768 || g == tls.SecP384r1MLKEM1024
	})
}

// classicalPeers are the paired devices that may connect with X25519 alone; nil before the node has a roster.
func (t *tlsState) classicalPeers() map[string]bool {
	peers := map[string]bool{}
	if t.roster == nil {
		return peers
	}
	for _, d := range t.roster() {
		if d.mayConnectClassical() {
			peers[d.DeviceID] = true
		}
	}
	return peers
}

// classicalFor answers a client hello that offers no hybrid group while an old iPhone is paired: X25519 for this one
// connection, which ends in the handshake unless the pinned device is that iPhone. Nil keeps the hybrids only.
func (t *tlsState) classicalFor(base *tls.Config, hello *tls.ClientHelloInfo) *tls.Config {
	if len(hello.SupportedCurves) == 0 || offersHybrid(hello.SupportedCurves) {
		return nil
	}
	allowed := t.classicalPeers()
	if len(allowed) == 0 {
		return nil
	}
	cfg := base.Clone()
	cfg.GetConfigForClient = nil
	cfg.CurvePreferences = []tls.CurveID{tls.X25519}
	cfg.VerifyConnection = func(state tls.ConnectionState) error {
		if len(state.PeerCertificates) > 0 {
			if pin, err := leafPin(state.PeerCertificates[0]); err == nil && allowed[t.deviceForPin(pin)] {
				return nil
			}
		}
		return errors.New("client offered no post-quantum key exchange")
	}
	return cfg
}
