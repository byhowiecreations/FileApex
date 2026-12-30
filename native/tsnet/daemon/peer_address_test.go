package main

import "testing"

// A reinstalled phone: new id and key, the old entry still on the roster at the same address.
func nodeWithOldAndNewPhone(t *testing.T, newIP string) *Node {
	t.Helper()
	n := newTestNode(t, "node", "Node")
	n.peers["old"] = deviceRecord{DeviceID: "old", DeviceName: "HONOR", LastKnownIP: "192.168.1.87", Port: 8080}
	n.peers["new"] = deviceRecord{DeviceID: "new", DeviceName: "HONOR", LastKnownIP: newIP, Port: 8080}
	return n
}

func TestAProvenContactTakesTheAddressFromTheOldEntry(t *testing.T) {
	for _, before := range []string{"192.168.1.87", "", "192.168.1.90"} {
		n := nodeWithOldAndNewPhone(t, before)
		n.provenContact("new", "192.168.1.87:50123")
		if got := n.peers["old"].LastKnownIP; got != "" {
			t.Fatalf("new phone was at %q: the old entry still has %q", before, got)
		}
		if got := n.peers["new"].LastKnownIP; got != "192.168.1.87" {
			t.Fatalf("new phone was at %q: it now has %q", before, got)
		}
		if _, ok := n.peers["old"]; !ok {
			t.Fatal("the old entry is gone, only its address may go")
		}
	}
}

func TestAContactLeavesOtherAddressesAlone(t *testing.T) {
	n := nodeWithOldAndNewPhone(t, "192.168.1.90")
	n.provenContact("new", "192.168.1.90:50123")
	n.provenContact("stranger", "192.168.1.87:50123")
	n.provenContact("new", "127.0.0.1:50123")
	if got := n.peers["old"].LastKnownIP; got != "192.168.1.87" {
		t.Fatalf("the old entry has %q", got)
	}
	if got := n.peers["new"].LastKnownIP; got != "192.168.1.90" {
		t.Fatalf("the new entry has %q", got)
	}
}

func TestAnotherPortAtTheAddressIsAnotherDevice(t *testing.T) {
	n := nodeWithOldAndNewPhone(t, "")
	old := n.peers["old"]
	old.Port = 9090
	n.peers["old"] = old
	n.provenContact("new", "192.168.1.87:50123")
	if got := n.peers["old"].LastKnownIP; got != "192.168.1.87" {
		t.Fatalf("the other device lost its address: %q", got)
	}
}

func TestARelayedProfileDoesNotTakeAnAddressSomeoneHolds(t *testing.T) {
	host, joiner := startedNode(t), startedNode(t)
	link(host, joiner)
	hostAdmits(t, host, joiner)
	id := joiner.deviceID()
	host.mu.Lock()
	host.peers[id] = deviceRecord{DeviceID: id, DeviceName: "HONOR", Port: 8080}
	host.peers["new"] = deviceRecord{DeviceID: "new", DeviceName: "HONOR", LastKnownIP: "192.168.1.87", Port: 8080}
	host.mu.Unlock()

	host.takeProfiles([]nodeState{{DeviceID: id, DeviceName: "HONOR", IPAddress: "192.168.1.87", Port: 8080}})
	if got := host.peers[id].LastKnownIP; got != "" {
		t.Fatalf("the old entry got the address back: %q", got)
	}
	host.takeProfiles([]nodeState{{DeviceID: id, DeviceName: "HONOR", IPAddress: "192.168.1.91", Port: 8080}})
	if got := host.peers[id].LastKnownIP; got != "192.168.1.91" {
		t.Fatalf("a free address was not taken: %q", got)
	}
}
