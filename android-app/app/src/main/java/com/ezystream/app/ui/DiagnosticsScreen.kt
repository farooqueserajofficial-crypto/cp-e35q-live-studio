package com.ezystream.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ezystream.app.ui.theme.AmberRotate
import com.ezystream.app.ui.theme.CrimsonStop
import com.ezystream.app.ui.theme.EmeraldLive
import com.ezystream.app.ui.theme.SkyAccent
import com.ezystream.app.ui.theme.SlateBg
import com.ezystream.app.ui.theme.SlateSurface
import com.ezystream.app.ui.theme.TextMuted

@Composable
fun DiagnosticsScreen(
    ui: UiState,
    onRefreshLogs: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("Diagnostics & Logs", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("CP Plus CP-E35Q Hardware Profile & Live Relay Logs", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            IconButton(onClick = onRefreshLogs) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Logs", tint = SkyAccent)
            }
        }

        Spacer(Modifier.height(12.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CP Plus CP-E35Q Profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                DiagRow("Sensor / Max Res", "3MP (2304×1296 @ 20fps)")
                DiagRow("Native Codecs", "H.265 Video + G.711A Audio")
                DiagRow("YouTube Pipeline", ui.streamStatus.codecPipeline)
                DiagRow("Wi-Fi Band", "2.4GHz 802.11 b/g/n")
                DiagRow("Relay Server", ui.relayUrl)
                DiagRow("Relay Status", if (ui.relayHealth?.ok == true) "Online (${ui.streamStatus.status})" else "Offline")
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("Live Relay Console", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF040812)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (ui.logs.isEmpty()) {
                    Text(
                        text = "No relay logs yet. Sync with your relay server or tap Refresh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                } else {
                    ui.logs.forEach { entry ->
                        val color = when (entry.level.lowercase()) {
                            "error" -> CrimsonStop
                            "warn" -> AmberRotate
                            else -> EmeraldLive
                        }
                        Text(
                            text = "[${entry.at.takeLast(13).removeSuffix("Z")}] ${entry.message}",
                            color = color,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}
