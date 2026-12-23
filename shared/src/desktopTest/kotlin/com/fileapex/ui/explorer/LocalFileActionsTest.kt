package com.fileapex.ui.explorer

import com.fileapex.platform.PlatformFeatures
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

    @Test fun theViewerOffersShareForALocalFileOnAPhoneOnly() {
        assertEquals(true, LocalFileActions.viewerCanShare(isDesktop = false, isLocal = true))
        assertEquals(false, LocalFileActions.viewerCanShare(isDesktop = false, isLocal = false))
        assertEquals(false, LocalFileActions.viewerCanShare(isDesktop = true, isLocal = true))
    }

    @Test fun theIPhoneHasOneFolderSoItOffersNoMove() {
        assertEquals(
            setOf(LocalFileAction.Compress, LocalFileAction.Info, LocalFileAction.OpenWith, LocalFileAction.Share),
            LocalFileActions.available(isDesktop = false, files = 1, folders = 0, movable = PlatformFeatures.movesLocalFiles("iOS"))
        )
        assertEquals(true, PlatformFeatures.movesLocalFiles("Android"))
        assertEquals(true, PlatformFeatures.movesLocalFiles("macOS"))
    }

    @Test fun aPictureInTheLibraryOffersOnlyWhatLeavesItAsItIs() {
        assertEquals(
            setOf(LocalFileAction.Info, LocalFileAction.OpenWith, LocalFileAction.Share),
            LocalFileActions.available(isDesktop = false, files = 1, folders = 0, movable = true, readOnly = true)
        )
        assertEquals(false, ExplorerSelectionBarPolicy.showDelete(selectedCount = 2, isPicker = false, isDemo = false, readOnly = true))
    }
}
