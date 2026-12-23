package com.fileapex.ui.dnd

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.ArrivalEdge
import com.fileapex.data.settings.ArrivalStyle
import com.fileapex.di.FileApexServices
import com.fileapex.domain.companion.FlickOutcome
import com.fileapex.domain.companion.FlickSender
import com.fileapex.domain.preview.RemoteThumbnailPolicy
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.stringRes
import com.fileapex.platform.TransferHapticKind
import com.fileapex.platform.decodeThumbnailBitmap
import com.fileapex.platform.rememberTransferHaptics
import com.fileapex.ui.motion.FileApexMotion
import com.fileapex.ui.motion.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val ZONE_HEIGHT = FlickZone.HEIGHT_DP.dp
private val CHIP_TOP_OFFSET = 38.dp
private val CARD_SIZE = 116.dp
private val ARC_WIDTH = 52.dp
private const val THUMBNAIL_EDGE_PX = 256
private val PORTAL_ACCENT = Color(0xFF38BDF8)

private class Flight(val label: String, val start: Offset, val thumbnail: ImageBitmap?, val inbound: Boolean = false)

/**
 * Draws the magnetic top-edge portal during drags, the 3D light-field flight when flicking or receiving a file
 * in the foreground, and the bottom confirmation pill. Takes no touches.
 */
