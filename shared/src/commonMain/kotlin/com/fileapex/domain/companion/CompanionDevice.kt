package com.fileapex.domain.companion

/** Owns which paired device is the companion: the default destination for the flick gesture and clipboard auto send. */
object CompanionDevice {
    /** The chosen companion if it is still paired, else the Simple Home device, else none. */
    fun resolve(companionId: String, simpleActiveId: String, pairedIds: Collection<String>): String? {
        val paired = pairedIds.map { it.trim() }.toSet()
        return listOf(companionId, simpleActiveId)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && it in paired }
    }
}
