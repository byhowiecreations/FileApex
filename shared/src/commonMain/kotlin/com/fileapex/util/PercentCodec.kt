package com.fileapex.util

/** Form-style percent encoding of UTF-8: letters, digits and `.-*_` stay, a space becomes `+`, everything else is `%XX`. */
fun percentEncode(text: String): String = buildString {
    for (byte in text.encodeToByteArray()) {
        val value = byte.toInt() and 0xff
        val c = value.toChar()
        when {
            c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '.' || c == '-' || c == '*' || c == '_' -> append(c)
            c == ' ' -> append('+')
            else -> append('%').append(HEX[value ushr 4]).append(HEX[value and 15])
        }
    }
}

/** The inverse of [percentEncode]; `+` is a space. Throws IllegalArgumentException on a `%` not followed by two hex digits. */
fun percentDecode(text: String): String {
    val result = StringBuilder(text.length)
    val pending = ByteArray(text.length / 3 + 1)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c != '%') {
            result.append(if (c == '+') ' ' else c)
            i++
            continue
        }
        var count = 0
        while (i < text.length && text[i] == '%') {
            require(i + 2 < text.length) { "Incomplete percent escape" }
            val high = text[i + 1].digitToIntOrNull(16)
            val low = text[i + 2].digitToIntOrNull(16)
            require(high != null && low != null) { "Illegal percent escape" }
            pending[count++] = ((high shl 4) or low).toByte()
            i += 3
        }
        result.append(pending.decodeToString(0, count))
    }
    return result.toString()
}

private const val HEX = "0123456789ABCDEF"
