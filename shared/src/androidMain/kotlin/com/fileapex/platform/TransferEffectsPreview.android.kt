package com.fileapex.platform

import com.fileapex.ui.dnd.FlickBus
import com.fileapex.ui.dnd.ForegroundArrival

actual fun previewTransferArrivalEffect() {
    FlickBus.postArrival(ForegroundArrival("FileApex_Photo.jpg", null, 1))
}
