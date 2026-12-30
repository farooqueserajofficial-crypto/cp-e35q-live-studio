package com.ezystream.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ezystream.app.model.AppTab
import com.ezystream.app.ui.CameraConsentScreen
import com.ezystream.app.ui.DiagnosticsScreen
import com.ezystream.app.ui.HomeControlScreen
import com.ezystream.app.ui.MainViewModel
import com.ezystream.app.ui.PermissionsScreen
import com.ezystream.app.ui.YouTubeSetupScreen
import com.ezystream.app.ui.theme.EzyStreamTheme
import com.ezystream.app.ui.theme.SlateBg
import com.ezystream.app.ui.theme.SlateSurface

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            EzyStreamTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = SlateBg) {
                    val vm: MainViewModel = viewModel()
                    val ui by vm.ui.collectAsState()

                    if (ui.showPermissionsGate) {
                        PermissionsScreen(onContinue = { vm.completePermissionsStep() })
                    } else {
                        Scaffold(
                            containerColor = SlateBg,
                            bottomBar = {
                                NavigationBar(containerColor = SlateSurface) {
                                    NavigationBarItem(
                                        selected = ui.activeTab == AppTab.LIVE,
                                        onClick = { vm.selectTab(AppTab.LIVE) },
                                        icon = { Icon(Icons.Rounded.PlayCircle, contentDescription = "Live") },
                                        label = { Text("Live") },
                                    )
                                    NavigationBarItem(
                                        selected = ui.activeTab == AppTab.CAMERA,
                                        onClick = { vm.selectTab(AppTab.CAMERA) },
                                        icon = { Icon(Icons.Rounded.Videocam, contentDescription = "CP-E35Q") },
                                        label = { Text("CP-E35Q") },
                                    )
                                    NavigationBarItem(
                                        selected = ui.activeTab == AppTab.YOUTUBE,
                                        onClick = { vm.selectTab(AppTab.YOUTUBE) },
                                        icon = { Icon(Icons.Rounded.Autorenew, contentDescription = "YouTube") },
                                        label = { Text("YouTube") },
                                    )
                                    NavigationBarItem(
                                        selected = ui.activeTab == AppTab.DIAGNOSTICS,
                                        onClick = { vm.selectTab(AppTab.DIAGNOSTICS) },
                                        icon = { Icon(Icons.Rounded.Terminal, contentDescription = "Logs") },
                                        label = { Text("Logs") },
                                    )
                                }
                            }
                        ) { innerPadding ->
                            Box(modifier = Modifier.padding(innerPadding)) {
                                when (ui.activeTab) {
                                    AppTab.LIVE -> HomeControlScreen(
                                        ui = ui,
                                        onToggleConnect = { vm.toggleConnect() },
                                        onRotateNow = { vm.startFreshSessionNow() },
                                        onRefresh = { vm.refreshFromRelay() },
                                        onRefreshSnapshot = { vm.refreshSnapshot() },
                                        onMovePtz = { dir -> vm.movePtz(dir) },
                                    )

                                    AppTab.CAMERA -> CameraConsentScreen(
                                        ui = ui,
                                        onRelayChange = { url, pin -> vm.updateRelayConnection(url, pin) },
                                        onCheckRelay = { vm.checkRelayAndSync() },
                                        onCameraChange = { transform -> vm.updateCamera(transform) },
                                        onScanCameras = { vm.scanForCameras() },
                                        onAutoProbe = { vm.autoProbeCpE35q() },
                                        onSelectDiscovered = { cam -> vm.applyDiscoveredCamera(cam) },
                                        onTestCamera = { vm.testCameraConnection() },
                                        onSaveAndContinue = { vm.saveCameraSettings(advanceToYouTube = true) },
                                    )

                                    AppTab.YOUTUBE -> YouTubeSetupScreen(
                                        ui = ui,
                                        onYouTubeChange = { transform -> vm.updateYouTube(transform) },
                                        onSaveAndFinish = { vm.saveYouTubeSettings() },
                                    )

                                    AppTab.DIAGNOSTICS -> DiagnosticsScreen(
                                        ui = ui,
                                        onRefreshLogs = { vm.loadLogs() },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
