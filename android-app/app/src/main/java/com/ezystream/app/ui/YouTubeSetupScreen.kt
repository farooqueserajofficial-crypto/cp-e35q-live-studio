package com.ezystream.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Launch
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ezystream.app.model.YouTubeConfig
import com.ezystream.app.ui.theme.AmberRotate
import com.ezystream.app.ui.theme.EmeraldLive
import com.ezystream.app.ui.theme.SkyAccent
import com.ezystream.app.ui.theme.SlateBg
import com.ezystream.app.ui.theme.SlateSurface
import com.ezystream.app.ui.theme.TextMuted

@Composable
fun YouTubeSetupScreen(
    ui: UiState,
    onYouTubeChange: ((YouTubeConfig) -> YouTubeConfig) -> Unit,
    onSaveAndFinish: () -> Unit,
) {
    val context = LocalContext.current
    val yt = ui.youtube

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
    ) {
        Text(
            text = "YouTube 24-Hour Sessions",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Each 24-hour recording is sealed cleanly before starting the next so days never intermix.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )

        StatusBanner(ui.bannerMessage, ui.errorMessage)

        Spacer(Modifier.height(14.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("YouTube Channel Connection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(
                        selected = yt.mode == "stream_key",
                        onClick = { onYouTubeChange { it.copy(mode = "stream_key") } },
                        label = { Text("Stream Key (Instant)") },
                    )
                    FilterChip(
                        selected = yt.mode == "youtube_api",
                        onClick = { onYouTubeChange { it.copy(mode = "youtube_api") } },
                        label = { Text("YouTube OAuth API") },
                    )
                }

                Spacer(Modifier.height(10.dp))
                if (yt.mode == "stream_key") {
                    Text(
                        "Paste your YouTube Studio Stream Key once. Turn ON 'Enable Auto-start' & 'Enable Auto-stop' in YouTube Studio so each 24h cycle becomes its own archived video.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = yt.streamKey,
                        onValueChange = { v -> onYouTubeChange { it.copy(streamKey = v) } },
                        label = { Text("YouTube Stream Key") },
                        placeholder = { Text("xxxx-xxxx-xxxx-xxxx-xxxx") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = yt.splitGapSeconds.toString(),
                        onValueChange = { v -> onYouTubeChange { it.copy(splitGapSeconds = v.toIntOrNull() ?: 40) } },
                        label = { Text("Clean Split Cooldown (seconds between sessions)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        "Sign in once via your relay server. Every 24 hours, the relay transitions the finished broadcast to Complete and creates a brand-new date-titled YouTube broadcast automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Spacer(Modifier.height(10.dp))
                    if (yt.oauthConnected) {
                        Text(
                            text = "Connected Channel: ${yt.channelTitle ?: "Authorized"}",
                            color = EmeraldLive,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    OutlinedButton(
                        onClick = {
                            val base = ui.relayUrl.trim().trimEnd('/').let {
                                if (it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)) it else "http://$it"
                            }
                            val pinParam = ui.pairingPin.trim().takeIf { it.isNotEmpty() }?.let { "?pin=${Uri.encode(it)}" } ?: ""
                            val oauthUrl = "$base/api/youtube/oauth/start$pinParam"
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(oauthUrl)))
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Launch, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (yt.oauthConnected) "Reconnect YouTube Channel" else "Sign in with YouTube on Relay")
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("unlisted", "private", "public").forEach { status ->
                            FilterChip(
                                selected = yt.privacyStatus == status,
                                onClick = { onYouTubeChange { it.copy(privacyStatus = status) } },
                                label = { Text(status.replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoMode, contentDescription = null, tint = SkyAccent)
                        Spacer(Modifier.width(8.dp))
                        Text("Auto-Rotate Sessions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Switch(
                        checked = yt.autoRotate,
                        onCheckedChange = { checked -> onYouTubeChange { it.copy(autoRotate = checked) } },
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !yt.alignToMidnight && yt.sessionDurationHours == 24.0,
                        onClick = { onYouTubeChange { it.copy(sessionDurationHours = 24.0, alignToMidnight = false) } },
                        label = { Text("24 Hours") },
                    )
                    FilterChip(
                        selected = !yt.alignToMidnight && yt.sessionDurationHours == 12.0,
                        onClick = { onYouTubeChange { it.copy(sessionDurationHours = 12.0, alignToMidnight = false) } },
                        label = { Text("12h VOD-Safe") },
                    )
                    FilterChip(
                        selected = yt.alignToMidnight,
                        onClick = { onYouTubeChange { it.copy(alignToMidnight = true, sessionDurationHours = 24.0) } },
                        label = { Text("Daily 00:00") },
                    )
                }

                Spacer(Modifier.height(10.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmberRotate.copy(alpha = 0.12f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = AmberRotate, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "YouTube Tip: Live streams run 24h cleanly, while YouTube's automatic VOD archive limit is 12h per broadcast. Use 24 Hours for daily live cycles or 12h VOD-Safe to archive 100% of every minute.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberRotate,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = yt.titleTemplate,
                    onValueChange = { v -> onYouTubeChange { it.copy(titleTemplate = v) } },
                    label = { Text("Session Title Template") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onSaveAndFinish,
            enabled = !ui.isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
        ) {
            Text(
                text = if (ui.isBusy) "Saving..." else "Save YouTube 24h Schedule",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (ui.streamStatus.recentSessions.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text("Session Archive History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            ui.streamStatus.recentSessions.take(15).forEach { rec ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Session #${rec.sessionNumber} • ${rec.title}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            val displayedSeconds = if (rec.status == "live") {
                                rec.elapsedSeconds.takeIf { it > 0L }
                                    ?: ui.streamStatus.currentSession?.takeIf { it.id == rec.id }?.elapsedSeconds
                                    ?: 0L
                            } else {
                                rec.durationSeconds
                            }
                            Text(
                                text = "${rec.status.uppercase()} • ${formatDuration(displayedSeconds)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (rec.status == "live") EmeraldLive else TextMuted,
                            )
                        }
                        if (!rec.watchUrl.isNullOrBlank()) {
                            IconButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rec.watchUrl)))
                                    }
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Watch", tint = SkyAccent)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
