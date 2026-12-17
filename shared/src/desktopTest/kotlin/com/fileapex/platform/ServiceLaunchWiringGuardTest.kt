package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pieces that cannot run in a unit test (the launch entry point and the bootstrap) must still use the tested decisions. */
class ServiceLaunchWiringGuardTest {
    private val main = File("../composeApp/src/desktopMain/kotlin/com/fileapex/Main.kt").readText()
    private val bootstrap = File("src/desktopMain/kotlin/com/fileapex/platform/DesktopBootstrap.kt").readText()

    @Test fun aNormalLaunchAsksTheLaunchDecisionBeforeStartingAWindowApp() = assertTrue(main.contains("DesktopServiceMode.launchAsService("))

    @Test fun theServiceStartedByALaunchHandsThatLaunchToItsOwnReceiver() = assertTrue(main.contains("receive(launch)"))

    @Test fun theWindowAppRegistersItsQuitForTheRestartOffer() = assertTrue(main.contains("DesktopAppQuit"))

    @Test fun theBootstrapInstallsTheSwitchHandler() = assertTrue(bootstrap.contains("BackgroundServiceControl.handler"))
}
