package main

import "strings"

// serviceID is the account the Docker image creates and the daemon runs as when the data folder belongs to root.
const serviceID uint32 = 10001

type privilegePlan struct {
	Drop bool
	UID  uint32
	GID  uint32
}

// privilegeTarget says who the daemon runs as. A process that is not root stays as it is. A data folder some user
// already owns keeps that owner, so a Unraid or NAS folder is not renamed to a new id; a root owned folder goes to the
// service account. Either way the files an earlier root run left inside are handed to that account, because it would
// otherwise be locked out of the keys it wrote as root.
func privilegeTarget(euid int, dirUID, dirGID uint32) privilegePlan {
	if euid != 0 {
		return privilegePlan{}
	}
	if dirUID == 0 {
		return privilegePlan{Drop: true, UID: serviceID, GID: serviceID}
	}
	gid := dirGID
	if gid == 0 {
		gid = dirUID
	}
	return privilegePlan{Drop: true, UID: dirUID, GID: gid}
}

// wantsToStayRoot is the owner's explicit choice, FILEAPEX_RUN_AS_ROOT=1, for a volume that cannot be handed over.
func wantsToStayRoot(value string) bool {
	value = strings.TrimSpace(value)
	return value == "1" || strings.EqualFold(value, "true")
}
