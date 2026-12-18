package com.fileapex.platform

import com.fileapex.domain.launch.DesktopLaunchRequest

/**
 * The background service: the same process that owns the database, keys, share server and CLI, running with no window.
 * A normal launch while it runs asks it for the window instead of starting a second app.
 */
object DesktopServiceMode {
    const val FLAG = "--headless"

    fun isRequested(args: Array<String>): Boolean = args.any { it.equals(FLAG, ignoreCase = true) }

    fun supportedOn(os: DesktopPlatformPaths.DesktopOs): Boolean = os != DesktopPlatformPaths.DesktopOs.Windows

    /**
     * With the service switched on, a normal launch is the service plus its window instead of a window app. A command line
     * word never is: the CLI runs its own short process whatever is switched on.
     */
    fun launchAsService(args: Array<String>, os: DesktopPlatformPaths.DesktopOs, serviceEnabled: Boolean, isCli: Boolean = false): Boolean =
        serviceEnabled && !isCli && supportedOn(os) && !isRequested(args)

    /** A window owner cannot become a service: a headless start gets a refusal the starter reports, nothing is queued. */
    fun windowOwnerReceive(offer: (DesktopLaunchRequest) -> Boolean): (DesktopLaunchRequest) -> Boolean = { request ->
        if (FLAG in request.args.map { it.lowercase() }) false else offer(request)
    }

    /**
     * What the service does with a launch request: a second service start and a start at sign-in change nothing, anything
     * else is queued and then gets the window. A request that cannot be shown is refused, so the starter says so. An
     * activating request also reveals the window itself: a window hidden in the tray does not recompose, so the queued
     * request alone would never reach it.
     */
    fun headlessOwnerReceive(
        offer: (DesktopLaunchRequest) -> Boolean,
        openWindow: (DesktopLaunchRequest) -> Boolean,
        reveal: (DesktopLaunchRequest) -> Unit
    ): (DesktopLaunchRequest) -> Boolean = { request ->
        when {
            FLAG in request.args.map { it.lowercase() } -> true
            !request.activate && request.args.isEmpty() -> true
            else -> (offer(request) && openWindow(request)).also { shown -> if (shown && request.activate) reveal(request) }
        }
    }
}
