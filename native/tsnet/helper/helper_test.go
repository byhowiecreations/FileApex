package helper

import (
	"bufio"
	"encoding/json"
	"errors"
	"io"
	"strings"
	"sync"
	"testing"
	"time"
)

type fakeBackend struct {
	mu        sync.Mutex
	stopped   int
	startGate chan struct{}
	panicOn   string
	forward   int
}

func (f *fakeBackend) Start(authKey, dir, hostname string, sharePort int) (string, error) {
	if f.panicOn == "start" {
		panic("boom")
	}
	if f.startGate != nil {
		<-f.startGate
	}
	if authKey == "bad" {
		return "", errors.New("no tailnet address")
	}
	return "100.64.0.9", nil
}
func (f *fakeBackend) Stop()                   { f.mu.Lock(); f.stopped++; f.mu.Unlock() }
func (f *fakeBackend) Logout() error           { return nil }
func (f *fakeBackend) SessionToken() string    { return "tok" }
func (f *fakeBackend) BackendState() string    { return "Running" }
func (f *fakeBackend) AuthURL() string         { return "https://login" }
func (f *fakeBackend) SelfIPv4() string        { return "100.64.0.9" }
func (f *fakeBackend) KeyExpired() bool        { return true }
func (f *fakeBackend) ClearState(string) error { return nil }
func (f *fakeBackend) ActiveConnections() int  { return 3 }
func (f *fakeBackend) Peers() (string, error)  { return "[]", nil }
func (f *fakeBackend) SetForwardPort(port int) { f.mu.Lock(); f.forward = port; f.mu.Unlock() }
func (f *fakeBackend) Loopback(host string, port int) (int, error) {
	if host == "192.168.1.1" {
		return 0, errors.New("destination is not on the tailnet")
	}
	return 40123, nil
}

type session struct {
	in    *io.PipeWriter
	out   *bufio.Reader
	done  chan error
	fake  *fakeBackend
	lines chan Reply
}

func open(t *testing.T, fake *fakeBackend) *session {
	t.Helper()
	inR, inW := io.Pipe()
	outR, outW := io.Pipe()
	s := &session{in: inW, out: bufio.NewReader(outR), done: make(chan error, 1), fake: fake, lines: make(chan Reply, 16)}
	go func() { s.done <- Serve(inR, outW, fake); outW.Close() }()
	go func() {
		for {
			line, err := s.out.ReadString('\n')
			if err != nil {
				close(s.lines)
				return
			}
			var r Reply
			if json.Unmarshal([]byte(line), &r) == nil {
				s.lines <- r
			}
		}
	}()
	return s
}

func (s *session) send(t *testing.T, request string) {
	t.Helper()
	if _, err := io.WriteString(s.in, request+"\n"); err != nil {
		t.Fatal(err)
	}
}

func (s *session) next(t *testing.T) Reply {
	t.Helper()
	select {
	case r, ok := <-s.lines:
		if !ok {
			t.Fatal("output closed")
		}
		return r
	case <-time.After(3 * time.Second):
		t.Fatal("no reply")
	}
	return Reply{}
}

func TestAnnouncesItselfBeforeAnyRequest(t *testing.T) {
	s := open(t, &fakeBackend{})
	r := s.next(t)
	if r.Op != "ready" || r.ID != 0 || r.Version != ProtocolVersion {
		t.Fatalf("unexpected hello %+v", r)
	}
}

func TestStartReturnsAddressAndNodeState(t *testing.T) {
	s := open(t, &fakeBackend{})
	s.next(t)
	s.send(t, `{"id":7,"op":"start","authKey":"k","dir":"d","hostname":"h","sharePort":8080}`)
	r := s.next(t)
	if r.ID != 7 || !r.OK || r.IP != "100.64.0.9" || r.Backend != "Running" || !r.KeyExpired || r.AuthURL != "https://login" {
		t.Fatalf("unexpected %+v", r)
	}
}

func TestStartFailureCarriesTheErrorText(t *testing.T) {
	s := open(t, &fakeBackend{})
	s.next(t)
	s.send(t, `{"id":1,"op":"start","authKey":"bad"}`)
	r := s.next(t)
	if r.OK || r.Err != "no tailnet address" {
		t.Fatalf("unexpected %+v", r)
	}
}

