package com.fileapex.data.files

import com.fileapex.domain.model.RemoteFileItem
import org.junit.Assert.assertEquals
import org.junit.Test

class RenamePlanTest {
    private fun file(name: String, folder: String = "/p") = RemoteFileItem(name, "$folder/$name", 1, 0, false, "")
    private fun folder(name: String) = RemoteFileItem(name, "/p/$name", 0, 0, true, "")

    private fun plan(items: List<RemoteFileItem>, find: String, to: String, taken: Set<String> = emptySet()) =
        RenamePlan.preview(items, find, to, taken) { "2026-07-04" }

    private fun names(items: List<RemoteFileItem>, find: String, to: String) = plan(items, find, to).map { it.newName }

    @Test fun textIsReplacedInTheNameAndNeverInTheExtension() {
        assertEquals(listOf("Trip_1.jpg", "Trip_jpg.jpg"), names(listOf(file("IMG_1.jpg"), file("img_jpg.jpg")), "img", "Trip"))
        assertEquals(listOf("a.jpg"), names(listOf(file("a.jpg")), "jpg", "png"))
    }

    @Test fun nothingToReplaceRemovesTheText() {
        assertEquals(listOf("report.pdf"), names(listOf(file("Copy of report.pdf")), "Copy of ", ""))
    }

    @Test fun withoutATextToFindTheWholeNameIsNewAndTheExtensionStays() {
        assertEquals(listOf("Trip 1.jpg", "Trip 2.PNG", "Trip 3"), names(listOf(file("x.jpg"), file("y.PNG"), folder("My.Folder")), "", "Trip {n}"))
        assertEquals("both empty changes nothing", listOf("x.jpg"), names(listOf(file("x.jpg")), "", ""))
    }

    @Test fun aSpaceTheKeyboardAddedDoesNotEndUpBeforeTheExtension() {
        assertEquals(listOf("Beach 1.jpg"), names(listOf(file("x.jpg")), "", " Beach {n} "))
        assertEquals("a name the text is not in stays as it is", listOf("old .jpg"), names(listOf(file("old .jpg")), "zzz", "y"))
    }

    @Test fun theCounterIsPaddedSoTheOrderHolds() {
        val names = names((1..12).map { file("f$it.txt") }, "", "{n}")
        assertEquals("01.txt", names.first())
        assertEquals("12.txt", names.last())
    }

    @Test fun theDateIsTheFilesOwn() {
        assertEquals(listOf("2026-07-04 beach.jpg"), names(listOf(file("IMG beach.jpg")), "IMG", "{date}"))
    }

    @Test fun aDotFileHasNoExtension() {
        assertEquals(listOf(".zshrc"), names(listOf(file(".bashrc")), "bash", "zsh"))
    }

    @Test fun namesWindowsRefusesAreMarkedWhereTheFolderIsOnWindows() {
        val windows = RemoteFileItem("a.txt", "C:/p/a.txt", 1, 0, false, "")
        for (bad in listOf("a:b", "what?", "a*", "\"a\"", "<a>", "a|b", "CON", "nul", "a\tb")) {
            assertEquals(bad, RenameProblem.Invalid, plan(listOf(windows), "", bad).single().problem)
            assertEquals(bad, null, plan(listOf(file("a.txt")), "", bad).single().problem)
        }
        val folder = RemoteFileItem("f", "D:\\p\\f", 0, 0, true, "")
        assertEquals("Windows drops a dot at the end", RenameProblem.Invalid, plan(listOf(folder), "", "f.").single().problem)
        assertEquals(null, plan(listOf(windows), "", "Console 1.2").single().problem)
    }

    @Test fun clashesAndBadNamesAreMarked() {
        val two = plan(listOf(file("a.txt"), file("b.txt")), "", "same")
        assertEquals(listOf(RenameProblem.Taken, RenameProblem.Taken), two.map { it.problem })
        assertEquals(RenameProblem.Taken, plan(listOf(file("a.txt")), "a", "B", taken = setOf("a.txt", "b.txt")).single().problem)
        assertEquals(RenameProblem.Invalid, plan(listOf(file("a.txt")), "a", "x/y").single().problem)
        assertEquals("an empty name leaves only the extension", RenameProblem.Invalid, plan(listOf(file("a.txt")), "a", "").single().problem)
    }

    @Test fun aNameGivenUpInTheSameRunIsFreeAndAnUnchangedOneIsNoClash() {
        val swap = plan(listOf(file("1.txt"), file("a1.txt")), "a", "", taken = setOf("1.txt", "a1.txt"))
        assertEquals("1.txt keeps its name, so a1 cannot have it", listOf(null, RenameProblem.Taken), swap.map { it.problem })
        val shift = plan(listOf(file("2.txt"), file("1.txt")), "", "{n}", taken = setOf("1.txt", "2.txt"))
        assertEquals(listOf("1.txt", "2.txt"), shift.map { it.newName })
        assertEquals(listOf(null, null), shift.map { it.problem })
    }

    @Test fun theSameNameInTwoFoldersIsNoClash() {
        assertEquals(listOf(null, null), plan(listOf(file("a.txt", "/p"), file("a.txt", "/p/q")), "a", "b").map { it.problem })
    }
}
