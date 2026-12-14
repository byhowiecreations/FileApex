package main

import (
	"fmt"
	"net"
	"strings"
	"testing"
)

func TestServeHTTPNamesTheTakenPortAndHowToChangeIt(t *testing.T) {
	held, err := net.Listen("tcp", ":0")
	if err != nil {
		t.Fatal(err)
	}
	defer held.Close()
	port := held.Addr().(*net.TCPAddr).Port

	n := newTestNode(t, "dev-a", "daemon")
	n.port = port
	err = n.serveHTTP()
	if err == nil {
		t.Fatal("serveHTTP succeeded on a taken port")
	}
	msg := err.Error()
	for _, want := range []string{"already in use", "FILEAPEX_PORT", "-p"} {
		if !strings.Contains(msg, want) {
			t.Errorf("message %q lacks %q", msg, want)
		}
	}
	if !strings.Contains(msg, fmt.Sprint(port)) {
		t.Errorf("message %q does not name port %d", msg, port)
	}
}

func TestServeHTTPKeepsOtherListenErrorsPlain(t *testing.T) {
	n := newTestNode(t, "dev-b", "daemon")
	n.port = 70000
	err := n.serveHTTP()
	if err == nil {
		t.Fatal("serveHTTP succeeded on an invalid port")
	}
	if strings.Contains(err.Error(), "already in use") {
		t.Errorf("an invalid port must not be reported as taken: %v", err)
	}
}
