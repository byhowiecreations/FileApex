package main

import (
	"bytes"
	"context"
	"crypto/ecdh"
	"crypto/rand"
	"encoding/base64"
	"fmt"
	"net"
	"sync/atomic"
	"testing"
	"time"
)

// keyedPeer lets a node hold a peer record that carries the peer's pair key, as pairing leaves it.
func keyedPeer(t *testing.T, on, other *Node) deviceRecord {
	t.Helper()
	record := deviceRecord{DeviceID: other.deviceID(), DeviceName: other.deviceName(), LastKnownIP: "127.0.0.1", Port: other.listenPort(), PublicKey: other.pairPublicKey()}
	on.mu.Lock()
	on.peers[other.deviceID()] = record
	on.mu.Unlock()
	return record
}

func TestTheStartupHelloIsSignedForEveryPeerThatHoldsAKeyAndTheyCanVerifyIt(t *testing.T) {
	host, joiner := startedNode(t), startedNode(t)
	link(host, joiner)
	keyedPeer(t, host, joiner)
	hostRecord := keyedPeer(t, joiner, host)

	packet, ok := host.buildHello(time.Now())
	if !ok {
		t.Fatal("no hello was built for a peer that holds a key")
	}
	parsed, ok := parseHello(packet)
	if !ok || parsed.ack || parsed.senderID != host.deviceID() || parsed.port != host.listenPort() || len(parsed.entries) != 1 {
		t.Fatalf("parsed %+v ok=%v", parsed, ok)
	}
	if string(packet[:len(helloMagic)]) != helloMagic {
		t.Fatalf("a startup hello must use the hello magic, got %q", packet[:len(helloMagic)])
	}
	if !joiner.verifyHello(parsed, hostRecord, time.Now()) {
		t.Fatal("the peer could not verify the hello")
	}
}

func TestAHelloIsNotBuiltForPeersWithoutAKeyOrWithoutPeers(t *testing.T) {
	host, joiner := startedNode(t), startedNode(t)
	if _, ok := host.buildHello(time.Now()); ok {
		t.Fatal("a hello was built with no peers")
	}
	link(host, joiner) // link leaves the record without a public key
	if _, ok := host.buildHello(time.Now()); ok {
		t.Fatal("a hello was built for a peer without a key")
	}
	keyedPeer(t, host, joiner)
	if _, ok := host.buildHello(time.Now()); !ok {
		t.Fatal("no hello for a peer that holds a key")
	}
}

func TestTheHelloStaysWithinThePacketLimitWhateverTheRosterSize(t *testing.T) {
	host := startedNode(t)
	for i := 0; i < 80; i++ {
		priv, err := ecdh.X25519().GenerateKey(rand.Reader)
		if err != nil {
			t.Fatal(err)
		}
		id := fmt.Sprintf("peer-%03d", i)
		host.mu.Lock()
		host.peers[id] = deviceRecord{DeviceID: id, DeviceName: id, LastKnownIP: "10.0.0.5", Port: 8080, PublicKey: base64.StdEncoding.EncodeToString(priv.PublicKey().Bytes())}
		host.mu.Unlock()
	}
	packet, ok := host.buildHello(time.Now())
	if !ok || len(packet) > helloMaxPacket {
		t.Fatalf("ok=%v length=%d", ok, len(packet))
	}
	if _, parsedOK := parseHello(packet); !parsedOK {
		t.Fatal("a full hello did not parse")
	}
}

func lan(cidr string) lanAddr {
	ip, network, _ := net.ParseCIDR(cidr)
	return lanAddr{IP: ip, Mask: network.Mask}
}

func TestTheHelloGoesToTheBroadcastOfTheAdvertisedInterfaceOnly(t *testing.T) {
	addrs := []lanAddr{lan("172.16.16.11/24"), lan("172.17.0.1/16"), lan("127.0.0.1/8"), lan("8.8.8.8/24"), lan("169.254.1.5/16")}
	got := helloTargets(net.ParseIP("172.16.16.11"), addrs)
	if len(got) != 1 || !got[0].Equal(net.ParseIP("172.16.16.255")) {
		t.Fatalf("targets %v", got)
	}
}

func TestWithoutAnAdvertisedAddressTheHelloGoesToEveryPrivateInterface(t *testing.T) {
	addrs := []lanAddr{lan("192.168.1.20/24"), lan("172.17.0.1/16"), lan("127.0.0.1/8"), lan("8.8.8.8/24")}
	got := helloTargets(nil, addrs)
	want := []net.IP{net.ParseIP("192.168.1.255"), net.ParseIP("172.17.255.255")}
	if len(got) != len(want) || !got[0].Equal(want[0]) || !got[1].Equal(want[1]) {
		t.Fatalf("targets %v", got)
	}
}

func TestTheStartupHelloIsSentNowAndOnceMoreAfterTheGap(t *testing.T) {
	node := startedNode(t)
	var sent atomic.Int32
	done := make(chan struct{})
	go func() {
		node.announceStartup(context.Background(), func() { sent.Add(1) }, 20*time.Millisecond)
		close(done)
	}()
	select {
	case <-done:
	case <-time.After(2 * time.Second):
		t.Fatal("the announcement did not finish")
	}
	if sent.Load() != 2 {
		t.Fatalf("sent %d times, want 2", sent.Load())
	}
}

func TestStoppingTheNodeCancelsTheSecondHello(t *testing.T) {
	node := startedNode(t)
	var sent atomic.Int32
	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan struct{})
	go func() {
		node.announceStartup(ctx, func() { sent.Add(1) }, time.Hour)
		close(done)
	}()
	for i := 0; i < 100 && sent.Load() == 0; i++ {
		time.Sleep(10 * time.Millisecond)
	}
	cancel()
	select {
	case <-done:
	case <-time.After(2 * time.Second):
		t.Fatal("the announcement ignored the cancel")
	}
	if sent.Load() != 1 {
		t.Fatalf("sent %d times, want 1", sent.Load())
	}
}

func TestTheHelloReachesAReceiverAsAHelloNotAnAck(t *testing.T) {
	host, joiner := startedNode(t), startedNode(t)
	link(host, joiner)
	keyedPeer(t, host, joiner)
	packet, _ := host.buildHello(time.Now())
	if bytes.HasPrefix(packet, []byte(helloAckMagic)) {
		t.Fatal("a startup hello carried the ack magic, so the receiver would not answer it")
	}
}
