package com.fileapex.presentation

import com.fileapex.data.settings.ExplorerGridSize
import com.fileapex.data.settings.ExplorerSort
import com.fileapex.data.settings.ExplorerSortMode
import com.fileapex.domain.model.RemoteFileItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ExplorerListOrderingTest {
    private fun item(name: String, size: Long, modified: Long, dir: Boolean = false) = RemoteFileItem(
        name = name,
        absolutePath = "/root/$name",
        sizeBytes = size,
        lastModified = modified,
        isDirectory = dir,
        mimeType = if (dir) "inode/directory" else "application/octet-stream"
    )

    private val items = listOf(
        item("beta.txt", size = 10, modified = 300),
        item("Alpha.jpg", size = 500, modified = 100),
        item("gamma.pdf", size = 50, modified = 200)
    )

    @Test
    fun nameSortIsCaseInsensitive() {
        val names = ExplorerListOrdering.apply(items, "", ExplorerSortMode.Name).map { it.name }
        assertEquals(listOf("Alpha.jpg", "beta.txt", "gamma.pdf"), names)
    }

    @Test
    fun dateSortIsNewestFirst() {
        val names = ExplorerListOrdering.apply(items, "", ExplorerSortMode.Date).map { it.name }
        assertEquals(listOf("beta.txt", "gamma.pdf", "Alpha.jpg"), names)
    }

    @Test
    fun sizeSortIsLargestFirstAndFoldersFallBackToName() {
        val files = ExplorerListOrdering.apply(items, "", ExplorerSortMode.Size).map { it.name }
        assertEquals(listOf("Alpha.jpg", "gamma.pdf", "beta.txt"), files)
        val dirs = listOf(item("zeta", 4096, 1, dir = true), item("eta", 8192, 2, dir = true))
        assertEquals(
            listOf("eta", "zeta"),
            ExplorerListOrdering.apply(dirs, "", ExplorerSortMode.Size).map { it.name }
        )
    }

    @Test
    fun reversedNameSortRunsZToA() {
        val names = ExplorerListOrdering.apply(items, "", ExplorerSortMode.Name, reversed = true).map { it.name }
        assertEquals(listOf("gamma.pdf", "beta.txt", "Alpha.jpg"), names)
    }

    @Test
    fun reversedDateSortIsOldestFirst() {
        val names = ExplorerListOrdering.apply(items, "", ExplorerSortMode.Date, reversed = true).map { it.name }
        assertEquals(listOf("Alpha.jpg", "gamma.pdf", "beta.txt"), names)
    }

    @Test
    fun reversedSizeSortIsSmallestFirstAndTiesStayAToZ() {
        val files = ExplorerListOrdering.apply(items, "", ExplorerSortMode.Size, reversed = true).map { it.name }
        assertEquals(listOf("beta.txt", "gamma.pdf", "Alpha.jpg"), files)
        val dirs = listOf(item("zeta", 4096, 1, dir = true), item("eta", 8192, 2, dir = true))
        assertEquals(
            listOf("eta", "zeta"),
            ExplorerListOrdering.apply(dirs, "", ExplorerSortMode.Size, reversed = true).map { it.name }
        )
    }

    @Test
    fun typeSortGroupsByExtensionIgnoringCaseThenName() {
        val mixed = listOf(
            item("a.txt", 1, 1), item("c.JPG", 1, 1), item("B.jpg", 1, 1), item("README", 1, 1), item("x.tar.gz", 1, 1)
        )
        assertEquals(
            listOf("README", "x.tar.gz", "B.jpg", "c.JPG", "a.txt"),
            ExplorerListOrdering.apply(mixed, "", ExplorerSortMode.Type).map { it.name }
        )
        assertEquals(
            listOf("a.txt", "B.jpg", "c.JPG", "x.tar.gz", "README"),
            ExplorerListOrdering.apply(mixed, "", ExplorerSortMode.Type, reversed = true).map { it.name }
        )
    }

    @Test
    fun typeSortKeepsFoldersByName() {
        val dirs = listOf(item("zeta", 0, 1, dir = true), item("v1.2", 0, 1, dir = true), item("Alpha", 0, 1, dir = true))
        assertEquals(
            listOf("Alpha", "v1.2", "zeta"),
            ExplorerListOrdering.apply(dirs, "", ExplorerSortMode.Type).map { it.name }
        )
    }

    @Test
    fun choosingTheActiveSortFlipsItsDirectionAndAnotherStartsFresh() {
        val byName = ExplorerSort()
        assertEquals(ExplorerSort(ExplorerSortMode.Name, reversed = true), byName.select(ExplorerSortMode.Name))
        assertEquals(ExplorerSort(ExplorerSortMode.Name, reversed = false), byName.select(ExplorerSortMode.Name).select(ExplorerSortMode.Name))
        assertEquals(ExplorerSort(ExplorerSortMode.Date, reversed = false), byName.select(ExplorerSortMode.Name).select(ExplorerSortMode.Date))
    }

    @Test
    fun theSortChoiceSurvivesStorageAndBadValuesFallBackToName() {
        ExplorerSortMode.entries.forEach { mode ->
            listOf(false, true).forEach { reversed ->
                val sort = ExplorerSort(mode, reversed)
                assertEquals(sort, ExplorerSort.fromStorage(sort.toStorage()))
            }
        }
        assertEquals(ExplorerSort(), ExplorerSort.fromStorage(null))
        assertEquals(ExplorerSort(), ExplorerSort.fromStorage("Shoe:yes"))
        assertEquals(ExplorerSort(ExplorerSortMode.Size), ExplorerSort.fromStorage("size"))
    }

    @Test
    fun filterMatchesSubstringIgnoringCase() {
        val names = ExplorerListOrdering.apply(items, "  ALP ", ExplorerSortMode.Name).map { it.name }
        assertEquals(listOf("Alpha.jpg"), names)
    }

    @Test
    fun recursiveLocalSearchFindsNestedMatchesRespectsSortAndSkipsHidden() {
        val root = Files.createTempDirectory("explorer-rec-search").toFile()
        try {
            val docsSub = File(root, "docs/2026").apply { mkdirs() }
            val reportPdf = File(docsSub, "Quarter_Report.pdf").apply { writeBytes(ByteArray(300)) }
            val topReportDir = File(root, "reports").apply { mkdirs() }
            val nestedReportTxt = File(topReportDir, "summary_report.txt").apply { writeBytes(ByteArray(50)) }
            val otherFile = File(root, "holiday.jpg").apply { writeBytes(ByteArray(1200)) }
            val hiddenDir = File(root, ".git").apply { mkdirs() }
            File(hiddenDir, "report_config.txt").writeText("ignored")

            val result = LocalRecursiveSearch.search(
                rootPath = root.absolutePath,
                query = "report",
                mode = ExplorerSortMode.Size
            )
            assertEquals(listOf("reports"), result.directories.map { it.name })
            assertEquals(listOf(reportPdf.name, nestedReportTxt.name), result.files.map { it.name })
            assertTrue(result.files.none { it.name == otherFile.name })
            assertTrue(result.files.none { it.name == "report_config.txt" })

            val emptyQueryResult = LocalRecursiveSearch.search(root.absolutePath, "   ", ExplorerSortMode.Name)
            assertTrue(emptyQueryResult.directories.isEmpty())
            assertTrue(emptyQueryResult.files.isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun aTypeChipKeepsOnlyThatKindOfFile() {
        val mixed = listOf(
            item("a.jpg", 1, 1), item("b.mp4", 1, 1), item("c.pdf", 1, 1), item("d.png", 1, 1), item("Docs", 0, 1, dir = true)
        )
        assertEquals(
            listOf("a.jpg", "d.png"),
            ExplorerListOrdering.apply(mixed, "", ExplorerSortMode.Name, category = com.fileapex.platform.StorageCategory.Images).map { it.name }
        )
        assertEquals(
            listOf(com.fileapex.platform.StorageCategory.Images, com.fileapex.platform.StorageCategory.Videos, com.fileapex.platform.StorageCategory.Documents),
            ExplorerListOrdering.categoriesIn(mixed)
        )
    }

    @Test fun theGridSizeIsRememberedAndStartsMedium() {
        val store = com.fileapex.notice.MapKvStore()
        val settings = com.fileapex.data.settings.BaseAppSettings(store)
        assertEquals(ExplorerGridSize.Medium, settings.explorer.gridSize.value)
        settings.explorer.setGridSize(ExplorerGridSize.Large)
        assertEquals(ExplorerGridSize.Large, com.fileapex.data.settings.BaseAppSettings(store).explorer.gridSize.value)
        assertEquals(ExplorerGridSize.Medium, ExplorerGridSize.fromStorage("bogus"))
        assertTrue(ExplorerGridSize.Small.minCellDp < ExplorerGridSize.Medium.minCellDp)
        assertTrue(ExplorerGridSize.Medium.minCellDp < ExplorerGridSize.Large.minCellDp)
    }

    @Test fun chipsShowOnlyWhenTheyCanNarrowTheFolder() {
        val images = com.fileapex.platform.StorageCategory.Images
        val videos = com.fileapex.platform.StorageCategory.Videos
        val onlyPhotos = listOf(item("a.jpg", 1, 1), item("b.png", 1, 1))
        assertEquals(emptyList<com.fileapex.platform.StorageCategory>(), ExplorerListOrdering.typeChips(onlyPhotos, active = null))
        assertEquals(listOf(images), ExplorerListOrdering.typeChips(onlyPhotos + item("notes.xyz", 1, 1), active = null))
        assertEquals(listOf(images), ExplorerListOrdering.typeChips(onlyPhotos + item("Docs", 0, 1, dir = true), active = null))
        assertEquals(listOf(images, videos), ExplorerListOrdering.typeChips(onlyPhotos + item("c.mp4", 1, 1), active = null))
        assertEquals(listOf(images, videos), ExplorerListOrdering.typeChips(listOf(item("c.mp4", 1, 1)), active = images))
    }
}
