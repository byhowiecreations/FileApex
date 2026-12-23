package com.fileapex.platform

import com.fileapex.domain.preview.ThumbnailKind
import com.fileapex.io.File
import com.fileapex.io.deleteIfExists
import com.fileapex.io.path
import com.fileapex.io.writeBytes
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private fun pdf(pages: Int): ByteArray {
    val objects = mutableListOf<String>()
    objects += "<< /Type /Catalog /Pages 2 0 R >>"
    objects += "<< /Type /Pages /Kids [${(0 until pages).joinToString(" ") { "${3 + it} 0 R" }}] /Count $pages >>"
    repeat(pages) { objects += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 100] >>" }
    val out = StringBuilder("%PDF-1.4\n")
    val offsets = mutableListOf<Int>()
    objects.forEachIndexed { index, body ->
        offsets += out.length
        out.append("${index + 1} 0 obj\n$body\nendobj\n")
    }
    val xref = out.length
    out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
    offsets.forEach { out.append(it.toString().padStart(10, '0')).append(" 00000 n \n") }
    out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
    return out.toString().encodeToByteArray()
}

class PdfPreviewTest {
    @Test fun applePlatformsRenderPdfs() = assertTrue(canRenderPdf())

    @Test fun eachPageBecomesAPictureAsWideAsRequested() {
        val pages = renderPdfPages(pdf(2), widthPx = 400, maxPages = 10)
        assertEquals(2, pages.size)
        assertEquals(400, pages[0].width)
        assertEquals(200, pages[0].height)
    }

    @Test fun onlyTheRequestedNumberOfPagesIsRendered() {
        assertEquals(1, renderPdfPages(pdf(3), widthPx = 100, maxPages = 1).size)
    }

    @Test fun bytesThatAreNotAPdfRenderNothing() {
        assertEquals(0, renderPdfPages("hello".encodeToByteArray(), widthPx = 100, maxPages = 5).size)
        assertEquals(0, renderPdfPages(ByteArray(0), widthPx = 100, maxPages = 5).size)
    }

    @Test fun aPdfFileThumbnailIsItsFirstPageNoWiderThanTheEdge() {
        val file = File(NSTemporaryDirectory() + NSUUID().UUIDString + ".pdf").also { it.writeBytes(pdf(2)) }
        val thumb = decodeDocumentThumbnail(file.path, ThumbnailKind.Pdf, 128)
        file.deleteIfExists()
        assertNotNull(thumb)
        assertEquals(128, thumb.width)
    }

    @Test fun kindsWithoutADocumentRendererGiveNoThumbnail() {
        assertNull(decodeDocumentThumbnail(NSTemporaryDirectory() + "x.mp3", ThumbnailKind.AudioArt, 128))
        assertNull(decodeDocumentThumbnail(NSTemporaryDirectory() + "missing.pdf", ThumbnailKind.Pdf, 128))
    }
}
