package com.fileapex.data.db

/** The Docker daemon identifies itself with this client version. */
fun PairedDeviceEntity.isDockerNode(): Boolean = com.fileapex.domain.peer.DockerNode.isClientVersion(clientVersion)

/** What the device runs: a Docker node reports it in [PairedDeviceEntity.appVersion], every other device in [PairedDeviceEntity.clientVersion]. */
val PairedDeviceEntity.realVersion: String
    get() = if (isDockerNode()) appVersion.trim() else clientVersion.trim()
