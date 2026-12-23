package com.fileapex.ios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.platform.IosSelfCheck
import com.fileapex.platform.IosSelfCheckReport

@Composable
fun IosHomeScreen() {
    val report: IosSelfCheckReport = remember { IosSelfCheck.run() }
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("FileApex", style = MaterialTheme.typography.headlineMedium)
                Text(report.deviceName, style = MaterialTheme.typography.titleMedium)
                Text("Version ${report.version}")
                Text("TLS key ${report.pinShort}")
                Text("Language: ${report.languageSample}")
                Text("Storage: ${report.storageRoot}")
            }
        }
    }
}
