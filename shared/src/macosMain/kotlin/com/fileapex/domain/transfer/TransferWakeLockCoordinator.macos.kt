package com.fileapex.domain.transfer

internal actual object TransferWakeLockCoordinator {
    actual fun acquire() {}

    actual fun release() {}

    actual fun releaseAll() {}
}
