package com.fileapex.ui.explorer

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalFileActionsTest {
    private fun actions(desktop: Boolean, files: Int, folders: Int = 0) =
        LocalFileActions.available(isDesktop = desktop, files = files, folders = folders)

    @Test fun androidOpensWithAndSharesFilesOnly() {
        assertEquals(
            setOf(LocalFileAction.Move, LocalFileAction.Compress, LocalFileAction.Info, LocalFileAction.OpenWith, LocalFileAction.Share),
            actions(desktop = false, files = 1)
        )
        assertEquals(
            setOf(LocalFileAction.Move, LocalFileAction.Compress, LocalFileAction.Info, LocalFileAction.Share),
            actions(desktop = false, files = 3)
        )
        assertEquals(
            setOf(LocalFileAction.Move, LocalFileAction.Compress, LocalFileAction.Info),
            actions(desktop = false, files = 1, folders = 1)
        )
    }

    @Test fun desktopShowsInTheFileManagerAndCopiesPathsForOneItem() {
        assertEquals(
            setOf(LocalFileAction.Move, LocalFileAction.Compress, LocalFileAction.Info, LocalFileAction.ShowInFileManager, LocalFileAction.CopyPath),
            actions(desktop = true, files = 0, folders = 1)
        )
        assertEquals(
            setOf(LocalFileAction.Move, LocalFileAction.Compress, LocalFileAction.Info),
            actions(desktop = true, files = 2)
        )
    }

    @Test fun nothingTickedOffersNothing() {
        assertEquals(emptySet<LocalFileAction>(), actions(desktop = true, files = 0))
    }
}
