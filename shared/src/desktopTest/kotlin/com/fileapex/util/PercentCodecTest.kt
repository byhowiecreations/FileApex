package com.fileapex.util

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PercentCodecTest {
    private val samples = listOf("", "plain", "a b+c", "Friédéric & Søn", "日本語", "emoji 😀 ok", "x=1&y=2/3?4#5", "100%", "*-._~!'()")

    @Test fun encodingMatchesTheJdkFormEncoder() {
        for (text in samples) assertEquals(text, URLEncoder.encode(text, "UTF-8"), percentEncode(text))
        val random = Random(3)
        repeat(500) {
            val text = String(CharArray(random.nextInt(20)) { (32 + random.nextInt(600)).toChar() })
            assertEquals(URLEncoder.encode(text, "UTF-8"), percentEncode(text))
        }
    }

    @Test fun decodingMatchesTheJdkFormDecoderAndRoundTrips() {
        for (text in samples) {
            val encoded = URLEncoder.encode(text, "UTF-8")
            assertEquals(URLDecoder.decode(encoded, "UTF-8"), percentDecode(encoded))
            assertEquals(text, percentDecode(percentEncode(text)))
        }
        assertEquals(URLDecoder.decode("a%20b+c%2Fd", "UTF-8"), percentDecode("a%20b+c%2Fd"))
        assertEquals(URLDecoder.decode("caf%C3%A9 é", "UTF-8"), percentDecode("caf%C3%A9 é"))
    }

    @Test fun malformedEscapesAreRejectedLikeTheJdk() {
        for (bad in listOf("%", "%4", "100%", "%zz", "a%4")) {
            assertThrows(IllegalArgumentException::class.java) { URLDecoder.decode(bad, "UTF-8") }
            assertThrows(IllegalArgumentException::class.java) { percentDecode(bad) }
        }
    }
}
