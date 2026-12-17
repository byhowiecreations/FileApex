package com.fileapex.ui.arrival

import androidx.compose.ui.graphics.toAwtImage
import com.fileapex.data.settings.ArrivalStyle
import com.fileapex.di.FileApexServices
import com.fileapex.domain.preview.RemoteThumbnailPolicy
import com.fileapex.platform.DesktopLifecycleLog
import com.fileapex.platform.DesktopPlatformPaths
import com.fileapex.platform.MacNsWindowFrame
import com.fileapex.platform.Win32OverlayWindow
import com.fileapex.platform.WindowFrame
import com.fileapex.platform.decodeThumbnailBitmap
import com.fileapex.ui.dnd.TransferMotion
import com.fileapex.ui.motion.SystemReducedMotion
import com.fileapex.util.cancellableCatching
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.JPanel
import javax.swing.JWindow
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.math.atan2

/**
 * Plays the Skia light-field arrival animation when a file lands on desktop: a luminous bezel bloom and
 * 3D-unfolding thumbnail card rendered in a single click-through overlay window (AppKit NSWindow on macOS,
 * Win32 layered window on Windows, transparent overlay on Linux). Never blocks the caller or UI thread.
 */
object ArrivalOverlay {
    private const val FRAME_MS = 16
    private const val OVERLAY_READY_TIMEOUT_MS = 500L
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "fileapex-arrival").apply { isDaemon = true } }
    private val batchScheduler = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "fileapex-arrival-batch").apply { isDaemon = true } }
    private val batchLock = Any()
    private val batcher = ArrivalBatcher()
    private var pendingFlush: ScheduledFuture<*>? = null

    fun show(fileNames: List<String>, localPaths: List<String>, senderName: String? = null) {
        if (fileNames.isEmpty() || GraphicsEnvironment.isHeadless()) return
        val fx = FileApexServices.settings.transferEffects
        if (!fx.arrivalAnimationEnabled.value) return
        synchronized(batchLock) {
            val now = System.currentTimeMillis()
            batcher.add(fileNames, localPaths, senderName, now)
            pendingFlush?.cancel(false)
            val delayMs = (batcher.nextDueMs() - now).coerceAtLeast(0L)
            pendingFlush = batchScheduler.schedule({ flushBatch() }, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun flushBatch() {
        val batch = synchronized(batchLock) { batcher.flushIfDue(System.currentTimeMillis()) } ?: return
        val fx = FileApexServices.settings.transferEffects
        if (!fx.arrivalAnimationEnabled.value) return
        val label = ArrivalChip.label(batch.fileNames)
        enqueuePlay(
            label = label,
            firstFileName = batch.fileNames.first(),
            firstPath = batch.localPaths.firstOrNull(),
            count = batch.fileNames.size,
            senderName = batch.senderName,
            style = fx.arrivalStyle.value,
            edge = fx.arrivalEdge.value,
            playSound = fx.arrivalSoundEnabled.value
        )
    }

    /** Triggers a live sample arrival overlay using the current Settings choices. */
    fun preview() {
        if (GraphicsEnvironment.isHeadless()) return
        val fx = FileApexServices.settings.transferEffects
        enqueuePlay(
            label = "FileApex_Photo.jpg",
            firstFileName = "FileApex_Photo.jpg",
            firstPath = null,
            count = 1,
            senderName = "Preview",
            style = fx.arrivalStyle.value,
            edge = fx.arrivalEdge.value,
            playSound = fx.arrivalSoundEnabled.value
        )
    }

    private fun enqueuePlay(
        label: String,
        firstFileName: String,
        firstPath: String?,
        count: Int,
        senderName: String?,
        style: ArrivalStyle,
        edge: com.fileapex.data.settings.ArrivalEdge,
        playSound: Boolean
    ) {
        worker.execute {
            cancellableCatching("ArrivalOverlay play") {
                val route = ArrivalTargets.resolve(style, edge)
                val reduced = SystemReducedMotion.isReduced()
                val content = ArrivalChip.Content(label, thumbnailOf(firstFileName, firstPath, route.side), count)
                if (playSound) ArrivalSound.playAsync()
                val finished = CountDownLatch(1)
                SwingUtilities.invokeLater { play(content, route, senderName, reduced, finished, route.fullScreenLayer) }
                finished.await(durationMs(route.style) + OVERLAY_READY_TIMEOUT_MS + 2_000L, TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun durationMs(style: ArrivalStyle): Int = when (style) {
        ArrivalStyle.DropIn -> TransferMotion.DROP_IN_MS
        ArrivalStyle.LightField -> TransferMotion.LIGHT_FIELD_MS
        ArrivalStyle.WarpDissolve -> TransferMotion.WARP_DISSOLVE_MS
        ArrivalStyle.OrbitalSlingshot -> TransferMotion.ORBITAL_SLINGSHOT_MS
        ArrivalStyle.NotchIsland -> TransferMotion.NOTCH_ISLAND_MS
        ArrivalStyle.NotchTuck -> TransferMotion.NOTCH_TUCK_MS
        ArrivalStyle.Minimal -> TransferMotion.MINIMAL_MS
    }

    private fun thumbnailOf(name: String, path: String?, side: Int): BufferedImage? {
        if (path == null) return null
        val mime = RemoteThumbnailPolicy.inferMimeType(name, "")
        return decodeThumbnailBitmap(path, mime, side * 2)?.toAwtImage()
    }

    private class FramePanel(size: Dimension) : JPanel() {
        private var frame: BufferedImage? = null

        init {
            isOpaque = false
            isDoubleBuffered = true
            preferredSize = size
        }

        fun updateFrame(image: BufferedImage?) {
            frame = image
            repaint()
        }

        override fun paintComponent(g: Graphics) {
            val g2 = g.create() as Graphics2D
            try {
                // Src replaces transparent backing buffer pixels cleanly without flickering windows underneath.
                g2.composite = AlphaComposite.Src
                val img = frame
                if (img != null) {
                    g2.drawImage(img, 0, 0, width, height, null)
                } else {
                    g2.color = Color(0, 0, 0, 0)
                    g2.fillRect(0, 0, width, height)
                }
            } finally {
                g2.dispose()
            }
        }
    }

    private fun play(
        content: ArrivalChip.Content,
        route: ArrivalTargets.Route,
        senderName: String?,
        reduced: Boolean,
        finished: CountDownLatch,
        layer: Boolean
    ) {
        val box = ArrivalChip.boxSize(route.side)
        val duration = durationMs(route.style)
        val bounds = route.overlayBounds
        val winW = if (layer) bounds.width.toInt() else box
        val winH = if (layer) bounds.height.toInt() else box
        val panel = FramePanel(Dimension(winW, winH))
        val window = JWindow()
        window.isAlwaysOnTop = true
        window.focusableWindowState = false
        window.background = Color(0, 0, 0, 0)
        window.rootPane.putClientProperty("Window.shadow", false)
        window.contentPane = panel
        window.pack()

        val ready = AtomicBoolean(!layer)
        val gaveUp = AtomicBoolean(false)

        fun localOf(at: Pt): Pt = if (layer) Pt(at.x - bounds.x, at.y - bounds.y) else Pt(box / 2.0, box / 2.0)
        fun place(at: Pt) {
            if (!layer) window.setLocation((at.x - box / 2).toInt(), (at.y - box / 2).toInt())
        }

        place(route.start)
        if (layer) window.setLocation(bounds.x.toInt(), bounds.y.toInt())
        window.isVisible = true

        if (layer) {
            when {
                DesktopPlatformPaths.isMacOs() -> {
                    MacNsWindowFrame.makeClickThroughOverlay(
                        window,
                        WindowFrame(bounds.x.toFloat(), bounds.y.toFloat(), bounds.width.toFloat(), bounds.height.toFloat())
                    ) { ok -> if (ok) ready.set(true) else gaveUp.set(true) }
                }
                DesktopPlatformPaths.isWindows() -> {
                    if (Win32OverlayWindow.makeClickThrough(window)) ready.set(true) else gaveUp.set(true)
                }
                else -> ready.set(true)
            }
        }

        val shownAt = System.nanoTime()
        var startedAt = 0L
        var lastPose: TransferMotion.TransferPose? = null
        val localPortal = localOf(route.portalOrigin)
        val warpAngleRad = atan2(route.exitTarget.y - route.target.y, route.exitTarget.x - route.target.x)
        val timer = Timer(FRAME_MS, null)
        timer.addActionListener {
            if (!ready.get()) {
                val waited = (System.nanoTime() - shownAt) / 1_000_000L
                if (gaveUp.get() || waited > OVERLAY_READY_TIMEOUT_MS) {
                    DesktopLifecycleLog.log("ArrivalOverlay: click-through layer unavailable (${if (gaveUp.get()) "refused" else "timed out"}), using a moving window")
                    timer.stop()
                    window.dispose()
                    play(content, route, senderName, reduced, finished, layer = false)
                }
                return@addActionListener
            }
            if (startedAt == 0L) startedAt = System.nanoTime()
            val progress = ((System.nanoTime() - startedAt) / 1_000_000f / duration).coerceIn(0f, 1f)
            val pose = when (route.style) {
                ArrivalStyle.DropIn -> TransferMotion.dropInArrival(progress, route.edge, reduced)
                ArrivalStyle.LightField -> TransferMotion.lightFieldArrival(progress, route.edge, reduced)
                ArrivalStyle.WarpDissolve -> TransferMotion.warpDissolveArrival(progress, route.edge, reduced)
                ArrivalStyle.OrbitalSlingshot -> TransferMotion.orbitalSlingshotArrival(progress, route.edge, reduced)
                ArrivalStyle.NotchIsland -> TransferMotion.notchIslandArrival(progress, reduced)
                ArrivalStyle.NotchTuck -> TransferMotion.notchTuckArrival(progress, route.edge, reduced)
                ArrivalStyle.Minimal -> TransferMotion.minimalArrival(progress, reduced)
            }
            if (pose != lastPose) {
                lastPose = pose
                val at = ArrivalGeometry.positionWithExit(
                    route.start, route.target, route.exitTarget, pose.travel, pose.exitTravel, route.sway,
                    exitArc = if (route.style == ArrivalStyle.OrbitalSlingshot) pose.arc else 0f
                )
                place(at)
                val img = if (route.style == ArrivalStyle.NotchIsland) {
                    SkiaArrivalRenderer.renderNotchIsland(
                        width = winW,
                        height = winH,
                        content = content,
                        pose = pose,
                        portalOrigin = localPortal,
                        side = route.side,
                        senderSubtitle = senderName
                    )
                } else {
                    SkiaArrivalRenderer.renderFrame(
                        width = winW,
                        height = winH,
                        content = content,
                        pose = pose,
                        cardCenter = localOf(at),
                        portalOrigin = localPortal,
                        side = route.side,
                        senderSubtitle = senderName,
                        warpAngleRad = warpAngleRad
                    )
                }
                panel.updateFrame(img)
            }
            if (progress >= 1f) {
                timer.stop()
                window.dispose()
                finished.countDown()
            }
        }
        timer.start()
    }
}
