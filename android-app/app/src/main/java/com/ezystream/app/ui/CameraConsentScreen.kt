package com.ezystream.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ezystream.app.model.CameraConfig
import com.ezystream.app.model.DiscoveredCamera
import com.ezystream.app.ui.theme.AmberRotate
import com.ezystream.app.ui.theme.CrimsonStop
import com.ezystream.app.ui.theme.EmeraldLive
import com.ezystream.app.ui.theme.SkyAccent
import com.ezystream.app.ui.theme.SlateBg
import com.ezystream.app.ui.theme.SlateCard
import com.ezystream.app.ui.theme.SlateSurface
import com.ezystream.app.ui.theme.TextMuted

@Composable
fun CameraConsentScreen(
    ui: UiState,
    onRelayChange: (String, String) -> Unit,
    onCheckRelay: () -> Unit,
    onCameraChange: ((CameraConfig) -> CameraConfig) -> Unit,
    onScanCameras: () -> Unit,
    onAutoProbe: () -> Unit,
    onSelectDiscovered: (DiscoveredCamera) -> Unit,
    onTestCamera: () -> Unit,
    onSaveAndContinue: () -> Unit,
) {
    val context = LocalContext.current
    val camera = ui.camera

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SlateBg)
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
    ) {
        Text(
            text = "CP Plus CP-E35Q Setup",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "3MP H.265 Pan/Tilt • Automatic ONVIF Stream Discovery & ezyKam+ Consent",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )

        StatusBanner(ui.bannerMessage, ui.errorMessage)

        Spacer(Modifier.height(14.dp))

        // 1) Relay Server Connection
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Router, contentDescription = null, tint = SkyAccent)
                    Spacer(Modifier.width(8.dp))
                    Text("Headless Relay Server", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Runs 24/7 on your PC, Raspberry Pi, or server so your phone never has to stay awake.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = ui.relayUrl,
                    onValueChange = { onRelayChange(it, ui.pairingPin) },
                    label = { Text("Relay Server URL") },
                    placeholder = { Text("http://192.168.1.50:8787") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = ui.pairingPin,
                        onValueChange = { onRelayChange(ui.relayUrl, it) },
                        label = { Text("Pairing PIN (optional)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = onCheckRelay,
                        enabled = !ui.isBusy,
                        modifier = Modifier.height(54.dp),
                    ) {
                        Text("Sync")
                    }
                }
                ui.relayHealth?.let { h ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (h.ok) "Relay online (${h.status})" else "Relay offline: ${h.error}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (h.ok) EmeraldLive else CrimsonStop,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 2) Dedicated ezyKam+ CP-E35Q Consent Space + Firmware Checklist
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = 1.dp,
                    color = if (camera.consentGranted) EmeraldLive else SkyAccent.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(16.dp),
                ),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = if (camera.consentGranted) EmeraldLive else SkyAccent,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("ezyKam+ Consent Space", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = AmberRotate.copy(alpha = 0.12f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Info, contentDescription = null, tint = AmberRotate, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "CP-E35Q ONVIF Checklist: Update firmware to v2.21.051+, unpair & re-add in ezyKam+ if ONVIF is hidden, then tap ⋮ (top-right) → ONVIF → Enable & set password.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberRotate,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val launchIntent = context.packageManager.getLaunchIntentForPackage("com.cpplusworld.ezykamp")
                            if (launchIntent != null) {
                                context.startActivity(launchIntent)
                            } else {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://play.google.com/store/apps/details?id=com.cpplusworld.ezykamp")
                                    )
                                )
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Launch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open CP Plus ezyKam+ App")
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SlateCard, RoundedCornerShape(12.dp))
                        .clickable { onCameraChange { it.copy(consentGranted = !it.consentGranted) } }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = camera.consentGranted,
                        onCheckedChange = { checked -> onCameraChange { it.copy(consentGranted = checked) } },
                        colors = CheckboxDefaults.colors(checkedColor = EmeraldLive),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "I authorize CP-E35Q Live Studio to connect to my ezyKam+ CP-E35Q camera and stream it to my YouTube channel.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 3) CP-E35Q Source & Auto-Probe
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("CP-E35Q Connection Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(
                        selected = camera.sourceType == "onvif_rtsp",
                        onClick = { onCameraChange { it.copy(sourceType = "onvif_rtsp") } },
                        label = { Text("ONVIF / Wi-Fi RTSP") },
                    )
                    FilterChip(
                        selected = camera.sourceType == "tuya_cloud",
                        onClick = { onCameraChange { it.copy(sourceType = "tuya_cloud") } },
                        label = { Text("Tuya Cloud") },
                        leadingIcon = { Icon(Icons.Rounded.Cloud, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    )
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = camera.cameraName,
                    onValueChange = { v -> onCameraChange { it.copy(cameraName = v) } },
                    label = { Text("Camera Label (for YouTube session titles)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(10.dp))
                if (camera.sourceType == "onvif_rtsp") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onScanCameras,
                            enabled = !ui.isScanning,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (ui.isScanning) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("1. Scan LAN")
                        }
                        Button(
                            onClick = onAutoProbe,
                            enabled = !ui.isProbing,
                            colors = ButtonDefaults.buttonColors(containerColor = SkyAccent),
                            modifier = Modifier.weight(1f),
                        ) {
                            if (ui.isProbing) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("2. Auto-Probe")
                        }
                    }

                    if (ui.discoveredCameras.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        ui.discoveredCameras.forEach { found ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .background(SlateCard, RoundedCornerShape(10.dp))
                                    .clickable { onSelectDiscovered(found) }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column {
                                    Text(found.name, fontWeight = FontWeight.SemiBold)
                                    Text("${found.host} • ONVIF :${found.onvifPort}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                                }
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SkyAccent)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = camera.host,
                            onValueChange = { v -> onCameraChange { it.copy(host = v) } },
                            label = { Text("CP-E35Q IP") },
                            placeholder = { Text("192.168.1.55") },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = camera.onvifPort.toString(),
                            onValueChange = { v -> onCameraChange { it.copy(onvifPort = v.toIntOrNull() ?: 8899) } },
                            label = { Text("ONVIF") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = camera.username,
                            onValueChange = { v -> onCameraChange { it.copy(username = v) } },
                            label = { Text("Username") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = camera.password,
                            onValueChange = { v -> onCameraChange { it.copy(password = v) } },
                            label = { Text("ONVIF Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = camera.port.toString(),
                            onValueChange = { v -> onCameraChange { it.copy(port = v.toIntOrNull() ?: 5543) } },
                            label = { Text("RTSP Port") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = camera.streamPath,
                            onValueChange = { v -> onCameraChange { it.copy(streamPath = v) } },
                            label = { Text("RTSP Path (Auto-Probed)") },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                    }
                    if (camera.firmwareVersion.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Detected Firmware: ${camera.firmwareVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = EmeraldLive,
                        )
                    }
                } else {
                    Text(
                        "Use Tuya Cloud if your CP-E35Q has no ONVIF toggle or your relay runs in the cloud.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = camera.tuyaEndpoint,
                        onValueChange = { v -> onCameraChange { it.copy(tuyaEndpoint = v) } },
                        label = { Text("Tuya Endpoint (India default)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = camera.tuyaAccessId,
                        onValueChange = { v -> onCameraChange { it.copy(tuyaAccessId = v) } },
                        label = { Text("Tuya Access ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = camera.tuyaAccessSecret,
                        onValueChange = { v -> onCameraChange { it.copy(tuyaAccessSecret = v) } },
                        label = { Text("Tuya Access Secret") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = camera.tuyaDeviceId,
                        onValueChange = { v -> onCameraChange { it.copy(tuyaDeviceId = v) } },
                        label = { Text("CP-E35Q Device ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // 4) CP-E35Q H.265 -> YouTube H.264 Encoding Card
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = SkyAccent)
                    Spacer(Modifier.width(8.dp))
                    Text("CP-E35Q H.265 → YouTube Pipeline", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "CP-E35Q outputs H.265 + G.711A. Auto-transcoding to H.264 + AAC guarantees 100% YouTube Live RTMP compatibility.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = camera.videoCodec == "h265_to_h264",
                        onClick = { onCameraChange { it.copy(videoCodec = "h265_to_h264") } },
                        label = { Text("H.265 → H.264 (CP-E35Q)") },
                    )
                    FilterChip(
                        selected = camera.videoCodec == "copy",
                        onClick = { onCameraChange { it.copy(videoCodec = "copy") } },
                        label = { Text("H.264 Copy") },
                    )
                }
                if (camera.videoCodec == "h265_to_h264") {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("720p" to "720p Fast", "1080p" to "1080p HD", "native_3mp" to "3MP Max").forEach { (id, label) ->
                            FilterChip(
                                selected = camera.qualityPreset == id,
                                onClick = { onCameraChange { it.copy(qualityPreset = id) } },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onTestCamera,
                    enabled = !ui.isBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Test CP-E35Q Reachability via Relay")
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onSaveAndContinue,
            enabled = !ui.isBusy && camera.consentGranted,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive),
        ) {
            Text(
                text = if (ui.isBusy) "Saving..." else "Save CP-E35Q & Configure YouTube",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun StatusBanner(banner: String?, error: String?) {
    if (!banner.isNullOrBlank()) {
        Spacer(Modifier.height(10.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = EmeraldLive.copy(alpha = 0.14f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = banner,
                color = EmeraldLive,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
    if (!error.isNullOrBlank()) {
        Spacer(Modifier.height(10.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = CrimsonStop.copy(alpha = 0.16f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = error,
                color = CrimsonStop,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}
