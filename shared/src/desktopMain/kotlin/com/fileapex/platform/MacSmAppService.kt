package com.fileapex.platform

/** The Login Items registration of macOS, reached through the tray library. */
internal object MacSmAppService : MacSmAppServiceBridge {
    private val native get() = DesktopMacTrayBridge.native

    override fun isAvailable(): Boolean = DesktopPlatformPaths.isMacOs() && native?.fileapex_sm_service_is_available() == 1

    override fun isEnabled(): Boolean = DesktopPlatformPaths.isMacOs() && native?.fileapex_sm_service_is_enabled() == 1

    override fun setEnabled(enable: Boolean): MacSmAppServiceResult =
        when (native?.fileapex_sm_service_set_enabled(if (enable) 1 else 0)) {
            0 -> MacSmAppServiceResult.OK
            2 -> MacSmAppServiceResult.REQUIRES_APPROVAL
            else -> MacSmAppServiceResult.FAILED
        }
}
