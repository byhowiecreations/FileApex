package com.fileapex.platform

import androidx.compose.runtime.Composable

@Composable actual fun rememberDownloadsFilePicker(
    onPicked: (PickedLocalFile?) -> Unit
): () -> Unit = {}
