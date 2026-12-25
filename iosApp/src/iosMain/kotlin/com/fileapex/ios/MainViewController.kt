package com.fileapex.ios

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.fileapex.App
import com.fileapex.di.FileApexServices
import com.fileapex.domain.transfer.ContinuedTransferPresenter
import com.fileapex.platform.IosAppLifecycle
import com.fileapex.platform.IosBootstrap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import com.fileapex.platform.IosExternalFolders
import com.fileapex.platform.IosPush
import com.fileapex.platform.IosShareSnapshot
import com.fileapex.update.currentAppVersionName
import platform.Foundation.NSData
import platform.UIKit.UIViewController

@OptIn(ExperimentalComposeUiApi::class)
fun MainViewController(continuedTransfers: ContinuedTransferPresenter): UIViewController {
    IosBootstrap.begin()
    IosAppLifecycle.install()
    // The separate render thread can deadlock with the Kotlin collector, see IosRenderThreadGuardTest.
    return ComposeUIViewController(configure = { parallelRendering = false }) { IosRoot(continuedTransfers) }
}

fun pushAddressArrived(token: NSData) = IosPush.addressArrived(token)

fun pushAddressRefused(reason: String) = IosPush.addressRefused(reason)

@Composable
private fun IosRoot(continuedTransfers: ContinuedTransferPresenter) {
    var ready by remember { mutableStateOf(FileApexServices.isBootstrapComplete) }
    LaunchedEffect(Unit) {
        FileApexServices.awaitBootstrap()
        ready = true
    }
    if (!ready) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    LaunchedEffect(Unit) {
        IosShareSnapshot.start()
        IosAppLifecycle.continueTransfers(continuedTransfers)
        IosPush.start(this)
        withContext(Dispatchers.IO) { IosExternalFolders.install() }
    }
    App(
        hasStoragePermission = true,
        onRequestStoragePermission = {},
        onOpenStorageSettings = {},
        onStartShareServer = {},
        onStopShareServer = {},
        onExitApp = {},
        appVersionName = currentAppVersionName()
    )
}
