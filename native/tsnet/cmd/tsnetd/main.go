// Command tsnetd is the desktop tailnet node as a process of its own. The app writes requests to its standard input and
// reads replies from its standard output; everything else the Go runtime or Tailscale prints goes to standard error.
package main

import (
	"os"

	"fileapex.dev/tsnetbridge"
	"fileapex.dev/tsnetbridge/helper"
)

type bridge struct{}

func (bridge) Start(authKey, dir, hostname string, sharePort int) (string, error) {
	return tsnetbridge.Start(authKey, dir, hostname, sharePort)
}
func (bridge) Stop()                                       { tsnetbridge.Stop() }
func (bridge) Logout() error                               { return tsnetbridge.Logout() }
func (bridge) Loopback(host string, port int) (int, error) { return tsnetbridge.Loopback(host, port) }
func (bridge) SessionToken() string                        { return tsnetbridge.SessionToken() }
func (bridge) BackendState() string                        { return tsnetbridge.BackendState() }
func (bridge) AuthURL() string                             { return tsnetbridge.AuthURL() }
func (bridge) SelfIPv4() string                            { return tsnetbridge.SelfIPv4() }
func (bridge) KeyExpired() bool                            { return tsnetbridge.KeyExpired() }
func (bridge) ClearState(dir string) error                 { return tsnetbridge.ClearState(dir) }
func (bridge) ActiveConnections() int                      { return tsnetbridge.ActiveConnections() }
func (bridge) Peers() (string, error)                      { return tsnetbridge.Peers() }
func (bridge) SetForwardPort(port int)                     { tsnetbridge.SetForwardPort(port) }

func main() {
	protocol := os.Stdout
	os.Stdout = os.Stderr
	if err := helper.Serve(os.Stdin, protocol, bridge{}); err != nil {
		os.Stderr.WriteString("tsnetd: " + err.Error() + "\n")
		os.Exit(1)
	}
}
