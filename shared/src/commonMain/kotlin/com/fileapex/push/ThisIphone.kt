package com.fileapex.push

import kotlinx.coroutines.flow.MutableStateFlow

/** What Apple and the owner last said about notifications for this iPhone; stays null on every other platform. */
object ThisIphone {
    /** Empty once the owner turned notifications off for FileApex in the iPhone's Settings. */
    val address = MutableStateFlow<PushAddress?>(null)

    var openSettings: () -> Unit = {}
}
