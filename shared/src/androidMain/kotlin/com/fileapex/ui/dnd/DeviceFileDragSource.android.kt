package com.fileapex.ui.dnd

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.DragEvent
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import com.fileapex.di.FileApexServices
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.platform.TransferHapticKind
import com.fileapex.platform.performAndroidTransferHaptic
import com.fileapex.util.cancellableCatching

internal actual fun Modifier.dragSourceOf(
    item: RemoteFileItem,
    sourceDeviceId: String?,
    dragged: () -> List<RemoteFileItem>
): Modifier = composed {
    val absolutePath = item.absolutePath
    if (absolutePath.isBlank()) return@composed this
    val view = LocalView.current
    val safeName = item.name.ifBlank { absolutePath.substringAfterLast('/').ifBlank { absolutePath } }
    val current by rememberUpdatedState(dragged)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val effects = FileApexServices.settings.transferEffects
    val flickable = sourceDeviceId == null && effects.flickToSendEnabled.value
    onGloballyPositioned { coordinates = it }.holdAndDragAfterLongPress(
        key = absolutePath to sourceDeviceId,
        onHoldCommitted = { performAndroidTransferHaptic(view, TransferHapticKind.Pickup) },
        onFlick = if (flickable) { local, speed ->
            performAndroidTransferHaptic(view, TransferHapticKind.Commit)
            val start = coordinates?.takeIf { it.isAttached }?.localToWindow(local) ?: local
            FlickBus.post(FlickRequest(current().map { it.absolutePath }, safeName, start, speed))
        } else null,
        onDragStart = { startFileDrag(view, item, safeName, current(), sourceDeviceId) }
    )
}

/** The links travel as local state: a clip goes through Binder, whose size limit a large selection would pass. */
private fun startFileDrag(view: View, item: RemoteFileItem, label: String, items: List<RemoteFileItem>, sourceDeviceId: String?) {
    val clip = android.content.ClipData.newPlainText("fileapex-transfer", dragLinksOf(listOf(item), sourceDeviceId))
    val density = view.resources.displayMetrics.density
    val thumb = decodeFastDragThumbnail(item.absolutePath, (112f * density).toInt().coerceAtLeast(120))
    val shadow = FileCardDragShadow(view, label, items.size, thumb, density)
    ActiveDrag.sourcePaths = items.mapTo(HashSet()) { it.absolutePath }
    view.startDragAndDrop(clip, shadow, dragLinksOf(items, sourceDeviceId), 0)
}

/** The links of a FileApex drag, or blank for anything else. */
internal fun DragEvent.fileLinks(): String =
    localState as? String ?: clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString().orEmpty()

private fun decodeFastDragThumbnail(path: String, targetEdge: Int): Bitmap? {
    val ext = path.substringAfterLast('.', "").lowercase()
    if (ext !in setOf("jpg", "jpeg", "png", "webp", "bmp", "heic", "heif")) return null
    return cancellableCatching("decodeFastDragThumbnail") {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@cancellableCatching null
        var sample = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / (sample * 2) >= targetEdge) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(path, opts)
    }.getOrNull()
}

private class FileCardDragShadow(
    view: View,
    private val label: String,
    private val count: Int,
    private val thumbnail: Bitmap?,
    private val density: Float
) : View.DragShadowBuilder(view) {
    private val pad = 16f * density
    private val cardSide = 104f * density
    private val captionH = 26f * density
    private val totalW = (cardSide + pad * 2f).toInt()
    private val totalH = (cardSide + captionH + pad * 2f).toInt()

    override fun onProvideShadowMetrics(outShadowSize: Point, outShadowTouchPoint: Point) {
        outShadowSize.set(totalW, totalH)
        outShadowTouchPoint.set(totalW / 2, (pad + cardSide * 0.55f).toInt())
    }

    override fun onDrawShadow(canvas: Canvas) {
        val radius = 16f * density
        val cardRect = RectF(pad, pad, pad + cardSide, pad + cardSide)

        // Subtle elevation shadow under the held card
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(cardRect.left, cardRect.top + 6f * density, cardRect.right, cardRect.bottom + 6f * density),
            radius,
            radius,
            shadowPaint
        )

        val clipPath = Path().apply { addRoundRect(cardRect, radius, radius, Path.Direction.CW) }
        val save = canvas.save()
        canvas.clipPath(clipPath)
        if (thumbnail != null && !thumbnail.isRecycled) {
            drawCenterCrop(canvas, thumbnail, cardRect)
        } else {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    cardRect.left, cardRect.top, cardRect.left, cardRect.bottom,
                    0xFF2B4460.toInt(), 0xFF15202E.toInt(), Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(cardRect, bg)
            val ext = label.substringAfterLast('.', "").take(4).uppercase().ifEmpty { "FILE" }
            val extPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 20f * density
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            canvas.drawText(ext, cardRect.centerX(), cardRect.centerY() + 7f * density, extPaint)
        }
        canvas.restoreToCount(save)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f * density
            color = Color.argb(120, 255, 255, 255)
        }
        canvas.drawRoundRect(cardRect, radius, radius, border)

        val badgeRadius = 11f * density
        val badgeCx = cardRect.right - 2f * density
        val badgeCy = cardRect.top + 2f * density
        val badgeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF22C55E.toInt() }
        val badgeRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
            color = Color.WHITE
        }
        val plusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
            strokeCap = Paint.Cap.ROUND
            color = Color.WHITE
        }
        canvas.drawCircle(badgeCx, badgeCy, badgeRadius, badgeFill)
        canvas.drawCircle(badgeCx, badgeCy, badgeRadius, badgeRing)
        if (count > 1) {
            val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 11f * density
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            canvas.drawText(if (count > 99) "99+" else count.toString(), badgeCx, badgeCy + 4f * density, countPaint)
        } else {
            drawPlus(canvas, badgeCx, badgeCy, plusPaint)
        }

        val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 16, 22, 30)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12f * density
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val shortName = if (label.length > 16) label.take(14) + "..." else label
        val textW = textPaint.measureText(shortName)
        val pillW = (textW + 16f * density).coerceAtMost(totalW - 8f * density)
        val pillTop = cardRect.bottom + 5f * density
        val pillRect = RectF(totalW / 2f - pillW / 2f, pillTop, totalW / 2f + pillW / 2f, pillTop + 20f * density)
        canvas.drawRoundRect(pillRect, 10f * density, 10f * density, captionPaint)
        canvas.drawText(shortName, pillRect.centerX(), pillRect.centerY() + 4f * density, textPaint)
    }

    private fun drawPlus(canvas: Canvas, x: Float, y: Float, paint: Paint) {
        val arm = 4.5f * density
        canvas.drawLine(x - arm, y, x + arm, y, paint)
        canvas.drawLine(x, y - arm, x, y + arm, paint)
    }

    private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val scale = maxOf(dst.width() / bw, dst.height() / bh)
        val srcW = (dst.width() / scale).toInt().coerceAtLeast(1)
        val srcH = (dst.height() / scale).toInt().coerceAtLeast(1)
        val sx = ((bmp.width - srcW) / 2).coerceAtLeast(0)
        val sy = ((bmp.height - srcH) / 2).coerceAtLeast(0)
        canvas.drawBitmap(bmp, Rect(sx, sy, sx + srcW, sy + srcH), dst, Paint(Paint.FILTER_BITMAP_FLAG))
    }
}
