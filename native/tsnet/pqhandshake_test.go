package tsnetbridge

import (
	"context"
	"net"
	"net/http/httptest"
	"path/filepath"
	"testing"
	"time"

	"tailscale.com/ipn/ipnstate"
	"tailscale.com/ipn/store/mem"
	"tailscale.com/net/netns"
	"tailscale.com/tailcfg"
	"tailscale.com/tsnet"
	"tailscale.com/tstest/integration"
	"tailscale.com/tstest/integration/testcontrol"
	"tailscale.com/types/logger"
)

func startPQNode(t *testing.T, ctx context.Context, controlURL, hostname string) *tsnet.Server {
	t.Helper()
	s := &tsnet.Server{
		Dir:        filepath.Join(t.TempDir(), hostname),
		ControlURL: controlURL,
		Hostname:   hostname,
		Store:      new(mem.Store),
		Ephemeral:  true,
	}
	t.Cleanup(func() { s.Close() })
	if _, err := s.Up(ctx); err != nil {
		t.Fatal(err)
	}
	return s
}

// Two embedded nodes on a local test control server: once traffic flows, each reports the ML-KEM-768 hybrid session.
func TestTwoNodesNegotiateThePostQuantumHandshake(t *testing.T) {
	netns.SetEnabled(false)
	t.Cleanup(func() { netns.SetEnabled(true) })

	derpMap := integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1")
	control := &testcontrol.Server{
		DERPMap:        derpMap,
		DNSConfig:      &tailcfg.DNSConfig{Proxied: true},
		MagicDNSDomain: "tail-scale.ts.net",
	}
	control.HTTPTestServer = httptest.NewUnstartedServer(control)
	control.HTTPTestServer.Start()
	t.Cleanup(control.HTTPTestServer.Close)

	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	defer cancel()
	a := startPQNode(t, ctx, control.HTTPTestServer.URL, "pq-a")
	b := startPQNode(t, ctx, control.HTTPTestServer.URL, "pq-b")

	listener, err := b.Listen("tcp", ":8099")
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()
	go func() {
		for {
			conn, err := listener.Accept()
			if err != nil {
				return
			}
			conn.Close()
		}
	}()
	bStatus, err := b.Up(ctx)
	if err != nil {
		t.Fatal(err)
	}
	bAddr := bStatus.TailscaleIPs[0].String()

	client, err := a.LocalClient()
	if err != nil {
		t.Fatal(err)
	}
	for ctx.Err() == nil {
		dialCtx, dialCancel := context.WithTimeout(ctx, 5*time.Second)
		conn, dialErr := a.Dial(dialCtx, "tcp", net.JoinHostPort(bAddr, "8099"))
		dialCancel()
		if dialErr == nil {
			conn.Close()
		}
		status, statusErr := client.Status(ctx)
		if statusErr != nil {
			t.Fatal(statusErr)
		}
		for _, peer := range status.Peer {
			if peer.HostName == "pq-b" && peer.Protocol == ipnstate.ProtocolWireGuardV1TSPQHybridV1 {
				return
			}
		}
		time.Sleep(500 * time.Millisecond)
	}
	t.Fatal("pq-a never reported the hybrid post-quantum session with pq-b")
}
