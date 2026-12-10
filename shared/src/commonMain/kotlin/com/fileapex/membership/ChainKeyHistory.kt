package com.fileapex.membership

/** Every signing key the chain shows a member held, so a signature made before a rotation still has a key to check against. */
object ChainKeyHistory {
    fun keysOf(records: List<ChainRecord>, deviceId: String): Set<String> {
        val keys = LinkedHashSet<String>()
        for (record in records) {
            if (record.subject == deviceId && record.kind in KEY_KINDS) keys += record.subjectKey
            if (record.actor == deviceId) keys += record.actorKey
        }
        return keys.filterTo(LinkedHashSet()) { it.isNotBlank() && !it.startsWith(ChainMember.LEGACY_KEY_PREFIX) }
    }

    private val KEY_KINDS = setOf(RecordKind.GENESIS, RecordKind.ADMIT, RecordKind.KEY_ROTATE)
}