func TestAPollWhileStartIsStillRunningIsAnsweredFirst(t *testing.T) {
	gate := make(chan struct{})
	s := open(t, &fakeBackend{startGate: gate})
	s.next(t)
	s.send(t, `{"id":1,"op":"start","authKey":"k"}`)
	s.send(t, `{"id":2,"op":"poll"}`)
	r := s.next(t)
	if r.ID != 2 || r.Backend != "Running" || r.IP != "100.64.0.9" {
		t.Fatalf("poll should not wait for start: %+v", r)
	}
	close(gate)
	if r = s.next(t); r.ID != 1 || !r.OK {
		t.Fatalf("unexpected %+v", r)
	}
}

func TestSimpleOperations(t *testing.T) {
	s := open(t, &fakeBackend{})
	s.next(t)
	cases := []struct {
		request string
		check   func(Reply) bool
	}{
		{`{"id":1,"op":"loopback","host":"100.64.0.2","port":8080}`, func(r Reply) bool { return r.OK && r.Port == 40123 }},
		{`{"id":2,"op":"loopback","host":"192.168.1.1","port":8080}`, func(r Reply) bool { return !r.OK && strings.Contains(r.Err, "not on the tailnet") }},
		{`{"id":3,"op":"token"}`, func(r Reply) bool { return r.OK && r.Text == "tok" }},
		{`{"id":4,"op":"activeConns"}`, func(r Reply) bool { return r.OK && r.Num == 3 }},
		{`{"id":5,"op":"peers"}`, func(r Reply) bool { return r.OK && r.Text == "[]" }},
		{`{"id":6,"op":"logout"}`, func(r Reply) bool { return r.OK }},
		{`{"id":7,"op":"clearState","dir":"d"}`, func(r Reply) bool { return r.OK }},
		{`{"id":8,"op":"forwardPort","port":9443}`, func(r Reply) bool { return r.OK }},
		{`{"id":9,"op":"stop"}`, func(r Reply) bool { return r.OK }},
		{`{"id":10,"op":"nonsense"}`, func(r Reply) bool { return !r.OK && r.Err == "unknown op" }},
	}
	for _, c := range cases {
		s.send(t, c.request)
		if r := s.next(t); !c.check(r) {
			t.Fatalf("%s gave %+v", c.request, r)
		}
	}
	if s.fake.forward != 9443 {
		t.Fatalf("forward port not passed on: %d", s.fake.forward)
	}
}

func TestAPanicInsideARequestBecomesAnErrorReplyAndTheHelperKeepsServing(t *testing.T) {
	s := open(t, &fakeBackend{panicOn: "start"})
	s.next(t)
	s.send(t, `{"id":1,"op":"start","authKey":"k"}`)
	if r := s.next(t); r.OK || r.Err != "helper panic" {
		t.Fatalf("unexpected %+v", r)
	}
	s.send(t, `{"id":2,"op":"token"}`)
	if r := s.next(t); !r.OK {
		t.Fatalf("helper stopped serving: %+v", r)
	}
}

func TestAMalformedLineIsAnsweredWithoutEndingTheSession(t *testing.T) {
	s := open(t, &fakeBackend{})
	s.next(t)
	s.send(t, `not json`)
	if r := s.next(t); r.OK || r.Err != "bad request" {
		t.Fatalf("unexpected %+v", r)
	}
	s.send(t, `{"id":2,"op":"token"}`)
	if r := s.next(t); !r.OK {
		t.Fatalf("unexpected %+v", r)
	}
}

func TestClosedInputStopsTheNodeSoNoOrphanOutlivesTheApp(t *testing.T) {
	fake := &fakeBackend{}
	s := open(t, fake)
	s.next(t)
	s.in.Close()
	select {
	case err := <-s.done:
		if err != nil {
			t.Fatalf("clean end expected, got %v", err)
		}
	case <-time.After(3 * time.Second):
		t.Fatal("Serve did not return")
	}
	fake.mu.Lock()
	defer fake.mu.Unlock()
	if fake.stopped != 1 {
		t.Fatalf("node stopped %d times", fake.stopped)
	}
}

type stuckStop struct{ fakeBackend }

func (s *stuckStop) Stop() { select {} }

func TestAStopThatNeverReturnsDoesNotKeepTheHelperAliveAfterTheAppIsGone(t *testing.T) {
	old := stopGrace
	stopGrace = 100 * time.Millisecond
	defer func() { stopGrace = old }()
	inR, inW := io.Pipe()
	outR, outW := io.Pipe()
	go io.Copy(io.Discard, outR)
	done := make(chan error, 1)
	go func() { done <- Serve(inR, outW, &stuckStop{}) }()
	inW.Close()
	select {
	case <-done:
	case <-time.After(3 * time.Second):
		t.Fatal("Serve waited for a stuck stop")
	}
}
