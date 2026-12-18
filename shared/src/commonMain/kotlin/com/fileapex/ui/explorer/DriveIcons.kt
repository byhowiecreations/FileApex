package com.fileapex.ui.explorer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.fileapex.platform.DriveKind

/** The icon of a drive row: removable drives wear the flash drive, built-in ones the glyph of their disk technology. */
internal fun driveIcon(kind: DriveKind, removable: Boolean): ImageVector = when {
    removable -> FlashDriveIcon
    kind == DriveKind.Hdd -> HardDiskIcon
    kind == DriveKind.Ssd -> SolidStateIcon
    kind == DriveKind.Nvme -> NvmeIcon
    else -> GenericDriveIcon
}

// Every glyph below is drawn for FileApex from plain shapes: no third-party artwork and no brand or standards marks.
private fun PathBuilder.rect(x1: Float, y1: Float, x2: Float, y2: Float) {
    moveTo(x1, y1); lineTo(x2, y1); lineTo(x2, y2); lineTo(x1, y2); close()
}

private fun PathBuilder.roundRect(x1: Float, y1: Float, x2: Float, y2: Float, r: Float) {
    moveTo(x1 + r, y1)
    lineTo(x2 - r, y1); quadTo(x2, y1, x2, y1 + r)
    lineTo(x2, y2 - r); quadTo(x2, y2, x2 - r, y2)
    lineTo(x1 + r, y2); quadTo(x1, y2, x1, y2 - r)
    lineTo(x1, y1 + r); quadTo(x1, y1, x1 + r, y1)
    close()
}

private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
    moveTo(cx - r, cy)
    arcTo(r, r, 0f, true, false, cx + r, cy)
    arcTo(r, r, 0f, true, false, cx - r, cy)
    close()
}

private fun glyph(name: String, shapes: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd, pathBuilder = shapes)
    }.build()

private val GenericDriveIcon: ImageVector by lazy {
    glyph("Drive") {
        roundRect(3f, 2.5f, 21f, 21.5f, 4f)
        circle(12f, 10.5f, 5.6f)
        circle(12f, 10.5f, 2f)
        rect(7.5f, 18f, 13.5f, 19.4f)
        circle(17f, 18.7f, 0.9f)
    }
}

private val HardDiskIcon: ImageVector by lazy {
    glyph("HardDisk") {
        roundRect(2f, 4.5f, 22f, 19.5f, 2.5f)
        circle(9.5f, 12f, 5.2f)
        circle(9.5f, 12f, 1.7f)
        rect(16f, 8f, 20f, 9.4f)
        circle(18f, 15.5f, 1.1f)
    }
}

private val SolidStateIcon: ImageVector by lazy {
    glyph("SolidState") {
        roundRect(2f, 5.5f, 22f, 18.5f, 2.5f)
        rect(5f, 8.5f, 11.5f, 15.5f)
        rect(7.25f, 10.75f, 9.25f, 13.25f)
        rect(14f, 8.5f, 19f, 9.9f)
        rect(14f, 11.3f, 19f, 12.7f)
        rect(14f, 14.1f, 19f, 15.5f)
    }
}

private val NvmeIcon: ImageVector by lazy {
    glyph("Nvme") {
        roundRect(1f, 7.5f, 23f, 16.5f, 1.6f)
        circle(3.8f, 12f, 1.2f)
        rect(7f, 9.5f, 10.5f, 14.5f)
        rect(12f, 9.5f, 15.5f, 14.5f)
        rect(17f, 9.5f, 20.5f, 14.5f)
    }
}

private val FlashDriveIcon: ImageVector by lazy {
    glyph("FlashDrive") {
        rect(9f, 1.5f, 15f, 8f)
        rect(10.5f, 3f, 11.75f, 5f)
        rect(12.25f, 3f, 13.5f, 5f)
        roundRect(7f, 9f, 17f, 22.5f, 2f)
        rect(10.5f, 17.5f, 13.5f, 19f)
    }
}
