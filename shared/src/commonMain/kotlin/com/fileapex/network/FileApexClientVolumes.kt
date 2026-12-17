package com.fileapex.network

import kotlinx.serialization.builtins.ListSerializer

/** The drives the peer shares beside its home folder; empty from a peer that predates drives (404) or shares none. */
suspend fun FileApexClient.listVolumes(host: String, port: Int): List<com.fileapex.platform.StorageVolume> {
    val response = boundGet(
        host = host,
        port = port,
        pathWithQuery = queryPath("/api/v1/files/volumes", host, port, emptyMap()),
        timeoutMs = FileApexClient.LIST_REQUEST_TIMEOUT_MS
    )
    if (response.statusCode == 404) return emptyList()
    rejectPinRequired(response, com.fileapex.i18n.AppI18n.t("pin_required_open_device"))
    requireSuccess(response, "Volumes failed (${response.statusCode}): $host:$port")
    return json.decodeFromString(ListSerializer(com.fileapex.platform.StorageVolume.serializer()), response.body)
}
