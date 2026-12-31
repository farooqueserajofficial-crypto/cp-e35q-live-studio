package com.ezystream.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ezystream.app.ui.theme.AmberRotate
import com.ezystream.app.ui.theme.CrimsonStop
import com.ezystream.app.ui.theme.EmeraldLive
import com.ezystream.app.ui.theme.SkyAccent
import com.ezystream.app.ui.theme.SlateBg
import com.ezystream.app.ui.theme.SlateCard
import com.ezystream.app.ui.theme.SlateSurface
import com.ezystream.app.ui.theme.TextMuted

@Composable
fun HomeControlScreen(
    ui: UiState,
    onToggleConnect: () -> Unit,
    onRotateNow: () -> Unit,
    onRefresh: () -> Unit,
    onRefreshSnapshot: () -> Unit,
    onMovePtz: (String) -> Unit,
) {
    val context = LocalContext.current
    val status = ui.streamStatus
    val isLive = status.status == "live"
    val isActive = status.status in setOf("live", "connecting", "rotating", "reconnecting")
    val statusColor = when (status.status) {
        "live" -> EmeraldLive
        "rotating", "connecting", "reconnecting" -> AmberRotate
        "error" -> CrimsonStop
        else -> TextMuted
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("CP-E35Q Live Studio", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = "${ui.camera.cameraName} • ${status.codecPipeline}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = SkyAccent)
            }
        }

        // Phone-Independent Guarantee Pill
        Spacer(Modifier.height(8.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = SkyAccent.copy(alpha = 0.12f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = SkyAccent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Phone not needed while live — streaming runs 24/7 on your relay server. Close app or turn off phone anytime.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SkyAccent,
                )
            }
        }

        StatusBanner(ui.bannerMessage, ui.errorMessage ?: status.lastError)

        // Hero Connect / Disconnect Card
        Spacer(Modifier.height(14.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .background(statusColor.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when (status.status) {
                            "live" -> "LIVE ON YOUTUBE"
                            "rotating" -> "ROTATING TO NEXT 24H SESSION"
                            "connecting" -> "CONNECTING..."
                            "reconnecting" -> "AUTO-RECONNECTING..."
                            "error" -> "STREAM ERROR"
                            else -> "DISCONNECTED"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                    )
                }

                Spacer(Modifier.height(18.dp))

                Button(
                    onClick = onToggleConnect,
                    enabled = !ui.isBusy,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isActive) CrimsonStop else EmeraldLive,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.size(152.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.PowerSettingsNew,
                            contentDescription = null,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (isActive) "DISCONNECT" else "CONNECT",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                val session = status.currentSession
                if (session != null) {
                    Text(
                        text = "Session #${session.sessionNumber} • ${session.title}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SlateCard, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        MetricColumn("Elapsed", formatDuration(session.elapsedSeconds))
                        MetricColumn("Next Split", session.remainingSeconds?.let { formatDuration(it) } ?: "Manual")
                        MetricColumn("Bitrate", status.lastStats?.bitrate ?: if (isLive) "Live" else "--")
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onRotateNow,
                            enabled = !ui.isBusy && isLive,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Autorenew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("New Session")
                        }
                        if (!session.watchUrl.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(session.watchUrl)))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("YouTube")
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Tap CONNECT to start 24-hour non-intermixing YouTube streaming from your CP-E35Q.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                }
            }
        }

        // Live CP-E35Q Preview & 355° Pan/Tilt PTZ Card
        Spacer(Modifier.height(14.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("CP-E35Q Preview & 355° PTZ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = onRefreshSnapshot, enabled = !ui.isLoadingSnapshot) {
                        if (ui.isLoadingSnapshot) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Snapshot")
                    }
                }

                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF040812)),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = ui.previewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "CP-E35Q live snapshot",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = "Tap Snapshot to grab a live frame from your CP-E35Q",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    FilledTonalIconButton(onClick = { onMovePtz("up") }) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Tilt Up")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalIconButton(onClick = { onMovePtz("left") }) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Pan Left")
                        }
                        FilledTonalIconButton(onClick = { onMovePtz("stop") }) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop PTZ")
                        }
                        FilledTonalIconButton(onClick = { onMovePtz("right") }) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Pan Right")
                        }
                    }
                    FilledTonalIconButton(onClick = { onMovePtz("down") }) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Tilt Down")
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MetricColumn(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
    }
}

fun formatDuration(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return String.format(java.util.Locale.US, "%02dh %02dm %02ds", h, m, s)
}
