package com.fxinternet.android.ui

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.fxinternet.android.data.AppSettings
import com.fxinternet.android.data.GatewayUiState
import com.fxinternet.android.data.HealthLevel
import com.fxinternet.android.data.InstalledAppInfo
import com.fxinternet.android.data.NetworkKind
import com.fxinternet.android.data.NodeSnapshot
import com.fxinternet.android.data.PatrolEvent
import com.fxinternet.android.data.RoutingMode
import com.fxinternet.android.data.TunnelSplitMode
import org.junit.Rule
import org.junit.Test

class UiScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    private val sampleNodes = listOf(
        NodeSnapshot("JMS@c59s1-LA-CN2", "c59s1-LA-CN2", alive = true, delayMs = 142, measuredMbps = 28.4, isCurrent = true, isFastest = true),
        NodeSnapshot("JMS@c59s2-LA-GIA", "c59s2-LA-GIA", alive = true, delayMs = 156, measuredMbps = 22.1, isCurrent = false, isFastest = false),
        NodeSnapshot("JMS@c59s3-JP-SoftBank", "c59s3-JP-SoftBank", alive = true, delayMs = 98, measuredMbps = 19.6, isCurrent = false, isFastest = false),
        NodeSnapshot("JMS@c59s4-US-Direct", "c59s4-US-Direct", alive = true, delayMs = 178, measuredMbps = 11.2, isCurrent = false, isFastest = false),
        NodeSnapshot("JMS@c59s5-NL-EU", "c59s5-NL-EU", alive = true, delayMs = 235, measuredMbps = 15.8, isCurrent = false, isFastest = false),
        NodeSnapshot("JMS@c59s801-HK", "c59s801-HK", alive = false, delayMs = null, measuredMbps = 0.0, isCurrent = false, isFastest = false)
    )

    private val sampleEvents = listOf(
        PatrolEvent("2026-12-22T22:10:03", "steady_ok", "AUTO 正常 (c59s1-LA-CN2 28.4Mbps)", costMb = 4.0),
        PatrolEvent("2026-12-22T21:10:19", "handoff", "拥堵消退：AUTO (c59s1-LA-CN2 26.8Mbps) 达标，已交还 AUTO", costMb = 36.0),
        PatrolEvent("2026-12-22T20:10:05", "pin_ok", "钉住节点 c59s3-JP-SoftBank 正常 (24.1Mbps，连续达标 1/2)", costMb = 4.0),
        PatrolEvent("2026-12-22T19:10:28", "congestion_pin", "拥堵钉住 c59s3-JP-SoftBank (25.3Mbps，原 AUTO 7.2Mbps)", costMb = 40.0),
        PatrolEvent("2026-12-22T18:22:11", "cellular_ok", "移动网络省流：c59s1-LA-CN2 存活 (148ms)", costMb = 0.0),
        PatrolEvent("2026-12-22T17:15:40", "manual_sweep", "手动实测完成：当前 c59s1-LA-CN2 28.4Mbps，最快 c59s1-LA-CN2 28.4Mbps", costMb = 36.0, manual = true)
    )

    private val sampleAllowed = setOf(
        "com.openai.chatgpt",
        "com.anthropic.claude",
        "com.google.android.youtube",
        "com.twitter.android",
        "org.telegram.messenger",
        "com.android.chrome"
    )

    private val sampleSettings = AppSettings(
        subscriptionUrl = "https://jmssub.net/members/getsub.php?service=123456&id=example-secret&format=clash",
        allowedPackages = sampleAllowed,
        routingMode = RoutingMode.SWEEP,
        tunnelSplitMode = TunnelSplitMode.SMART_HYBRID,
        autoStartOnBoot = true,
        cellularThroughputPatrol = false,
        dailyQuotaMb = 250,
        quietHoursEnabled = true
    )

    private val sampleApps = listOf(
        InstalledAppInfo("com.openai.chatgpt", "ChatGPT", isSystem = false, presetCategory = "AI 工具"),
        InstalledAppInfo("com.anthropic.claude", "Claude", isSystem = false, presetCategory = "AI 工具"),
        InstalledAppInfo("com.google.android.youtube", "YouTube", isSystem = false, presetCategory = "社交影音"),
        InstalledAppInfo("com.twitter.android", "X", isSystem = false, presetCategory = "社交影音"),
        InstalledAppInfo("org.telegram.messenger", "Telegram", isSystem = false, presetCategory = "社交影音"),
        InstalledAppInfo("com.android.chrome", "Chrome", isSystem = false, presetCategory = "Google 与浏览器"),
        InstalledAppInfo("com.github.android", "GitHub", isSystem = false, presetCategory = "开发与效率"),
        InstalledAppInfo("com.google.android.gm", "Gmail", isSystem = false, presetCategory = "Google 与浏览器"),
        InstalledAppInfo("com.tencent.mm", "微信", isSystem = false, presetCategory = null),
        InstalledAppInfo("com.eg.android.AlipayGphone", "支付宝", isSystem = false, presetCategory = null),
        InstalledAppInfo("com.ss.android.ugc.aweme", "抖音", isSystem = false, presetCategory = null),
        InstalledAppInfo("com.sankuai.meituan", "美团", isSystem = false, presetCategory = null)
    )

    @Test
    fun s01_overview_steady_light() {
        val state = GatewayUiState(
            vpnRunning = true,
            kernelRunning = true,
            kernelVersion = "v1.19.35",
            networkKind = NetworkKind.WIFI,
            directOk = true,
            proxyOk = true,
            level = HealthLevel.GREEN,
            statusTitle = "一切正常",
            statusSubtitle = "按实测自动选优 · 出口 c59s1-LA-CN2",
            routingMode = RoutingMode.SWEEP,
            proxyNow = "AUTO",
            autoNow = "JMS@c59s1-LA-CN2",
            pinned = false,
            speedMbps = 18.6,
            proxyConns = 12,
            nodes = sampleNodes,
            lastSweepAt = "20:10",
            lastHealthAt = "22:15",
            costTodayMb = 84.0,
            quotaMb = 250,
            nextPatrolAt = "23:10",
            events = sampleEvents,
            activeAllowedPackages = sampleAllowed
        )
        paparazzi.snapshot {
            AppShell(tab = 0, darkTheme = false) {
                OverviewScreen(
                    state = state,
                    settings = sampleSettings,
                    onToggleVpn = {},
                    onSelectMode = {},
                    onSelectNode = {},
                    onManualDelay = {},
                    onManualSweep = {},
                    onHandoffAuto = {},
                    onRefreshSub = {},
                    onGoToApps = {},
                    onGoToSettings = {}
                )
            }
        }
    }

    @Test
    fun s02_overview_pinned_dark() {
        val pinnedNodes = sampleNodes.map {
            it.copy(
                isCurrent = it.shortName == "c59s3-JP-SoftBank",
                isFastest = it.shortName == "c59s3-JP-SoftBank",
                measuredMbps = if (it.shortName == "c59s3-JP-SoftBank") 29.8 else if (it.shortName == "c59s1-LA-CN2") 6.4 else it.measuredMbps
            )
        }
        val state = GatewayUiState(
            vpnRunning = true,
            kernelRunning = true,
            kernelVersion = "v1.19.35",
            networkKind = NetworkKind.WIFI,
            directOk = true,
            proxyOk = true,
            level = HealthLevel.YELLOW,
            statusTitle = "已钉住最快节点",
            statusSubtitle = "当前出口 c59s3-JP-SoftBank · 拥堵消退后自动交还 AUTO",
            routingMode = RoutingMode.SWEEP,
            proxyNow = "JMS@c59s3-JP-SoftBank",
            autoNow = "JMS@c59s1-LA-CN2",
            pinned = true,
            speedMbps = 24.3,
            proxyConns = 9,
            nodes = pinnedNodes,
            lastSweepAt = "20:10",
            lastHealthAt = "20:15",
            costTodayMb = 124.0,
            quotaMb = 250,
            nextPatrolAt = "21:10",
            events = sampleEvents,
            activeAllowedPackages = sampleAllowed
        )
        paparazzi.snapshot {
            AppShell(tab = 0, darkTheme = true) {
                OverviewScreen(
                    state = state,
                    settings = sampleSettings,
                    onToggleVpn = {},
                    onSelectMode = {},
                    onSelectNode = {},
                    onManualDelay = {},
                    onManualSweep = {},
                    onHandoffAuto = {},
                    onRefreshSub = {},
                    onGoToApps = {},
                    onGoToSettings = {}
                )
            }
        }
    }

    @Test
    fun s03_overview_onboarding_and_alert() {
        val state = GatewayUiState(
            vpnRunning = false,
            kernelRunning = false,
            networkKind = NetworkKind.CELLULAR,
            directOk = true,
            proxyOk = null,
            level = HealthLevel.IDLE,
            statusTitle = "未启动",
            statusSubtitle = "点击下方按钮启动全自动分流代理",
            routingMode = RoutingMode.SWEEP,
            nodes = emptyList()
        )
        paparazzi.snapshot {
            AppShell(tab = 0, darkTheme = false) {
                OverviewScreen(
                    state = state,
                    settings = AppSettings(),
                    onToggleVpn = {},
                    onSelectMode = {},
                    onSelectNode = {},
                    onManualDelay = {},
                    onManualSweep = {},
                    onHandoffAuto = {},
                    onRefreshSub = {},
                    onGoToApps = {},
                    onGoToSettings = {}
                )
            }
        }
    }

    @Test
    fun s04_patrol_history_sheet() {
        paparazzi.snapshot {
            FxInternetTheme(darkTheme = false) {
                val fx = LocalFxPalette.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Surface(
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        color = fx.surface
                    ) {
                        Box(modifier = Modifier.padding(top = 20.dp)) {
                            PatrolHistorySheet(
                                events = sampleEvents,
                                costTodayMb = 84.0,
                                quotaMb = 250,
                                nextPatrolAt = "23:10"
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun s05_apps_allowlist() {
        val state = GatewayUiState(
            vpnRunning = true,
            activeAllowedPackages = sampleAllowed - "com.android.chrome" // triggers hot-apply banner
        )
        paparazzi.snapshot {
            AppShell(tab = 1, darkTheme = false) {
                AppsScreen(
                    state = state,
                    settings = sampleSettings,
                    installedApps = sampleApps,
                    loading = false,
                    onTogglePackage = {},
                    onApplyPreset = {},
                    onClearAll = {},
                    onReapplyTunnel = {}
                )
            }
        }
    }

    @Test
    fun s06_settings_and_hyperos_checklist() {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_6.copy(screenHeight = 4200)
        )
        val state = GatewayUiState(
            vpnRunning = true,
            kernelRunning = true,
            kernelVersion = "v1.19.35",
            recentLogs = listOf(
                "[22:10:01] [patrol] AUTO 正常 (c59s1-LA-CN2 28.4Mbps)",
                "[21:42:15] 底层网络切换 → Wi-Fi，清理失效连接并自检",
                "[21:42:17] 切网自检 (Wi-Fi)"
            )
        )
        val keepAlive = KeepAliveStatus(
            ignoringBatteryOpt = true,
            notificationsEnabled = true,
            vpnAuthorized = true,
            isXiaomiDevice = true,
            romSummary = "Xiaomi 15 Pro · Android 15 (HyperOS 4)"
        )
        paparazzi.snapshot {
            AppShell(tab = 2, darkTheme = false) {
                SettingsScreen(
                    state = state,
                    settings = sampleSettings,
                    keepAlive = keepAlive,
                    onSaveSubscription = { _, _ -> },
                    onSelectSplitMode = {},
                    onToggleAutoStart = {},
                    onToggleCellularPatrol = {},
                    onToggleQuietHours = {},
                    onSelectQuota = {},
                    onRestartKernel = {},
                    onRefreshKeepAlive = {}
                )
            }
        }
    }
}

@Composable
private fun AppShell(
    tab: Int,
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    FxInternetTheme(darkTheme = darkTheme) {
        val fx = LocalFxPalette.current
        Scaffold(
            containerColor = fx.bg,
            bottomBar = {
                NavigationBar(containerColor = fx.surface) {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = {},
                        icon = { Icon(Icons.Outlined.Radar, contentDescription = null) },
                        label = { Text("概览") }
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = {},
                        icon = { Icon(Icons.Outlined.Apps, contentDescription = null) },
                        label = { Text("分流应用") }
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = {},
                        icon = { Icon(Icons.Outlined.Tune, contentDescription = null) },
                        label = { Text("设置与保活") }
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                content()
            }
        }
    }
}
