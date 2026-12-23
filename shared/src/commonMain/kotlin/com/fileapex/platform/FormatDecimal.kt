package com.fileapex.platform

/** [value] with exactly [fractionDigits] decimals, in the device's own number format (comma or point). */
expect fun formatDecimal(value: Double, fractionDigits: Int): String
