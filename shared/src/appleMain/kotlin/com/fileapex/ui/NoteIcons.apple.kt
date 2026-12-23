package com.fileapex.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import fileapex.shared.generated.resources.Res
import fileapex.shared.generated.resources.note_black
import fileapex.shared.generated.resources.note_green
import fileapex.shared.generated.resources.note_white
import org.jetbrains.compose.resources.painterResource

@Composable
actual fun rememberNoteIconPainter(kind: NoteIconKind): Painter = painterResource(
    when (kind) {
        NoteIconKind.BLACK -> Res.drawable.note_black
        NoteIconKind.WHITE -> Res.drawable.note_white
        NoteIconKind.GREEN -> Res.drawable.note_green
    }
)
