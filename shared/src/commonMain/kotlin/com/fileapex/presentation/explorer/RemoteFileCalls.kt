package com.fileapex.presentation.explorer

import com.fileapex.data.files.NameConflictChoice
import com.fileapex.di.FileApexServices
import com.fileapex.network.deleteRemote
import com.fileapex.network.moveRemote
import com.fileapex.network.renameRemote
import com.fileapex.network.restoreRemote
import com.fileapex.presentation.BrowseTarget

/** What the explorer can ask another device to do to its files. Defaults go through the app client; tests swap them. */
internal class RemoteFileCalls(
    /** Returns the token for [restore], or null when the other device cannot give the item back. */
    val delete: suspend (BrowseTarget.Remote, String, Boolean) -> String? = { remote, path, permanent ->
        FileApexServices.client.deleteRemote(remote.host, remote.port, path, permanent)
    },
    val restore: suspend (BrowseTarget.Remote, String) -> Unit = { remote, token ->
        FileApexServices.client.restoreRemote(remote.host, remote.port, token)
    },
    val rename: suspend (BrowseTarget.Remote, String, String) -> Unit = { remote, path, name ->
        FileApexServices.client.renameRemote(remote.host, remote.port, path, name)
    },
    val move: suspend (BrowseTarget.Remote, String, String, NameConflictChoice?) -> Unit = { remote, path, directory, choice ->
        FileApexServices.client.moveRemote(remote.host, remote.port, path, directory, choice)
    },
    val createFolder: suspend (BrowseTarget.Remote, String) -> Unit = { remote, path ->
        FileApexServices.client.createDirectory(remote.host, remote.port, path)
    }
)
