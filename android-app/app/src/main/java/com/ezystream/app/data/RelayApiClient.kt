package com.ezystream.app.data

import com.ezystream.app.model.CameraConfig
import com.ezystream.app.model.CameraProbeResult
import com.ezystream.app.model.DiscoveredCamera
import com.ezystream.app.model.LogEntry
import com.ezystream.app.model.RelayHealth
import com.ezystream.app.model.SessionRecord
import com.ezystream.app.model.StreamStats
import com.ezystream.app.model.StreamStatus
import com.ezystream.app.model.YouTubeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class RemoteSnapshot(
    val camera: CameraConfig,
    val youtube: YouTubeConfig,
    val status: StreamStatus,
    val oauthConfigured: Boolean,
)

class RelayApiClient {

    suspend fun checkHealth(baseUrl: String): RelayHealth = withContext(Dispatchers.IO) {
        try {
            val res = request("GET", "${normalizeUrl(baseUrl)}/api/health", pin = "", body = null)
            val json = JSONObject(res.body)
            RelayHealth(
                ok = res.code in 200..299 && json.optBoolean("ok", false),
                cameraModel = json.optString("cameraModel", "CP-E35Q"),
                pinRequired = json.optBoolean("pinRequired", false),
                oauthConfigured = json.optBoolean("oauthConfigured", false),
                status = json.optString("status", "unknown"),
                error = if (res.code in 200..299) null else json.optString("error", "HTTP ${res.code}"),
            )
        } catch (e: Exception) {
            RelayHealth(ok = false, error = e.message ?: "Unable to reach relay server")
        }
    }

    suspend fun fetchConfig(baseUrl: String, pin: String): Result<RemoteSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = request("GET", "${normalizeUrl(baseUrl)}/api/config", pin, null)
                ensureOk(res)
                val root = JSONObject(res.body)
                val config = root.getJSONObject("config")
                val cameraJson = config.getJSONObject("camera")
                val ytJson = config.getJSONObject("youtube")
                val statusJson = root.getJSONObject("status")
                val sessions = parseSessions(config.optJSONArray("recentSessions"))

