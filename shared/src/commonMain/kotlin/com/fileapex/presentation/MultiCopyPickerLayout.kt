package com.fileapex.presentation

import com.fileapex.domain.transfer.MultiCopyDeviceOption

object MultiCopyPickerLayout {
    fun columns(options: List<MultiCopyDeviceOption>, twoColumns: Boolean): List<List<MultiCopyDeviceOption>> {
        val ordered = options.filter { it.isLocal } +
            options.filterNot { it.isLocal }.sortedBy { it.deviceName.lowercase() }
        if (!twoColumns) return listOf(ordered)
        return listOf(
            ordered.filterIndexed { index, _ -> index % 2 == 0 },
            ordered.filterIndexed { index, _ -> index % 2 == 1 }
        )
    }
}