@Composable
fun FlickOverlayHost() {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reduced = LocalReducedMotion.current
    val triggerHaptic = rememberTransferHaptics()
    val progress = remember { Animatable(0f) }
    var flight by remember { mutableStateOf<Flight?>(null) }
    var pill by remember { mutableStateOf<FlickPillStatus?>(null) }
    var companionName by remember { mutableStateOf("") }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var hostTop by remember { mutableStateOf(0f) }
    val statusBarTop = WindowInsets.statusBars.getTop(density)

    LaunchedEffect(Unit) {
        FlickBus.requests.collect { request ->
            val target = FlickSender.resolveTarget()
            if (target == null) {
                pill = FlickPillStatus.Failed(AppI18n.t("flick_no_companion"))
                return@collect
            }
            val thumbnail = withContext(Dispatchers.IO) {
                decodeThumbnailBitmap(request.path, RemoteThumbnailPolicy.inferMimeType(request.label, ""), THUMBNAIL_EDGE_PX)
            }
            val durationMs = TransferMotion.launchDurationMs(request.speedPxPerSec)
            flight = Flight(request.label, request.start, thumbnail, inbound = false)
            pill = FlickPillStatus.Sending(AppI18n.t("flick_sending_to", target.deviceName))
            scope.launch {
                progress.snapTo(0f)
                progress.animateTo(1f, FileApexMotion.decorative(durationMs, reduced))
                flight = null
            }
            scope.launch {
                pill = when (val outcome = FlickSender.send(target, request.path)) {
                    is FlickOutcome.Sent -> FlickPillStatus.Sent(AppI18n.t("flick_sent_to", outcome.deviceName))
                    is FlickOutcome.Failed -> FlickPillStatus.Failed(outcome.message)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        FlickBus.arrivals.collect { notice ->
            val fx = FileApexServices.settings.transferEffects
            if (!fx.arrivalAnimationEnabled.value) return@collect
            val thumbnail = notice.localPath?.let { path ->
                withContext(Dispatchers.IO) {
                    decodeThumbnailBitmap(path, RemoteThumbnailPolicy.inferMimeType(notice.label, ""), THUMBNAIL_EDGE_PX)
                }
            }
            val style = fx.arrivalStyle.value
            val durationMs = when (style) {
                ArrivalStyle.NotchIsland -> TransferMotion.NOTCH_ISLAND_MS
                ArrivalStyle.DropIn -> TransferMotion.DROP_IN_MS
                ArrivalStyle.WarpDissolve -> TransferMotion.WARP_DISSOLVE_MS
                ArrivalStyle.OrbitalSlingshot -> TransferMotion.ORBITAL_SLINGSHOT_MS
                else -> TransferMotion.LIGHT_FIELD_MS
            }
            flight = Flight(notice.label, Offset.Zero, thumbnail, inbound = true)
            triggerHaptic(TransferHapticKind.Arrival)
            scope.launch {
                progress.snapTo(0f)
                progress.animateTo(1f, FileApexMotion.decorative(durationMs, reduced))
                flight = null
            }
        }
    }

    LaunchedEffect(pill) {
        if (pill is FlickPillStatus.Sent || pill is FlickPillStatus.Failed) {
            delay(2_400)
            pill = null
        }
    }
    LaunchedEffect(FlickDragState.active) {
        if (FlickDragState.active) companionName = FlickSender.resolveTarget()?.deviceName.orEmpty()
    }

    val portalOrigin = Offset(size.width / 2f, (statusBarTop / 2f - hostTop).coerceAtLeast(0f))
    val activeStyle = FileApexServices.settings.transferEffects.arrivalStyle.value
    val activePose = flight?.let { current ->
        if (current.inbound) {
            when (activeStyle) {
                ArrivalStyle.NotchIsland -> TransferMotion.notchIslandArrival(progress.value, reduced)
                ArrivalStyle.DropIn -> TransferMotion.dropInArrival(progress.value, ArrivalEdge.TopNotch, reduced)
                ArrivalStyle.WarpDissolve -> TransferMotion.warpDissolveArrival(progress.value, ArrivalEdge.TopNotch, reduced)
                ArrivalStyle.OrbitalSlingshot -> TransferMotion.orbitalSlingshotArrival(progress.value, ArrivalEdge.TopNotch, reduced)
                else -> TransferMotion.lightFieldArrival(progress.value, ArrivalEdge.RightEdge, reduced)
            }
        } else {
            TransferMotion.launch(progress.value, reduced)
        }
    }
    val dragGlow = if (FlickDragState.active) (0.28f + 0.72f * FlickDragState.proximity) else 0f
    val portalGlow = maxOf(dragGlow, activePose?.portalGlow ?: 0f)
    val rippleProgress = activePose?.rippleProgress ?: 0f

    Box(modifier = Modifier.fillMaxSize().onSizeChanged { size = it }.onGloballyPositioned { hostTop = it.positionInRoot().y }) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(ZONE_HEIGHT)
                .flickTopZoneTarget(
                    onActiveChange = { FlickDragState.active = it; if (!it) FlickDragState.reset() },
                    onHoverChange = { FlickDragState.hovering = it },
                    onDrop = { link, position ->
                        FlickDropLink.requestFor(link, position)?.let(FlickBus::post)
                        FlickDropLink.consumes(link)
                    }
                )
        )
        PortalLightField(
            origin = portalOrigin,
            glow = portalGlow,
            rippleProgress = rippleProgress,
            accentColor = PORTAL_ACCENT
        )
        if (FlickDragState.active && FileApexServices.settings.transferEffects.dragToTopEnabled.value) {
            MagneticTopChip(
                companionName = companionName,
                hovering = FlickDragState.hovering,
                proximity = FlickDragState.proximity,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = CHIP_TOP_OFFSET)
            )
        }
        if (flight != null && activePose != null) {
            val current = flight!!
            if (current.inbound && activeStyle == ArrivalStyle.NotchIsland) {
                AndroidNotchIslandCard(
                    flight = current,
                    expand = activePose.islandExpand,
                    statusBarPx = statusBarTop,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            } else {
                val targetX = portalOrigin.x
                val targetY = if (current.inbound) size.height * 0.34f else portalOrigin.y
                val startPos = if (current.inbound) portalOrigin else current.start
                val exitX = size.width + 140f
                val exitY = -120f
                val bowDirection = if (startPos.x < portalOrigin.x) -1f else 1f
                FlightCard(current, activePose, startPos, targetX, targetY, exitX, exitY, bowDirection, density.density)
            }
        }
        pill?.let { status ->
            FlickStatusPill(
                status = status,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 84.dp, start = 20.dp, end = 20.dp)
            )
        }
    }
}

