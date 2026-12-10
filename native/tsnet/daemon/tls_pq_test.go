package main

import (
	"crypto/tls"
	"slices"
	"testing"
)

var postQuantumOnly = []tls.CurveID{tls.SecP384r1MLKEM1024, tls.X25519MLKEM768}

func TestLanTLSRequiresTLS13AndOnlyPostQuantumGroups(t *testing.T) {
	st := &tlsState{}
	for name, cfg := range map[string]*tls.Config{"server": st.serverConfig(), "client": st.clientConfig(nil)} {
		if cfg.MinVersion != tls.VersionTLS13 {
			t.Errorf("%s accepts TLS below 1.3", name)
		}
		if !slices.Equal(cfg.CurvePreferences, postQuantumOnly) {
			t.Errorf("%s groups = %v, want %v", name, cfg.CurvePreferences, postQuantumOnly)
		}
	}
}
