package com.fileapex.domain.transfer

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FolderCompareTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file(root: String, path: String, size: Long = 1) =
        MultiCopySource.Local(path.substringAfterLast('/'), size, "/$root/$path", false, "$root/$path")

    private fun folder(root: String, path: String, error: Throwable? = null) =
        MultiCopySource.Local(path.substringAfterLast('/'), 0, "/$root/$path", true, if (path.isEmpty()) root else "$root/$path", error)

    private fun compare(a: List<MultiCopySource>, b: List<MultiCopySource>) =
        FolderCompare.compare(listOf(folder("A", "")) + a, listOf(folder("B", "")) + b)

    private fun matches(rows: List<FolderDifference>) = rows.associate { it.path to it.match }

    @Test fun everyFileFallsIntoOneGroup() {
        val rows = compare(
            listOf(file("A", "same.txt"), file("A", "size.txt", 1), folder("A", "sub"), file("A", "sub/left.txt")),
            listOf(file("B", "same.txt"), file("B", "size.txt", 2), file("B", "right.txt"), folder("B", "sub"))
        )
        assertEquals(
            mapOf(
                "same.txt" to FolderMatch.SameSize, "size.txt" to FolderMatch.Different,
                "sub/left.txt" to FolderMatch.OnlyFirst, "right.txt" to FolderMatch.OnlySecond
            ),
            matches(rows)
        )
        assertEquals(listOf("sub/left.txt"), FolderCompare.missingInSecond(rows).map { it.relativeDestPath })
        assertEquals(listOf("right.txt"), FolderCompare.missingInFirst(rows).map { it.relativeDestPath })
    }

    @Test fun aMissingFolderComesWithItsContentAndEmptyOnesCount() {
        val rows = compare(listOf(folder("A", "new"), file("A", "new/x.txt"), folder("A", "empty")), emptyList())
        assertEquals(listOf("empty", "new/x.txt"), rows.map { it.path }.sorted())
        assertEquals(listOf("empty", "new/x.txt"), FolderCompare.missingInSecond(rows).map { it.relativeDestPath }.sorted())
    }

    @Test fun namesThatDifferOnlyInCaseAreOneFileAndTheOtherSidesFolderIsUsed() {
        val rows = compare(
            listOf(folder("A", "photos"), file("A", "photos/A.jpg"), file("A", "photos/b.jpg")),
            listOf(folder("B", "Photos"), file("B", "Photos/a.JPG"))
        )
        assertEquals(mapOf("photos/A.jpg" to FolderMatch.SameSize, "photos/b.jpg" to FolderMatch.OnlyFirst), matches(rows))
        assertEquals(listOf("Photos/b.jpg"), FolderCompare.missingInSecond(rows).map { it.relativeDestPath })
    }

    @Test fun twoNamesThatDifferInCaseOnOneSideKeepTheirExactPartner() {
        val rows = compare(listOf(file("A", "a", 1), file("A", "A", 2)), listOf(file("B", "A", 2), file("B", "a", 1)))
        assertEquals(mapOf("a" to FolderMatch.SameSize, "A" to FolderMatch.SameSize), matches(rows))
    }

    @Test fun anAccentWrittenInTwoWaysIsOneName() {
        assertEquals(FolderMatch.SameSize, compare(listOf(file("A", "Mu\u0308ller.txt")), listOf(file("B", "M\u00fcller.txt"))).single().match)
    }

    @Test fun nothingUnderAFolderThatCouldNotBeReadCountsAsMissing() {
        val rows = compare(
            listOf(folder("A", "locked"), file("A", "locked/x.txt"), file("A", "y.txt")),
            listOf(folder("B", "locked", IllegalStateException("no access")))
        )
        assertEquals(mapOf("locked" to FolderMatch.Unreadable, "y.txt" to FolderMatch.OnlyFirst), matches(rows))
        assertEquals(listOf("y.txt"), FolderCompare.missingInSecond(rows).map { it.relativeDestPath })
    }

    @Test fun aFolderThatCannotBeReadAtAllIsAnErrorNotAnEmptyFolder() {
        val failure = runCatching {
            FolderCompare.compare(listOf(folder("A", ""), file("A", "x")), listOf(folder("B", "", IllegalStateException("gone"))))
        }.exceptionOrNull()
        assertEquals("gone", failure?.message)
    }

    @Test fun aFileAgainstAFolderOfTheSameNameIsDifferentAndNotCopied() {
        val rows = compare(listOf(file("A", "x")), listOf(folder("B", "x"), file("B", "x/in.txt")))
        assertEquals(mapOf("x" to FolderMatch.Different), matches(rows))
        assertTrue(FolderCompare.missingInSecond(rows).isEmpty() && FolderCompare.missingInFirst(rows).isEmpty())
    }

    @Test fun checkingTheContentTellsFilesOfOneSizeApart() = runBlocking {
        val rows = compare(
            listOf(file("A", "eq"), file("A", "ne"), file("A", "old"), file("A", "size", 1)),
            listOf(file("B", "eq"), file("B", "ne"), file("B", "old"), file("B", "size", 2))
        )
        val asked = mutableListOf<String>()
        val counts = mutableListOf<Int>()
        val checked = FolderCompare.verify(rows, { source ->
            asked += source.absolutePath
            when (source.absolutePath) {
                "/A/ne" -> "1"
                "/B/old" -> null
                else -> "0"
            }
        }) { counts += it }
        assertEquals(
            mapOf("eq" to FolderMatch.Same, "ne" to FolderMatch.Different, "old" to FolderMatch.SameSize, "size" to FolderMatch.Different),
            matches(checked)
        )
        assertTrue("/A/size" !in asked)
        assertEquals(listOf(1, 2, 3), counts)
    }

    @Test fun realFoldersAreWalkedAndTheCopyLandsInPlace() {
        val a = tmp.newFolder("a").also { it.resolve("sub").mkdirs(); it.resolve("sub/x.txt").writeText("x"); it.resolve(".DS_Store").writeText("z") }
        val b = tmp.newFolder("b")
        val rows = FolderCompare.compare(LocalTransferTree.expandAbsolutePaths(listOf(a.path)), LocalTransferTree.expandAbsolutePaths(listOf(b.path)))
        assertEquals(mapOf("sub/x.txt" to FolderMatch.OnlyFirst), matches(rows))
        val device = MultiCopyDeviceOption("d", "D", true, "", 0, b.path)
        assertEquals(File(b, "sub/x.txt").path, MultiCopyDestinations.preferredPath(FolderCompare.missingInSecond(rows).single(), device))
    }
}