                RemoteSnapshot(
                    camera = CameraConfig(
                        consentGranted = cameraJson.optBoolean("consentGranted", false),
                        cameraModel = cameraJson.optString("cameraModel", "CP-E35Q"),
                        cameraName = cameraJson.optString("cameraName", "CP Plus CP-E35Q"),
                        firmwareVersion = cameraJson.optString("firmwareVersion", ""),
                        sourceType = cameraJson.optString("sourceType", "onvif_rtsp"),
                        host = cameraJson.optString("host", ""),
                        onvifPort = cameraJson.optInt("onvifPort", 8899),
                        onvifProfileToken = cameraJson.optString("onvifProfileToken", ""),
                        ptzSupported = cameraJson.optBoolean("ptzSupported", true),
                        port = cameraJson.optInt("port", 5543),
                        username = cameraJson.optString("username", "admin"),
                        password = cameraJson.optString("password", ""),
                        hasPassword = cameraJson.optBoolean("hasPassword", false),
                        streamPath = cameraJson.optString("streamPath", "/live/channel0"),
                        customRtspUrl = cameraJson.optString("customRtspUrl", ""),
                        videoCodec = cameraJson.optString("videoCodec", "h265_to_h264"),
                        qualityPreset = cameraJson.optString("qualityPreset", "1080p"),
                        tuyaEndpoint = cameraJson.optString("tuyaEndpoint", "https://openapi.tuyain.com"),
                        tuyaAccessId = cameraJson.optString("tuyaAccessId", ""),
                        tuyaAccessSecret = cameraJson.optString("tuyaAccessSecret", ""),
                        hasTuyaSecret = cameraJson.optBoolean("hasTuyaSecret", false),
                        tuyaDeviceId = cameraJson.optString("tuyaDeviceId", ""),
                        tuyaStreamType = cameraJson.optString("tuyaStreamType", "rtsp"),
                    ),
                    youtube = YouTubeConfig(
                        mode = ytJson.optString("mode", "stream_key"),
                        rtmpIngestUrl = ytJson.optString("rtmpIngestUrl", "rtmp://a.rtmp.youtube.com/live2"),
                        streamKey = ytJson.optString("streamKey", ""),
                        hasStreamKey = ytJson.optBoolean("hasStreamKey", false),
                        sessionDurationHours = ytJson.optDouble("sessionDurationHours", 24.0),
                        autoRotate = ytJson.optBoolean("autoRotate", true),
                        alignToMidnight = ytJson.optBoolean("alignToMidnight", false),
                        splitGapSeconds = ytJson.optInt("splitGapSeconds", 40),
                        titleTemplate = ytJson.optString(
                            "titleTemplate",
                            "{cameraName} - {date} (Session #{sessionNumber})"
                        ),
                        privacyStatus = ytJson.optString("privacyStatus", "unlisted"),
                        oauthConnected = ytJson.optBoolean("oauthConnected", false),
                        channelTitle = ytJson.optString("channelTitle").takeIf { it.isNotBlank() && it != "null" },
                    ),
                    status = parseStreamStatus(statusJson, sessions),
                    oauthConfigured = root.optBoolean("oauthConfigured", false),
                )
            }
        }

    suspend fun saveCamera(baseUrl: String, pin: String, camera: CameraConfig): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("consentGranted", camera.consentGranted)
                    put("cameraModel", camera.cameraModel)
                    put("cameraName", camera.cameraName)
                    put("firmwareVersion", camera.firmwareVersion)
                    put("sourceType", camera.sourceType)
                    put("host", camera.host)
                    put("onvifPort", camera.onvifPort)
                    put("onvifProfileToken", camera.onvifProfileToken)
                    put("ptzSupported", camera.ptzSupported)
                    put("port", camera.port)
                    put("username", camera.username)
                    put("password", camera.password)
                    put("streamPath", camera.streamPath)
                    put("customRtspUrl", camera.customRtspUrl)
                    put("videoCodec", camera.videoCodec)
                    put("qualityPreset", camera.qualityPreset)
                    put("tuyaEndpoint", camera.tuyaEndpoint)
                    put("tuyaAccessId", camera.tuyaAccessId)
                    put("tuyaAccessSecret", camera.tuyaAccessSecret)
                    put("tuyaDeviceId", camera.tuyaDeviceId)
                    put("tuyaStreamType", camera.tuyaStreamType)
                }
                val res = request("PUT", "${normalizeUrl(baseUrl)}/api/camera", pin, payload.toString())
                ensureOk(res)
            }
        }

    suspend fun probeCameraOnRelay(baseUrl: String, pin: String, camera: CameraConfig): Result<CameraProbeResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("host", camera.host)
                    put("onvifPort", camera.onvifPort)
                    put("username", camera.username)
                    put("password", camera.password)
                    put("autoSave", true)
                }
                val res = request("POST", "${normalizeUrl(baseUrl)}/api/camera/probe", pin, payload.toString())
                val json = runCatching { JSONObject(res.body) }.getOrNull()
                    ?: throw IllegalStateException("Relay HTTP error ${res.code}")
                if (res.code !in 200..299 || !json.optBoolean("ok", false)) {
                    throw IllegalStateException(json.optString("error", "Probe failed (HTTP ${res.code})"))
                }
                val info = json.optJSONObject("deviceInfo")
                CameraProbeResult(
                    ok = true,
                    method = json.optString("method", "onvif_soap"),
                    model = info?.optString("model", "CP-E35Q") ?: "CP-E35Q",
                    firmwareVersion = info?.optString("firmwareVersion", "") ?: "",
                    onvifPort = json.optInt("onvifPort", camera.onvifPort),
                    rtspPort = json.optInt("rtspPort", 5543),
                    rtspPath = json.optString("rtspPath", "/live/channel0"),
                    videoEncoding = json.optString("videoEncoding", "H265"),
                    profileToken = json.optString("selectedProfileToken", ""),
                    ptzSupported = json.optBoolean("ptzSupported", false),
                )
            }
        }

    suspend fun testCamera(baseUrl: String, pin: String, camera: CameraConfig): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("sourceType", camera.sourceType)
                    put("host", camera.host)
                    put("port", camera.port)
                    put("username", camera.username)
                    put("password", camera.password)
                    put("streamPath", camera.streamPath)
                    put("customRtspUrl", camera.customRtspUrl)
                    put("tuyaEndpoint", camera.tuyaEndpoint)
                    put("tuyaAccessId", camera.tuyaAccessId)
                    put("tuyaAccessSecret", camera.tuyaAccessSecret)
                    put("tuyaDeviceId", camera.tuyaDeviceId)
                    put("tuyaStreamType", camera.tuyaStreamType)
                }
                val res = request("POST", "${normalizeUrl(baseUrl)}/api/camera/test", pin, payload.toString())
                val json = runCatching { JSONObject(res.body) }.getOrNull()
                    ?: throw IllegalStateException("Relay HTTP error ${res.code}")
                if (res.code !in 200..299 || !json.optBoolean("ok", false)) {
                    throw IllegalStateException(
                        json.optString("message").ifBlank { json.optString("error", "Camera test failed (HTTP ${res.code})") }
                    )
                }
                json.optString("message", "CP-E35Q reachable!")
            }
        }

    suspend fun discoverOnRelay(baseUrl: String, pin: String): Result<List<DiscoveredCamera>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = request("POST", "${normalizeUrl(baseUrl)}/api/camera/discover", pin, "{}")
                ensureOk(res)
                val json = JSONObject(res.body)
                val arr = json.optJSONArray("cameras") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        add(
                            DiscoveredCamera(
                                host = item.optString("host"),
                                onvifPort = item.optInt("onvifPort", 8899),
                                suggestedRtspPort = item.optInt("suggestedRtspPort", 5543),
                                suggestedRtspPath = item.optString("suggestedRtspPath", "/live/channel0"),
                                name = item.optString("name", "CP Plus CP-E35Q"),
                                hardware = item.optString("hardware", "CP-E35Q"),
                            )
                        )
                    }
                }
            }
        }

    suspend fun sendPtz(baseUrl: String, pin: String, direction: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().put("direction", direction).toString()
                val res = request("POST", "${normalizeUrl(baseUrl)}/api/camera/ptz", pin, payload)
                ensureOk(res)
            }
        }

    suspend fun fetchSnapshotBytes(baseUrl: String, pin: String): Result<ByteArray> =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL("${normalizeUrl(baseUrl)}/api/camera/snapshot?t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 8000
                    if (pin.isNotBlank()) setRequestProperty("x-pairing-pin", pin)
                }
                try {
                    if (conn.responseCode !in 200..299) {
                        throw IllegalStateException("Snapshot HTTP ${conn.responseCode}")
                    }
                    val out = ByteArrayOutputStream()
                    conn.inputStream.use { input -> input.copyTo(out) }
                    out.toByteArray()
                } finally {
                    conn.disconnect()
                }
            }
        }

    suspend fun fetchLogs(baseUrl: String, pin: String): Result<List<LogEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = request("GET", "${normalizeUrl(baseUrl)}/api/logs", pin, null)
                ensureOk(res)
                val arr = JSONObject(res.body).optJSONArray("logs") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        add(
                            LogEntry(
                                at = obj.optString("at", ""),
                                level = obj.optString("level", "info"),
                                message = obj.optString("message", ""),
                            )
                        )
                    }
                }
            }
        }

    suspend fun saveYouTube(baseUrl: String, pin: String, yt: YouTubeConfig): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("mode", yt.mode)
                    put("rtmpIngestUrl", yt.rtmpIngestUrl)
                    put("streamKey", yt.streamKey)
                    put("sessionDurationHours", yt.sessionDurationHours)
                    put("autoRotate", yt.autoRotate)
                    put("alignToMidnight", yt.alignToMidnight)
                    put("splitGapSeconds", yt.splitGapSeconds)
                    put("titleTemplate", yt.titleTemplate)
                    put("privacyStatus", yt.privacyStatus)
                }
                val res = request("PUT", "${normalizeUrl(baseUrl)}/api/youtube", pin, payload.toString())
                ensureOk(res)
            }
        }

    suspend fun fetchStatus(baseUrl: String, pin: String): Result<StreamStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = request("GET", "${normalizeUrl(baseUrl)}/api/stream/status", pin, null)
                ensureOk(res)
                val json = JSONObject(res.body)
                parseStreamStatus(json, parseSessions(json.optJSONArray("recentSessions")))
            }
        }

    suspend fun connectStream(baseUrl: String, pin: String): Result<StreamStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = request("POST", "${normalizeUrl(baseUrl)}/api/stream/connect", pin, "{}")
                ensureOk(res)
                parseStreamStatus(JSONObject(res.body).getJSONObject("status"), emptyList())
            }
        }

    suspend fun disconnectStream(baseUrl: String, pin: String): Result<StreamStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = request("POST", "${normalizeUrl(baseUrl)}/api/stream/disconnect", pin, "{}")
                ensureOk(res)
                parseStreamStatus(JSONObject(res.body).getJSONObject("status"), emptyList())
            }
        }

    suspend fun rotateSessionNow(baseUrl: String, pin: String): Result<StreamStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = request("POST", "${normalizeUrl(baseUrl)}/api/stream/rotate", pin, "{}")
                ensureOk(res)
                parseStreamStatus(JSONObject(res.body).getJSONObject("status"), emptyList())
            }
        }

    private fun parseStreamStatus(json: JSONObject, sessions: List<SessionRecord>): StreamStatus {
        val currentJson = json.optJSONObject("currentSession")
        val statsJson = json.optJSONObject("lastStats")
        return StreamStatus(
            status = json.optString("status", "disconnected"),
            phoneIndependent = json.optBoolean("phoneIndependent", true),
            cameraModel = json.optString("cameraModel", "CP-E35Q"),
            codecPipeline = json.optString("codecPipeline", "CP-E35Q H.265 → H.264 (1080p) + G.711A → AAC"),
            desiredConnected = json.optBoolean("desiredConnected", false),
            currentSession = currentJson?.let { parseSession(it) },
            lastStats = statsJson?.let {
                StreamStats(
                    fps = if (it.isNull("fps")) null else it.optDouble("fps"),
                    bitrate = it.optString("bitrate").takeIf { s -> s.isNotBlank() && s != "null" },
                    streamTime = it.optString("streamTime").takeIf { s -> s.isNotBlank() && s != "null" },
                )
            },
            lastError = json.optString("lastError").takeIf { it.isNotBlank() && it != "null" },
            reconnectAttempts = json.optInt("reconnectAttempts", 0),
            recentSessions = sessions,
        )
    }

    private fun parseSessions(arr: JSONArray?): List<SessionRecord> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) add(parseSession(arr.getJSONObject(i)))
        }
    }

    private fun parseSession(obj: JSONObject): SessionRecord {
        return SessionRecord(
            id = obj.optString("id"),
            sessionNumber = obj.optInt("sessionNumber", 1),
            title = obj.optString("title", "Session"),
            mode = obj.optString("mode", "stream_key"),
            startedAt = obj.optString("startedAt", ""),
            endedAt = obj.optString("endedAt").takeIf { it.isNotBlank() && it != "null" },
            nextRotationAt = obj.optString("nextRotationAt").takeIf { it.isNotBlank() && it != "null" },
            status = obj.optString("status", "completed"),
            endReason = obj.optString("endReason").takeIf { it.isNotBlank() && it != "null" },
            durationSeconds = obj.optLong("durationSeconds", 0),
            elapsedSeconds = obj.optLong("elapsedSeconds", 0),
            remainingSeconds = if (obj.isNull("remainingSeconds")) null else obj.optLong("remainingSeconds"),
            watchUrl = obj.optString("watchUrl").takeIf { it.isNotBlank() && it != "null" },
        )
    }

    private data class HttpResponse(val code: Int, val body: String)

    private fun ensureOk(res: HttpResponse) {
        if (res.code !in 200..299) {
            val msg = runCatching { JSONObject(res.body).optString("error") }.getOrNull()
            throw IllegalStateException(msg?.takeIf { it.isNotBlank() } ?: "Relay HTTP error ${res.code}")
        }
    }

    private fun normalizeUrl(url: String): String {
        val trimmed = url.trim().trimEnd('/')
        if (trimmed.isEmpty()) return trimmed
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    private fun request(method: String, urlStr: String, pin: String, body: String?): HttpResponse {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = 10000
            setRequestProperty("Accept", "application/json")
            if (pin.isNotBlank()) setRequestProperty("x-pairing-pin", pin)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { br -> br.readText() }
            } ?: ""
            HttpResponse(code, text)
        } finally {
            conn.disconnect()
        }
    }
}
