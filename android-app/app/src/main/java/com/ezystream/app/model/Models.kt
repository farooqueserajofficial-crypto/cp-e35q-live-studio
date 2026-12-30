package com.ezystream.app.model

enum class AppTab {
    LIVE,
    CAMERA,
    YOUTUBE,
    DIAGNOSTICS,
}

data class DiscoveredCamera(
    val host: String,
    val onvifPort: Int = 8899,
    val suggestedRtspPort: Int = 5543,
    val suggestedRtspPath: String = "/live/channel0",
    val name: String = "CP Plus CP-E35Q",
    val hardware: String = "CP-E35Q",
)

data class CameraProbeResult(
    val ok: Boolean,
    val method: String = "",
    val model: String = "CP-E35Q",
    val firmwareVersion: String = "",
    val onvifPort: Int = 8899,
    val rtspPort: Int = 5543,
    val rtspPath: String = "/live/channel0",
    val videoEncoding: String = "H265",
    val profileToken: String = "",
    val ptzSupported: Boolean = false,
    val error: String? = null,
)

data class CameraConfig(
    val consentGranted: Boolean = false,
    val cameraModel: String = "CP-E35Q",
    val cameraName: String = "CP Plus CP-E35Q",
    val firmwareVersion: String = "",
    val sourceType: String = "onvif_rtsp",
    val host: String = "",
    val onvifPort: Int = 8899,
    val onvifProfileToken: String = "",
    val ptzSupported: Boolean = true,
    val port: Int = 5543,
    val username: String = "admin",
    val password: String = "",
    val hasPassword: Boolean = false,
    val streamPath: String = "/live/channel0",
    val customRtspUrl: String = "",
    val videoCodec: String = "h265_to_h264", // CP-E35Q outputs H.265 -> must transcode to H.264 for YouTube RTMP
    val qualityPreset: String = "1080p", // "720p" | "1080p" | "native_3mp"
    val tuyaEndpoint: String = "https://openapi.tuyain.com",
    val tuyaAccessId: String = "",
    val tuyaAccessSecret: String = "",
    val hasTuyaSecret: Boolean = false,
    val tuyaDeviceId: String = "",
    val tuyaStreamType: String = "rtsp",
)

data class YouTubeConfig(
    val mode: String = "stream_key",
    val rtmpIngestUrl: String = "rtmp://a.rtmp.youtube.com/live2",
    val streamKey: String = "",
    val hasStreamKey: Boolean = false,
    val sessionDurationHours: Double = 24.0,
    val autoRotate: Boolean = true,
    val alignToMidnight: Boolean = false,
    val splitGapSeconds: Int = 40,
    val titleTemplate: String = "{cameraName} - {date} (Session #{sessionNumber})",
    val privacyStatus: String = "unlisted",
    val oauthConnected: Boolean = false,
    val channelTitle: String? = null,
)

data class SessionRecord(
    val id: String,
    val sessionNumber: Int,
    val title: String,
    val mode: String,
    val startedAt: String,
    val endedAt: String? = null,
    val nextRotationAt: String? = null,
    val status: String,
    val endReason: String? = null,
    val durationSeconds: Long = 0,
    val elapsedSeconds: Long = 0,
    val remainingSeconds: Long? = null,
    val watchUrl: String? = null,
)

data class StreamStats(
    val fps: Double? = null,
    val bitrate: String? = null,
    val streamTime: String? = null,
)

data class StreamStatus(
    val status: String = "disconnected",
    val phoneIndependent: Boolean = true,
    val cameraModel: String = "CP-E35Q",
    val codecPipeline: String = "CP-E35Q H.265 → H.264 (1080p) + G.711A → AAC",
    val desiredConnected: Boolean = false,
    val currentSession: SessionRecord? = null,
    val lastStats: StreamStats? = null,
    val lastError: String? = null,
    val reconnectAttempts: Int = 0,
    val recentSessions: List<SessionRecord> = emptyList(),
)

data class RelayHealth(
    val ok: Boolean,
    val cameraModel: String = "CP-E35Q",
    val pinRequired: Boolean = false,
    val oauthConfigured: Boolean = false,
    val status: String = "unknown",
    val error: String? = null,
)

data class LogEntry(
    val at: String,
    val level: String,
    val message: String,
)
