package com.fileapex.domain.companion

import com.fileapex.data.settings.AppSettings

/** Owns which paired device is the companion: the default destination for the flick gesture and clipboard auto send. */
object CompanionDevice {
    /**
     * The chosen companion if it is still paired, else the device Simple Home shows ([shownId], also when it picked that
     * one itself), else the last one chosen there ([simpleActiveId]), else the only paired device, else none.
     */
    fun resolve(companionId: String, simpleActiveId: String, pairedIds: Collection<String>, shownId: String = ""): String? {
        val paired = pairedIds.map { it.trim() }.toSet()
        return listOf(companionId, shownId, simpleActiveId)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && it in paired }
            ?: paired.singleOrNull()
    }
}

/** The companion out of [pairedIds], from what is saved, so it is the same in the background as on screen. */
fun AppSettings.companionAmong(pairedIds: Collection<String>): String? =
    CompanionDevice.resolve(companion.deviceId.value, pairLink.activeDeviceId.value, pairedIds, pairLink.shownDeviceId.value)
