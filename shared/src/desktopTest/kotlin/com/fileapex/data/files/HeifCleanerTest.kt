package com.fileapex.data.files

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** HEIC and AVIF keep picture and details side by side and find both by position, so the details are overwritten in place. */
class HeifCleanerTest {
    @get:Rule val temp = TemporaryFolder()

    private val secret = "SECRETPLACE 47.1 N".toByteArray()
    private val picture = ByteArray(300) { (it * 7).toByte() }

    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0)) { all, part -> all + part }
        return data { writeInt(8 + body.size); write(type.toByteArray(Charsets.ISO_8859_1)); write(body) }
    }

    private fun data(write: DataOutputStream.() -> Unit): ByteArray = ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()

    private class Item(val id: Int, val type: String, val bytes: ByteArray, val inIdat: Boolean = false, val method: Int = if (inIdat) 1 else 0)

    private fun photo(
        items: List<Item>,
        property: ByteArray = box("ispe", ByteArray(12)),
        extraMeta: ByteArray = ByteArray(0),
        after: ByteArray = ByteArray(0),
        mdatFirst: Boolean = false,
        listed: List<Item> = items
    ): ByteArray {
        val ftyp = box("ftyp", "heic".toByteArray(), ByteArray(4), "mif1heic".toByteArray())
        val mdat = box("mdat", *items.filterNot { it.inIdat }.map { it.bytes }.toTypedArray())
        fun meta(mdatStart: Int): ByteArray {
            var inFile = mdatStart + 8
            var inIdat = 0
            val iinf = box("iinf", data { writeInt(0); writeShort(listed.size) }, *listed.map { item ->
                box("infe", data { writeInt(0x02000000); writeShort(item.id); writeShort(0); writeBytes(item.type); writeByte(0); if (item.type == "mime") writeBytes("application/rdf+xml\u0000") })
            }.toTypedArray())
            val iloc = box("iloc", data {
                writeInt(0x01000000); writeShort(0x4400); writeShort(items.size)
                for (item in items) {
                    writeShort(item.id); writeShort(item.method); writeShort(0); writeShort(1)
                    writeInt(if (item.inIdat) inIdat else inFile); writeInt(item.bytes.size)
                    if (item.inIdat) inIdat += item.bytes.size else inFile += item.bytes.size
                }
            })
            val idat = box("idat", *items.filter { it.inIdat }.map { it.bytes }.toTypedArray())
            return box("meta", ByteArray(4), box("hdlr", ByteArray(24)), box("pitm", ByteArray(6)), iinf, box("iprp", box("ipco", property), box("ipma", ByteArray(8))), idat, iloc, extraMeta)
        }
        return if (mdatFirst) ftyp + mdat + meta(ftyp.size) + after else meta(0).size.let { ftyp + meta(ftyp.size + it) + mdat + after }
    }

    private fun clean(bytes: ByteArray, name: String = "a.heic"): ByteArray? {
        val file = File(temp.root, name).apply { writeBytes(bytes) }
        val copy = PhotoCopies.cleaned(file) ?: return null
        assertArrayEquals("the original is untouched", bytes, file.readBytes())
        return copy.readBytes().also { PhotoCopies.discard(copy) }
    }

    private fun refused(bytes: ByteArray) = runCatching { clean(bytes) }.exceptionOrNull() is PhotoNotCleanedException
    private fun hasSecret(bytes: ByteArray) = "SECRETPLACE" in String(bytes, Charsets.ISO_8859_1)
    private fun hasPicture(bytes: ByteArray) = String(picture, Charsets.ISO_8859_1) in String(bytes, Charsets.ISO_8859_1)

    private val details = listOf(Item(1, "hvc1", picture), Item(2, "Exif", secret), Item(3, "mime", secret), Item(4, "mime", secret, inIdat = true), Item(5, "grid", ByteArray(8) { 9 }, inIdat = true))

    @Test fun detailsAreOverwrittenWhereverTheyLieAndThePictureStays() {
        for (mdatFirst in listOf(false, true)) {
            val original = photo(details, mdatFirst = mdatFirst)
            val copy = clean(original)!!
            assertFalse(hasSecret(copy))
            assertTrue(hasPicture(copy))
            assertEquals("nothing moves", original.size, copy.size)
            assertEquals("only the three detail blocks differ", true, original.indices.count { original[it] != copy[it] } <= 3 * secret.size)
        }
    }

    @Test fun descriptionsAndFilmsBesideThePictureGo() {
        val item = listOf(Item(1, "hvc1", picture))
        val named = photo(item, property = box("udes", secret))
        assertFalse(hasSecret(clean(named)!!))
        assertEquals(named.size, clean(named)!!.size)
        val withFilm = photo(item, after = box("mpvd", ByteArray(5000), secret))
        assertEquals("the film at the end is left out", photo(item).size, clean(withFilm)!!.size)
        assertFalse(hasSecret(clean(photo(details, after = box("free", secret)))!!))
    }

    @Test fun aPhotoWithoutDetailsGoesAsItIs() = assertNull(clean(photo(listOf(Item(1, "hvc1", picture)))))

    @Test fun whatIsNotUnderstoodIsRefused() {
        assertTrue("a kind of content nobody knows", refused(photo(listOf(Item(1, "hvc1", picture), Item(2, "zzzz", secret)))))
        assertTrue("details kept by another item", refused(photo(listOf(Item(1, "hvc1", picture), Item(2, "Exif", secret, method = 2)))))
        assertTrue("content that is not listed", refused(photo(details, listed = details.drop(2))))
        assertTrue("another block of text", refused(photo(details, extraMeta = box("xml ", secret))))
        assertTrue("a film", refused(photo(details, after = box("moov", secret) + box("mdat", ByteArray(4)))))
        val whole = photo(details)
        for (cut in listOf(30, 120, 250, whole.size - 4)) assertTrue("cut at $cut", refused(whole.copyOf(cut)))
    }

    @Test fun aRealPhotoKeepsEveryByteButItsDetails() {
        val original = Base64.getDecoder().decode(REAL)
        assertTrue("TestCam" in String(original, Charsets.ISO_8859_1))
        val copy = clean(original)!!
        assertFalse("TestCam" in String(copy, Charsets.ISO_8859_1))
        assertEquals(original.size, copy.size)
        val changed = original.indices.filter { original[it] != copy[it] }
        assertTrue("only the 194 bytes of details", changed.first() >= 503 && changed.last() < 503 + 194)
    }

    private companion object {
        /** 32 x 32 picture written by macOS, with camera details. */
        const val REAL =
            "AAAAJGZ0eXBoZWljAAAAAG1pZjFNaVBybWlhZk1pSEJoZWljAAABw21ldGEAAAAAAAAAIWhkbHIAAAAAAAAAAHBpY3QAAAAAAAAAAAAAAAAAAAAAJGRpbmYAAAAcZHJlZgAAAAAAAAAB" +
            "AAAADHVybCAAAAABAAAADnBpdG0AAAAAAAEAAAA4aWluZgAAAAAAAgAAABVpbmZlAgAAAAABAABodmMxAAAAABVpbmZlAgAAAQACAABFeGlmAAAAABppcmVmAAAAAAAAAA5jZHNjAAIA" +
            "AQABAAAA5mlwcnAAAADFaXBjbwAAABNjb2xybmNseAACAAIABoAAAAAMY2xsaQDLAEAAAAAUaXNwZQAAAAAAAAAgAAAAIAAAAAlpcm90AAAAABBwaXhpAAAAAAMICAgAAABxaHZjQwED" +
            "cAAAALAAAAAAAB7wAPz9+PgAAAsDoAABABdAAQwB//8DcAAAAwCwAAADAAADAB5wJKEAAQAjQgEBA3AAAAMAsAAAAwAAAwAeoBAgQcGMI4h5JFlU3AgIGAKiAAEACUQBwGFyQhAUyQAA" +
            "ABlpcG1hAAAAAAAAAAEAAQaBAgMFhoQAAAAsaWxvYwAAAABEAAACAAEAAAABAAACuQAAAc4AAgAAAAEAAAH3AAAAwgAAAAFtZGF0AAAAAAAAAqAAAAAGRXhpZgAATU0AKgAAAAgABQEP" +
            "AAIAAAAIAAAASgESAAMAAAABAAEAAAFCAAQAAAABAAACAAFDAAQAAAABAAACAIglAAQAAAABAAAAUgAAAABUZXN0Q2FtAAAEAAEAAgAAAAJOAAAAAAIABQAAAAMAAACIAAMAAgAAAAJF" +
            "AAAAAAQABQAAAAMAAACgAAAAAAAAADQAAAABAAAAFgAAAAEAAATSAAAAZAAAAAQAAAABAAAANQAAAAEAABDhAAAAZAAAAcooAa/gKpLTCrADAC5sloAn0IB5SGpGoKxNVNdqohis09h6" +
            "AUO8H8BPm53N1x886Sc8ZeDRQvThO4ask/DIycjsjXUWWEAGHgtTPTIdsULgXDNjXTbayoQP2PzggrsT3opTxAJm2Rbg5EH5pARrMvsns4fjOJN88yeTNr0esBKh8GdAZCNA+qFyT3fn" +
            "5mE/yXlv01LqzWLmgsDNBbR/rJteqzWCMUj5U3rzSCh7+g0XTn4lXE6iFoj2JedNXxJ+UTcRhxePq/532J/0SSVwePU3AQN6xdjMDX1l2ddpZyp96xo8z/L9qnx405LrwzbQARZUfmsJ" +
            "6zvZCSodM0V7nEdvO8bszoWZ4dHqDdp+m7Xw8JLg1VVykp2gtSTaTNfLqS5Jp4hLuqNVgvkXDj4kSKIRGMdITa5TWjIHO99QNWMgTS9tb6Z34vbOWryH8ybb2reoIsI343DYOt8xSxn0" +
            "sEvH7sP/d+ayiuyaXGfDl1/Bs5LsT/w6vK4/hgULvUEJSpxsmWL6KrzNEDV0sBMDRjZrlxzJ5KGdkbnRv65RLU76x4bTMmHZBALI53juXzsuChkoP0Nt0G5vpggyChBonXAIb8Q7//Kd" +
            "xd0AGA=="
    }
}
