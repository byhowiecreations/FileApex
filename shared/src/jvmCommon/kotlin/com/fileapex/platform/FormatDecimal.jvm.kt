package com.fileapex.platform

actual fun formatDecimal(value: Double, fractionDigits: Int): String {
    require(fractionDigits in 0..9) { "fractionDigits out of range" }
    return String.format("%.${fractionDigits}f", value)
}
