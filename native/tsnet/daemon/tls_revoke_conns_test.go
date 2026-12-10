package main

import (
	"crypto/tls"
	"io"
	"net"
	"testing"
	"time"
)

func TestRevokingAPeerClosesItsOpenConnections(t *testing.T) {
	st, err := newTLSState(t.TempDir(), time.Now())
	if err != nil {
		t.Fatal(err)
	}
	st.record("dev-a", "aa", 0)
	mine, theirs := net.Pipe()
	other, otherPeer := net.Pipe()
	st.trackConn("dev-a", mine)
	st.trackConn("dev-c", other)

	st.revoke("dev-a")

	theirs.SetReadDeadline(time.Now().Add(2 * time.Second))
	if _, err := theirs.Read(make([]byte, 1)); err == nil {
		t.Fatal("the revoked peer's connection stayed open")
	}
	otherPeer.SetReadDeadline(time.Now().Add(200 * time.Millisecond))
	if _, err := otherPeer.Read(make([]byte, 1)); err == nil || !isTimeout(err) {
		t.Fatalf("another peer's connection was touched: %v", err)
	}
}

func TestForgettingAPeerClosesItsOpenConnections(t *testing.T) {
	st, err := newTLSState(t.TempDir(), time.Now())
	if err != nil {
		t.Fatal(err)
	}
	st.record("dev-a", "aa", 0)
	mine, theirs := net.Pipe()
	st.trackConn("dev-a", mine)

	st.forget("dev-a")

	theirs.SetReadDeadline(time.Now().Add(2 * time.Second))
	if _, err := theirs.Read(make([]byte, 1)); err == nil {
		t.Fatal("the forgotten peer's connection stayed open")
	}
}

func isTimeout(err error) bool {
	ne, ok := err.(net.Error)
	return ok && ne.Timeout()
}

func TestAKeepAliveConnectionOfAPeerIsClosedWhenTheChainRevokesIt(t *testing.T) {
	a := newTestNode(t, "dev-a", "A")
	b := newTestNode(t, "dev-b", "B")
	aHTTP, _ := startNode(t, a)
	bHTTP, bTLS := startNode(t, b)
	pairUp(a, b, aHTTP, bHTTP)
	if err := a.announceTLSTo(t.Context(), a.peers["dev-b"], time.Now()); err != nil {
		t.Fatal(err)
	}
	cfg := a.tls.clientConfig(map[string]bool{b.tlsPinValue(): true})
	conn, err := tls.DialWithDialer(&net.Dialer{Timeout: 3 * time.Second}, "tcp", "127.0.0.1:"+itoa(bTLS), cfg)
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Close()
	conn.SetDeadline(time.Now().Add(5 * time.Second))
	if _, err := conn.Write([]byte("GET /api/v1/identity?from=dev-a HTTP/1.1\r\nHost: x\r\n\r\n")); err != nil {
		t.Fatal(err)
	}
	if n, _ := conn.Read(make([]byte, 64)); n == 0 {
		t.Fatal("the paired peer was not served before the revoke")
	}

	b.tls.revoke("dev-a")

	conn.SetReadDeadline(time.Now().Add(3 * time.Second))
	_, err = io.Copy(io.Discard, conn)
	if ne, ok := err.(net.Error); ok && ne.Timeout() {
		t.Fatal("the revoked peer's keep-alive connection is still open")
	}
}
