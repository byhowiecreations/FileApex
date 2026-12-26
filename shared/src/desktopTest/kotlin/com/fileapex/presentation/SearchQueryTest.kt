package com.fileapex.presentation

import com.fileapex.data.settings.ExplorerSortMode
import com.fileapex.domain.model.RemoteFileItem
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryTest {
    private fun file(name: String, size: Long) = RemoteFileItem(name, "/x/$name", size, 1L, false, "")
    private val listing = listOf(
        file("report.pdf", 500), file("Report draft.PDF", 5_000_000), file("report.txt", 2_100_000),
        file("movie.mkv", 3_000_000_000), file("archive.tar.gz", 10), RemoteFileItem("pdf report", "/x/pdf report", 0, 1L, true, "inode/directory")
    )

    private fun find(query: String) = ExplorerListOrdering.apply(listing, query, ExplorerSortMode.Name).map { it.name }

    @Test
    fun plainTextIsStillOnePhrase() {
        assertEquals(listOf("Report draft.PDF"), find("report draft"))
        assertEquals(emptyList<String>(), find("draft report"))
        assertEquals("a time or a web address is text", listOf("x 10:30.txt"), ExplorerListOrdering.apply(listOf(file("x 10:30.txt", 1)), "10:30", ExplorerSortMode.Name).map { it.name })
    }

    @Test
    fun extPicksFilesByExtensionAndNeverFolders() {
        assertEquals(listOf("Report draft.PDF", "report.pdf"), find("ext:pdf"))
        assertEquals(listOf("Report draft.PDF", "report.pdf", "report.txt"), find("ext:.pdf,txt"))
        assertEquals(listOf("archive.tar.gz"), find("EXT:tar.gz"))
    }

    @Test
    fun sizeComparesInTheUnitsTheAppShows() {
        assertEquals(listOf("movie.mkv"), find("size:>100mb"))
        assertEquals(listOf("archive.tar.gz", "report.pdf"), find("size:<1kb"))
        assertEquals(listOf("movie.mkv", "Report draft.PDF", "report.txt"), find("size:2m"))
        assertEquals(listOf("report.txt"), find("size:>=1.5mb size:<3mb"))
        assertTrue(SearchQuery.parse("size:<=1kb", unitBase = 1024).matches(listOf("a"), "a", 1024))
        assertFalse(SearchQuery.parse("size:<=1kb", unitBase = 1000).matches(listOf("a"), "a", 1024))
    }

    @Test
    fun anExclamationMarkLeavesOut() {
        assertEquals(listOf("pdf report", "report.pdf", "report.txt"), find("report !draft"))
        assertEquals(listOf("report.txt"), find("report ext:pdf,txt !ext:pdf"))
        assertEquals("folders stay when only an extension is left out", listOf("pdf report", "report.txt"), find("report !ext:pdf"))
    }

    @Test
    fun quotesKeepWordsTogether() {
        val more = listing + file("draft v2 report.txt", 1) + file("v2 draft.txt", 1)
        fun find(query: String) = ExplorerListOrdering.apply(more, query, ExplorerSortMode.Name).map { it.name }
        assertEquals(listOf("v2 draft.txt"), find("draft !\"draft v2\" ext:txt"))
        assertEquals("two phrases, any order", listOf("draft v2 report.txt"), find("\"report\" \"draft v2\""))
        assertEquals("quoted text is never a filter", emptyList<String>(), find("\"ext:pdf\""))
        assertEquals("still being typed", listOf("draft v2 report.txt"), find("\"draft v2"))
        assertEquals("a quote inside a word is text", listOf("5\" disk.txt"), ExplorerListOrdering.apply(listOf(file("5\" disk.txt", 1)), "5\" disk", ExplorerSortMode.Name).map { it.name })
        assertTrue(SearchQuery.parse("!\"").isEmpty)
    }

    @Test
    fun wordsAndFiltersCombineInAnyOrder() {
        assertEquals(listOf("Report draft.PDF"), find("ext:pdf report size:>1mb"))
    }

    @Test
    fun aFilterStillBeingTypedDoesNotEmptyTheList() {
        for (half in listOf("ext:", "size:", "size:>", "!", "!ext:", "ext:,")) {
            assertEquals(half, 3 + 1, find("report $half").size)
            assertTrue(half, SearchQuery.parse(half).isEmpty)
        }
    }

    @Test
    fun aSizeThatIsNoNumberIsText() {
        assertEquals(emptyList<String>(), find("size:large"))
    }

    @Test
    fun theBoardFiltersAttachments() {
        val texts = listOf("the plan", "plan.pdf", "Laptop")
        assertTrue(SearchQuery.parse("ext:pdf plan").matches(texts, "plan.pdf", 10))
        assertFalse(SearchQuery.parse("ext:pdf").matches(listOf("text only .pdf"), null, null))
        assertFalse(SearchQuery.parse("!laptop").matches(texts, "plan.pdf", 10))
    }

    @Test
    fun subfoldersAreSearchedWithFilterWords() {
        val root = Files.createTempDirectory("fa125").toFile()
        try {
            root.resolve("a/b").mkdirs()
            root.resolve("a/b/deep.pdf").writeText("1234")
            root.resolve("a/top.txt").writeText("1")
            assertEquals(listOf("deep.pdf"), LocalRecursiveSearch.search(root.absolutePath, "ext:pdf", ExplorerSortMode.Name).files.map { it.name })
            assertTrue(LocalRecursiveSearch.search(root.absolutePath, "ext:", ExplorerSortMode.Name).files.isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }
}
