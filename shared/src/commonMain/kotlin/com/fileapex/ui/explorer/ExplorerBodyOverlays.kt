package com.fileapex.ui.explorer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.i18n.stringRes
import com.fileapex.presentation.ExplorerActionCopy
import com.fileapex.ui.theme.KineticStyleLook

@Composable
internal fun ExplorerScope.ExplorerBodyOverlays() {
    with(inputs) { with(frame) { with(live) {
        if (state.isRemoteTarget && state.isLoading && (state.paneDirectories.isNotEmpty() || state.contentDirectories.isNotEmpty() || state.contentFiles.isNotEmpty())) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = if (showCopyFabs) ExplorerFabMode.ColumnClearance else 24.dp, end = 20.dp),
                contentAlignment = Alignment.BottomEnd
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f),
                    shadowElevation = 8.dp,
                    border = BorderStroke(
                        1.dp,
                        (if (jadedOrbital) KineticStyleLook.steel else MaterialTheme.colorScheme.primary).copy(alpha = 0.5f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = if (jadedOrbital) KineticStyleLook.steel else MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringRes("opening_folder"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (state.isMultiCopying) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(ExplorerActionCopy.SEND_TO_IN_PROGRESS)
                }
            }
        }
        NameConflictDialog(viewModel.mutations.conflicts)
        frame.renameRequest?.let { item ->
            var name by remember(item.id) { mutableStateOf(TextFieldValue(item.name, TextRange(0, item.name.substringBeforeLast('.').length))) }
            ItemNameDialog(
                titleKey = "rename",
                text = name,
                onTextChange = { name = it },
                onDismiss = { frame.renameRequest = null },
                onConfirm = {
                    frame.renameRequest = null
                    viewModel.renameItem(item, name.text)
                }
            )
        }
    } } }
}
