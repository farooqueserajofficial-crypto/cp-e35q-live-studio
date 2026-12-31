package com.ezystream.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ezystream.app.data.AppPreferences
import com.ezystream.app.data.LocalOnvifScanner
import com.ezystream.app.data.OnvifSoapClient
import com.ezystream.app.data.RelayApiClient
import com.ezystream.app.model.AppTab
import com.ezystream.app.model.CameraConfig
import com.ezystream.app.model.DiscoveredCamera
import com.ezystream.app.model.LogEntry
import com.ezystream.app.model.RelayHealth
import com.ezystream.app.model.StreamStatus
import com.ezystream.app.model.YouTubeConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class UiState(
    val showPermissionsGate: Boolean = true,
    val activeTab: AppTab = AppTab.LIVE,
    val relayUrl: String = "http://192.168.1.50:8787",
    val pairingPin: String = "",
    val relayHealth: RelayHealth? = null,
    val oauthConfigured: Boolean = false,
    val camera: CameraConfig = CameraConfig(),
    val youtube: YouTubeConfig = YouTubeConfig(),
    val streamStatus: StreamStatus = StreamStatus(),
    val discoveredCameras: List<DiscoveredCamera> = emptyList(),
    val previewBitmap: Bitmap? = null,
    val logs: List<LogEntry> = emptyList(),
    val isBusy: Boolean = false,
    val isScanning: Boolean = false,
    val isProbing: Boolean = false,
    val isLoadingSnapshot: Boolean = false,
    val bannerMessage: String? = null,
    val errorMessage: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = AppPreferences(application)
    private val api = RelayApiClient()

    private val _ui = MutableStateFlow(
        UiState(
            showPermissionsGate = !prefs.permissionsCompleted,
            activeTab = if (prefs.setupCompleted) AppTab.LIVE else AppTab.CAMERA,
            relayUrl = prefs.relayUrl,
            pairingPin = prefs.pairingPin,
        )
    )
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var pollJob: Job? = null

    init {
        if (prefs.permissionsCompleted) {
            refreshFromRelay()
            startPolling()
        }
    }

    fun completePermissionsStep() {
        prefs.permissionsCompleted = true
        _ui.update {
            it.copy(
                showPermissionsGate = false,
                activeTab = if (prefs.setupCompleted) AppTab.LIVE else AppTab.CAMERA,
                bannerMessage = null,
                errorMessage = null,
            )
        }
        refreshFromRelay()
        startPolling()
    }

    fun selectTab(tab: AppTab) {
        _ui.update { it.copy(activeTab = tab, bannerMessage = null, errorMessage = null) }
        if (tab == AppTab.DIAGNOSTICS) loadLogs()
        if (tab == AppTab.LIVE) refreshStatusOnce()
    }

    fun updateRelayConnection(url: String, pin: String) {
        prefs.relayUrl = url
        prefs.pairingPin = pin
        _ui.update { it.copy(relayUrl = url, pairingPin = pin) }
    }

    fun updateCamera(transform: (CameraConfig) -> CameraConfig) {
        _ui.update { it.copy(camera = transform(it.camera)) }
    }

    fun updateYouTube(transform: (YouTubeConfig) -> YouTubeConfig) {
        _ui.update { it.copy(youtube = transform(it.youtube)) }
    }

    fun checkRelayAndSync() {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
            val url = _ui.value.relayUrl
            val pin = _ui.value.pairingPin
            prefs.relayUrl = url
            prefs.pairingPin = pin

            val health = api.checkHealth(url)
            _ui.update { it.copy(relayHealth = health) }
            if (!health.ok) {
                _ui.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = health.error ?: "Relay server offline at $url",
                    )
                }
                return@launch
            }

            api.fetchConfig(url, pin).fold(
                onSuccess = { snap ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            camera = snap.camera,
                            youtube = snap.youtube,
                            streamStatus = snap.status,
                            oauthConfigured = snap.oauthConfigured,
                            bannerMessage = "Synced with CP-E35Q Live Studio Relay.",
                        )
                    }
                },
                onFailure = { err ->
                    _ui.update { it.copy(isBusy = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun refreshFromRelay() {
        viewModelScope.launch {
            val url = _ui.value.relayUrl
            val pin = _ui.value.pairingPin
            val health = api.checkHealth(url)
            _ui.update { it.copy(relayHealth = health) }
            if (!health.ok) return@launch

            api.fetchConfig(url, pin).onSuccess { snap ->
                _ui.update {
                    it.copy(
                        camera = snap.camera,
                        youtube = snap.youtube,
                        streamStatus = snap.status,
                        oauthConfigured = snap.oauthConfigured,
                    )
                }
            }
        }
    }

    fun scanForCameras() {
        viewModelScope.launch {
            _ui.update { it.copy(isScanning = true, errorMessage = null, bannerMessage = null) }
            val merged = LinkedHashMap<String, DiscoveredCamera>()

            LocalOnvifScanner.discover(getApplication(), timeoutMs = 2400).forEach { merged[it.host] = it }
            api.discoverOnRelay(_ui.value.relayUrl, _ui.value.pairingPin).onSuccess { remote ->
                remote.forEach { merged[it.host] = it }
            }

            val result = merged.values.toList()
            _ui.update {
                it.copy(
                    isScanning = false,
                    discoveredCameras = result,
                    bannerMessage = if (result.isEmpty()) {
                        "No ONVIF camera responded. Ensure CP-E35Q is on firmware v2.21.051+, unpaired/re-added, and ONVIF is ON in ezyKam+."
                    } else {
                        "Found ${result.size} camera(s). Tap one to auto-fill IP & port."
                    },
                )
            }
        }
    }

    fun applyDiscoveredCamera(cam: DiscoveredCamera) {
        _ui.update {
            it.copy(
                camera = it.camera.copy(
                    sourceType = "onvif_rtsp",
                    cameraName = cam.name.ifBlank { "CP Plus CP-E35Q" },
                    host = cam.host,
                    onvifPort = cam.onvifPort,
                    port = cam.suggestedRtspPort,
                    streamPath = cam.suggestedRtspPath,
                ),
                bannerMessage = "Selected ${cam.host}. Enter your ONVIF password and tap Auto-Probe CP-E35Q Stream.",
            )
        }
    }

    fun autoProbeCpE35q() {
        viewModelScope.launch {
            val cam = _ui.value.camera
            if (cam.host.isBlank()) {
                _ui.update { it.copy(errorMessage = "Enter or discover your CP-E35Q IP address first.") }
                return@launch
            }
            _ui.update { it.copy(isProbing = true, errorMessage = null, bannerMessage = null) }

            // Try relay-side ONVIF SOAP probe first; fall back to direct phone-to-camera ONVIF SOAP probe
            val relayRes = api.probeCameraOnRelay(_ui.value.relayUrl, _ui.value.pairingPin, cam)
            val probe = relayRes.getOrNull() ?: OnvifSoapClient.probeLocally(
                host = cam.host,
                preferredPort = cam.onvifPort,
                username = cam.username,
                password = cam.password,
            )

            if (probe.ok) {
                val isHevc = probe.videoEncoding.contains("265", ignoreCase = true) ||
                    probe.videoEncoding.contains("hevc", ignoreCase = true)
                _ui.update {
                    it.copy(
                        isProbing = false,
                        camera = it.camera.copy(
                            cameraModel = probe.model.ifBlank { "CP-E35Q" },
                            firmwareVersion = probe.firmwareVersion,
                            onvifPort = probe.onvifPort,
                            port = probe.rtspPort,
                            streamPath = probe.rtspPath,
                            onvifProfileToken = probe.profileToken,
                            ptzSupported = probe.ptzSupported,
                            videoCodec = if (isHevc) "h265_to_h264" else "copy",
                        ),
                        bannerMessage = "Auto-detected ${probe.model} (${probe.firmwareVersion}): RTSP :${probe.rtspPort}${probe.rtspPath} (${probe.videoEncoding}).",
                    )
                }
            } else {
                _ui.update {
                    it.copy(
                        isProbing = false,
                        errorMessage = probe.error ?: relayRes.exceptionOrNull()?.message ?: "CP-E35Q probe failed.",
                    )
                }
            }
        }
    }

    fun testCameraConnection() {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
            api.testCamera(_ui.value.relayUrl, _ui.value.pairingPin, _ui.value.camera).fold(
                onSuccess = { msg -> _ui.update { it.copy(isBusy = false, bannerMessage = msg) } },
                onFailure = { err -> _ui.update { it.copy(isBusy = false, errorMessage = err.message) } }
            )
        }
    }

    fun saveCameraSettings(advanceToYouTube: Boolean = false) {
        val current = _ui.value
        if (!current.camera.consentGranted) {
            _ui.update { it.copy(errorMessage = "Please check the CP-E35Q ezyKam+ consent box first.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
            prefs.relayUrl = current.relayUrl
            prefs.pairingPin = current.pairingPin
            api.saveCamera(current.relayUrl, current.pairingPin, current.camera).fold(
                onSuccess = {
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            activeTab = if (advanceToYouTube) AppTab.YOUTUBE else it.activeTab,
                            bannerMessage = "CP-E35Q camera & H.265 pipeline saved on relay.",
                        )
                    }
                },
                onFailure = { err ->
                    _ui.update { it.copy(isBusy = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun saveYouTubeSettings() {
        val current = _ui.value
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
            api.saveYouTube(current.relayUrl, current.pairingPin, current.youtube).fold(
                onSuccess = {
                    prefs.setupCompleted = true
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            activeTab = AppTab.LIVE,
                            bannerMessage = "YouTube 24-hour session schedule saved! Tap CONNECT to go live.",
                        )
                    }
                    refreshStatusOnce()
                },
                onFailure = { err ->
                    _ui.update { it.copy(isBusy = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun toggleConnect() {
        val isActive = _ui.value.streamStatus.status in setOf("live", "connecting", "rotating", "reconnecting")
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
            val res = if (isActive) {
                api.disconnectStream(_ui.value.relayUrl, _ui.value.pairingPin)
            } else {
                api.connectStream(_ui.value.relayUrl, _ui.value.pairingPin)
            }
            res.fold(
                onSuccess = { st ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            streamStatus = st.copy(recentSessions = it.streamStatus.recentSessions),
                            bannerMessage = if (isActive) {
                                "Disconnected cleanly. Session sealed on YouTube."
                            } else {
                                "Connected! CP-E35Q is streaming on your relay — phone is no longer needed."
                            },
                        )
                    }
                    refreshStatusOnce()
                },
                onFailure = { err ->
                    _ui.update { it.copy(isBusy = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun startFreshSessionNow() {
        viewModelScope.launch {
            _ui.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
            api.rotateSessionNow(_ui.value.relayUrl, _ui.value.pairingPin).fold(
                onSuccess = { st ->
                    _ui.update {
                        it.copy(
                            isBusy = false,
                            streamStatus = st.copy(recentSessions = it.streamStatus.recentSessions),
                            bannerMessage = "Rotated cleanly to a brand-new YouTube session.",
                        )
                    }
                    refreshStatusOnce()
                },
                onFailure = { err ->
                    _ui.update { it.copy(isBusy = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun refreshSnapshot() {
        viewModelScope.launch {
            _ui.update { it.copy(isLoadingSnapshot = true, errorMessage = null) }
            api.fetchSnapshotBytes(_ui.value.relayUrl, _ui.value.pairingPin).fold(
                onSuccess = { bytes ->
                    val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                    _ui.update {
                        it.copy(
                            isLoadingSnapshot = false,
                            previewBitmap = bmp,
                            errorMessage = if (bmp == null) "Received invalid JPEG frame from camera." else null,
                        )
                    }
                },
                onFailure = { err ->
                    _ui.update { it.copy(isLoadingSnapshot = false, errorMessage = err.message) }
                }
            )
        }
    }

    fun movePtz(direction: String) {
        viewModelScope.launch {
            api.sendPtz(_ui.value.relayUrl, _ui.value.pairingPin, direction).onFailure { err ->
                _ui.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    fun loadLogs() {
        viewModelScope.launch {
            api.fetchLogs(_ui.value.relayUrl, _ui.value.pairingPin).onSuccess { list ->
                _ui.update { it.copy(logs = list) }
            }
        }
    }

    fun refreshStatusOnce() {
        viewModelScope.launch {
            api.fetchStatus(_ui.value.relayUrl, _ui.value.pairingPin).fold(
                onSuccess = { st ->
                    _ui.update {
                        val prev = it.relayHealth
                        it.copy(
                            streamStatus = st,
                            relayHealth = RelayHealth(
                                ok = true,
                                cameraModel = st.cameraModel,
                                pinRequired = prev?.pinRequired ?: false,
                                oauthConfigured = prev?.oauthConfigured ?: it.oauthConfigured,
                                status = st.status,
                            ),
                        )
                    }
                },
                onFailure = { err ->
                    _ui.update {
                        val prev = it.relayHealth
                        it.copy(
                            relayHealth = RelayHealth(
                                ok = false,
                                cameraModel = prev?.cameraModel ?: it.camera.cameraModel,
                                pinRequired = prev?.pinRequired ?: false,
                                oauthConfigured = prev?.oauthConfigured ?: it.oauthConfigured,
                                status = "offline",
                                error = err.message,
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                if (!_ui.value.showPermissionsGate && _ui.value.activeTab == AppTab.LIVE) {
                    refreshStatusOnce()
                }
                delay(5000)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        pollJob?.cancel()
    }
}