@Composable
private fun AndroidNotchIslandCard(
    flight: Flight,
    expand: Float,
    statusBarPx: Int,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val topClearanceDp = with(density) { statusBarPx.toDp() }.coerceAtLeast(28.dp)
    val cardHeight = topClearanceDp + 84.dp
    val shape = RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp)
    Surface(
        modifier = modifier
            .width(304.dp)
            .height(cardHeight)
            .graphicsLayer {
                translationY = -cardHeight.toPx() * (1f - expand.coerceIn(0f, 1f))
            },
        shape = shape,
        color = Color(0xFF0B1018),
        contentColor = Color.White,
        shadowElevation = 14.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .border(1.2.dp, PORTAL_ACCENT.copy(alpha = 0.55f), shape)
                .padding(top = topClearanceDp + 6.dp, bottom = 14.dp, start = 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF1F3349)),
                contentAlignment = Alignment.Center
            ) {
                val thumb = flight.thumbnail
                if (thumb != null) {
                    Image(bitmap = thumb, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Text(
                        text = flight.label.substringAfterLast('.', "").take(4).uppercase().ifEmpty { "FILE" },
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }
            }
            Text(
                text = flight.label,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun MagneticTopChip(companionName: String, hovering: Boolean, proximity: Float, modifier: Modifier = Modifier) {
    val scale = 0.94f + 0.18f * proximity + if (hovering) 0.04f else 0f
    Surface(
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
        shape = RoundedCornerShape(24.dp),
        color = Color(0xE6152232),
        contentColor = Color.White,
        shadowElevation = 10.dp
    ) {
        Text(
            text = if (companionName.isBlank()) stringRes("companion_device") else AppI18n.t("flick_drop_to_send", companionName),
            modifier = Modifier
                .border(1.dp, PORTAL_ACCENT.copy(alpha = 0.35f + 0.55f * proximity), RoundedCornerShape(24.dp))
                .padding(horizontal = 18.dp, vertical = 9.dp),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FlightCard(
    flight: Flight,
    pose: TransferMotion.TransferPose,
    start: Offset,
    targetX: Float,
    targetY: Float,
    exitX: Float,
    exitY: Float,
    bowDirection: Float,
    density: Float
) {
    val thumbnail = flight.thumbnail
    val aspect = if (thumbnail != null) thumbnail.width.toFloat() / thumbnail.height else 1f
    val cardWidth = if (aspect >= 1f) CARD_SIZE else CARD_SIZE * aspect
    val cardHeight = if (aspect >= 1f) CARD_SIZE / aspect else CARD_SIZE
    Box(
        modifier = Modifier
            .size(cardWidth, cardHeight)
            .graphicsLayer {
                val baseX = if (pose.exitTravel != 0f) targetX + (exitX - targetX) * pose.exitTravel else start.x + (targetX - start.x) * pose.travel + bowDirection * ARC_WIDTH.toPx() * pose.arc
                val baseY = if (pose.exitTravel != 0f) targetY + (exitY - targetY) * pose.exitTravel else start.y + (targetY - start.y) * pose.travel
                translationX = baseX - cardWidth.toPx() / 2f
                translationY = baseY - cardHeight.toPx() / 2f
                scaleX = pose.scale * (1f + 0.25f * pose.warpIntensity)
                scaleY = pose.scale * (1f - 0.14f * pose.warpIntensity)
                alpha = pose.alpha
                rotationX = pose.rotXDeg
                rotationY = pose.rotYDeg
                rotationZ = pose.rotZDeg
                cameraDistance = 14f * density
                shadowElevation = 22.dp.toPx()
                shape = RoundedCornerShape(16.dp)
                clip = true
            }
            .background(Color(0xFF1A2636))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
    ) {
        if (thumbnail != null) {
            Image(bitmap = thumbnail, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Text(
                text = flight.label.substringAfterLast('.', "").take(4).uppercase().ifEmpty { "FILE" },
                modifier = Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )
        }
    }
}
