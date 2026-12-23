package com.fxinternet.android

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.fxinternet.android.ui.AppsScreen
import com.fxinternet.android.ui.FxInternetTheme
import com.fxinternet.android.ui.LocalFxPalette
import com.fxinternet.android.ui.MainViewModel
import com.fxinternet.android.ui.OverviewScreen
import com.fxinternet.android.ui.SettingsScreen
import com.fxinternet.android.vpn.FxRuntime

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.refreshKeepAliveStatus()
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpn()
        } else {
            FxRuntime.showToast("需要授予 VPN 权限才能建立分流隧道")
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshKeepAliveStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        setContent {
            FxInternetTheme {
                val fx = LocalFxPalette.current
                val uiState by viewModel.uiState.collectAsState()
                val settings by viewModel.settings.collectAsState()
                val apps by viewModel.installedApps.collectAsState()
                val appsLoading by viewModel.appsLoading.collectAsState()
                val keepAlive by viewModel.keepAliveStatus.collectAsState()

                var tab by remember { mutableIntStateOf(0) }
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(uiState.toastMessage) {
                    val msg = uiState.toastMessage
                    if (!msg.isNullOrBlank()) {
                        snackbarHostState.showSnackbar(msg)
                        viewModel.clearToast()
                    }
                }

                Scaffold(
                    containerColor = fx.bg,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        NavigationBar(containerColor = fx.surface) {
                            NavigationBarItem(
                                selected = tab == 0,
                                onClick = { tab = 0 },
                                icon = { Icon(Icons.Outlined.Radar, contentDescription = null) },
                                label = { Text("概览") }
                            )
                            NavigationBarItem(
                                selected = tab == 1,
                                onClick = { tab = 1 },
                                icon = { Icon(Icons.Outlined.Apps, contentDescription = null) },
                                label = { Text("分流应用") }
                            )
                            NavigationBarItem(
                                selected = tab == 2,
                                onClick = {
                                    tab = 2
                                    viewModel.refreshKeepAliveStatus()
                                },
                                icon = { Icon(Icons.Outlined.Tune, contentDescription = null) },
                                label = { Text("设置与保活") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (tab) {
                            0 -> OverviewScreen(
                                state = uiState,
                                settings = settings,
                                onToggleVpn = { handleToggleVpn() },
                                onSelectMode = { viewModel.setRoutingMode(it) },
                                onSelectNode = { viewModel.selectManualNode(it) },
                                onManualDelay = { viewModel.manualDelay() },
                                onManualSweep = { viewModel.manualSweep() },
                                onHandoffAuto = { viewModel.handoffAuto() },
                                onRefreshSub = { viewModel.refreshSubscription() },
                                onGoToApps = { tab = 1 },
                                onGoToSettings = { tab = 2 }
                            )
                            1 -> AppsScreen(
                                state = uiState,
                                settings = settings,
                                installedApps = apps,
                                loading = appsLoading,
                                onTogglePackage = { viewModel.togglePackage(it) },
                                onApplyPreset = { viewModel.applyPresetGroup(it) },
                                onClearAll = { viewModel.clearAllApps() },
                                onReapplyTunnel = { viewModel.reapplyTunnel() }
                            )
                            2 -> SettingsScreen(
                                state = uiState,
                                settings = settings,
                                keepAlive = keepAlive,
                                onSaveSubscription = { u, f -> viewModel.saveSubscriptionAndFilter(u, f) },
                                onSelectSplitMode = { viewModel.setTunnelSplitMode(it) },
                                onToggleAutoStart = { viewModel.setAutoStartOnBoot(it) },
                                onToggleCellularPatrol = { viewModel.setCellularThroughputPatrol(it) },
                                onToggleQuietHours = { viewModel.setQuietHoursEnabled(it) },
                                onSelectQuota = { viewModel.setDailyQuotaMb(it) },
                                onRestartKernel = { viewModel.restartKernel() },
                                onRefreshKeepAlive = { viewModel.refreshKeepAliveStatus() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        FxRuntime.uiForeground = true
        viewModel.refreshKeepAliveStatus()
    }

    override fun onPause() {
        FxRuntime.uiForeground = false
        super.onPause()
    }

    private fun handleToggleVpn() {
        val state = viewModel.uiState.value
        if (state.vpnRunning) {
            viewModel.stopVpn()
            return
        }
        val s = viewModel.settings.value
        if (s.subscriptionUrl.isBlank()) {
            FxRuntime.showToast("请先在「设置与保活」中填入订阅链接")
            return
        }
        if (s.allowedPackages.isEmpty()) {
            FxRuntime.showToast("请先在「分流应用」中至少勾选一个需要代理的软件")
            return
        }
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            viewModel.startVpn()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
