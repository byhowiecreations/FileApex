package main

import "testing"

func TestPrivilegeTarget(t *testing.T) {
	cases := []struct {
		name         string
		euid         int
		dirUID, dirGID uint32
		want         privilegePlan
	}{
		{"already not root", 1000, 0, 0, privilegePlan{}},
		{"already not root, any owner", 99, 99, 100, privilegePlan{}},
		{"root over a root owned folder hands it to the service account", 0, 0, 0, privilegePlan{Drop: true, UID: serviceID, GID: serviceID}},
		{"root over a folder owned by uid 0 with another group is still root owned", 0, 0, 100, privilegePlan{Drop: true, UID: serviceID, GID: serviceID}},
		{"root over a folder a user already owns keeps that owner", 0, 99, 100, privilegePlan{Drop: true, UID: 99, GID: 100}},
		{"root over a folder owned by the service account", 0, serviceID, serviceID, privilegePlan{Drop: true, UID: serviceID, GID: serviceID}},
		{"a user owner with group root takes the user id as its group", 0, 1000, 0, privilegePlan{Drop: true, UID: 1000, GID: 1000}},
	}
	for _, c := range cases {
		if got := privilegeTarget(c.euid, c.dirUID, c.dirGID); got != c.want {
			t.Errorf("%s: got %+v, want %+v", c.name, got, c.want)
		}
	}
}

func TestStayRootOnlyWhenAskedFor(t *testing.T) {
	for value, want := range map[string]bool{"1": true, "true": true, "TRUE": true, "yes": false, "": false, "0": false} {
		if got := wantsToStayRoot(value); got != want {
			t.Errorf("wantsToStayRoot(%q) = %v, want %v", value, got, want)
		}
	}
}
