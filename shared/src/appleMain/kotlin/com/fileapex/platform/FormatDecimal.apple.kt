package com.fileapex.platform

import com.fileapex.i18n.AppI18n
import platform.Foundation.NSLocale
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSNumberFormatterRoundHalfUp

actual fun formatDecimal(value: Double, fractionDigits: Int): String {
    require(fractionDigits in 0..9) { "fractionDigits out of range" }
    val formatter = NSNumberFormatter().apply {
        numberStyle = NSNumberFormatterDecimalStyle
        locale = NSLocale(AppI18n.locale.tag)
        minimumFractionDigits = fractionDigits.toULong()
        maximumFractionDigits = fractionDigits.toULong()
        roundingMode = NSNumberFormatterRoundHalfUp
        usesGroupingSeparator = false
    }
    return formatter.stringFromNumber(NSNumber(value)) ?: value.toString()
}
