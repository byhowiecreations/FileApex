package com.fileapex.ui.dropfiles

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp

@Composable
actual fun DropFilesPanelHost(content: @Composable () -> Unit) = content()

@Composable
actual fun DropFilesRailItem(labelMaxWidth: Dp?) = Unit
