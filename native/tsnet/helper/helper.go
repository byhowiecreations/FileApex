// Package helper serves the tailnet node to the desktop app over a pipe, one JSON object per line, so that a crash of
// the Go runtime ends this process and not the app.
package helper

import (
	"bufio"
	"encoding/json"
	"fmt"
	"io"
	"sync"
	"time"
)

const ProtocolVersion = 1

const maxRequestBytes = 1 << 20

// stopGrace bounds how long the helper waits for the node to stop once the app is gone; a start still looking for the
// coordination server holds the node's lock, and the process must end regardless.
var stopGrace = 3 * time.Second

// Backend is the node the helper drives. The real one is package tsnetbridge.
type Backend interface {
	Start(authKey, dir, hostname string, sharePort int) (string, error)
	Stop()
	Logout() error
	Loopback(host string, port int) (int, error)
	SessionToken() string
	BackendState() string
	AuthURL() string
	SelfIPv4() string
	KeyExpired() bool
	ClearState(dir string) error
	ActiveConnections() int
	Peers() (string, error)
	SetForwardPort(port int)
}

type Request struct {
	ID        int64  `json:"id"`
	Op        string `json:"op"`
	AuthKey   string `json:"authKey,omitempty"`
	Dir       string `json:"dir,omitempty"`
	Hostname  string `json:"hostname,omitempty"`
	SharePort int    `json:"sharePort,omitempty"`
	Host      string `json:"host,omitempty"`
	Port      int    `json:"port,omitempty"`
}

type Reply struct {
	ID         int64  `json:"id"`
	Op         string `json:"op,omitempty"`
	Version    int    `json:"version,omitempty"`
	OK         bool   `json:"ok"`
	Err        string `json:"err,omitempty"`
	IP         string `json:"ip,omitempty"`
	Backend    string `json:"backend,omitempty"`
	KeyExpired bool   `json:"keyExpired,omitempty"`
	AuthURL    string `json:"authUrl,omitempty"`
	Port       int    `json:"port,omitempty"`
	Num        int    `json:"num,omitempty"`
	Text       string `json:"text,omitempty"`
}

// Serve answers requests until in is closed, then stops the node. Requests run concurrently: a poll must not wait for
// a start that is still looking for the coordination server.
func Serve(in io.Reader, out io.Writer, backend Backend) error {
	var writeMu sync.Mutex
	write := func(r Reply) {
		line, err := json.Marshal(r)
		if err != nil {
			line = []byte(fmt.Sprintf(`{"id":%d,"ok":false,"err":"reply not encodable"}`, r.ID))
		}
		writeMu.Lock()
		defer writeMu.Unlock()
		out.Write(append(line, '\n'))
	}
	write(Reply{Op: "ready", Version: ProtocolVersion, OK: true})

	reader := bufio.NewReaderSize(in, 64*1024)
	for {
		line, tooLong, err := readLine(reader)
		if err != nil {
			stopped := make(chan struct{})
			go func() {
				backend.Stop()
				close(stopped)
			}()
			select {
			case <-stopped:
			case <-time.After(stopGrace):
			}
			if err == io.EOF {
				return nil
			}
			return err
		}
		if tooLong {
			write(Reply{OK: false, Err: "bad request"})
			continue
		}
		var request Request
		if json.Unmarshal(line, &request) != nil {
			write(Reply{OK: false, Err: "bad request"})
			continue
		}
		go func() { write(answer(backend, request)) }()
	}
}

func readLine(reader *bufio.Reader) (line []byte, tooLong bool, err error) {
	for {
		part, isPrefix, readErr := reader.ReadLine()
		if readErr != nil {
			return nil, false, readErr
		}
		if len(line)+len(part) > maxRequestBytes {
			tooLong = true
		} else if !tooLong {
			line = append(line, part...)
		}
		if !isPrefix {
			return line, tooLong, nil
		}
	}
}

func answer(backend Backend, request Request) (reply Reply) {
	reply.ID = request.ID
	defer func() {
		if recover() != nil {
			reply = Reply{ID: request.ID, OK: false, Err: "helper panic"}
		}
	}()
	switch request.Op {
	case "start":
		ip, err := backend.Start(request.AuthKey, request.Dir, request.Hostname, request.SharePort)
		if err != nil {
			reply.Err = err.Error()
			return reply
		}
		reply.OK = true
		reply.IP = ip
		fillState(backend, &reply)
	case "poll":
		reply.OK = true
		reply.IP = backend.SelfIPv4()
		fillState(backend, &reply)
	case "stop":
		backend.Stop()
		reply.OK = true
	case "logout":
		if err := backend.Logout(); err != nil {
			reply.Err = err.Error()
			return reply
		}
		reply.OK = true
	case "loopback":
		port, err := backend.Loopback(request.Host, request.Port)
		if err != nil {
			reply.Err = err.Error()
			return reply
		}
		reply.OK = true
		reply.Port = port
	case "token":
		reply.Text = backend.SessionToken()
		reply.OK = reply.Text != ""
	case "clearState":
		if err := backend.ClearState(request.Dir); err != nil {
			reply.Err = err.Error()
			return reply
		}
		reply.OK = true
	case "activeConns":
		reply.OK = true
		reply.Num = backend.ActiveConnections()
	case "peers":
		text, err := backend.Peers()
		if err != nil {
			reply.Err = err.Error()
			return reply
		}
		reply.OK = true
		reply.Text = text
	case "forwardPort":
		backend.SetForwardPort(request.Port)
		reply.OK = true
	default:
		reply.Err = "unknown op"
	}
	return reply
}

func fillState(backend Backend, reply *Reply) {
	reply.Backend = backend.BackendState()
	reply.KeyExpired = backend.KeyExpired()
	reply.AuthURL = backend.AuthURL()
}
