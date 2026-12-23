package com.fxinternet.android.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import com.fxinternet.android.MainActivity
import com.fxinternet.android.R
import com.fxinternet.android.core.ManualPatrolKind
import com.fxinternet.android.core.MihomoConfigBuilder
import com.fxinternet.android.core.MihomoProcessManager
import com.fxinternet.android.core.OkHttpMihomoClient
import com.fxinternet.android.core.PatrolContext
import com.fxinternet.android.core.PatrolEngine
import com.fxinternet.android.core.ProxyEntry
import com.fxinternet.android.data.HealthLevel
import com.fxinternet.android.data.NetworkKind
import com.fxinternet.android.data.NodeSnapshot
import com.fxinternet.android.data.RoutingMode
import com.fxinternet.android.data.shortNodeName
import hev.htproxy.TProxyService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.roundToInt

class FxVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()

    private lateinit var processManager: MihomoProcessManager
    private lateinit var mihomoClient: OkHttpMihomoClient
    private lateinit var patrolEngine: PatrolEngine
    private lateinit var networkWatcher: NetworkWatcher

    @Volatile
    private var controllerSecret: String = ""

    @Volatile
    private var tunFd: ParcelFileDescriptor? = null

    @Volatile
    private var isRunning: Boolean = false

    @Volatile
    private var screenOn: Boolean = true

    @Volatile
    private var lastScreenOffMs: Long = 0L

    @Volatile
    private var lastUnderlyingNetwork: Network? = null

    private var monitorJob: Job? = null
    private var directJob: Job? = null
    private var patrolJob: Job? = null
    private var netSwitchRecoveryJob: Job? = null

    private var lastNotifSummary: String = ""
    private var screenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenOn = false
                    lastScreenOffMs = System.currentTimeMillis()
                }
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    val idleMs = System.currentTimeMillis() - lastScreenOffMs
                    if (isRunning && idleMs > 10 * 60 * 1000L) {
                        serviceScope.launch {
                            runLivenessPatrol("亮屏唤醒测活")
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        FxRuntime.init(this)
        ensureNotificationChannel()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        screenOn = pm.isInteractive

        controllerSecret = generateSecret()
        processManager = MihomoProcessManager(this, serviceScope) { _ ->
            FxRuntime.updateState { it.copy(recentLogs = processManager.recentLogs()) }
        }
        mihomoClient = OkHttpMihomoClient(secretProvider = { controllerSecret })
        patrolEngine = PatrolEngine(
            gateway = mihomoClient,
            storage = FxRuntime.patrolStorage,
            onLog = { msg -> processManager.appendLog("[patrol] $msg") },
            onRunningChanged = { running ->
                FxRuntime.updateState { it.copy(patrolRunning = running) }
            }
        )
        networkWatcher = NetworkWatcher(this) { network, kind ->
            handleUnderlyingNetworkChange(network, kind)
        }
        registerScreenReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when (action) {
            ACTION_STOP -> {
                FxRuntime.settingsStore.update { it.copy(vpnDesiredActive = false) }
                serviceScope.launch { stopEngine(stopSelfAfter = true) }
                return START_NOT_STICKY
            }
            ACTION_REAPPLY_TUN -> {
                serviceScope.launch { reapplyTunnelOnly() }
                return START_STICKY
            }
            ACTION_RELOAD_CONFIG -> {
                serviceScope.launch { reloadKernelConfig() }
                return START_STICKY
            }
            ACTION_MANUAL_DELAY -> {
                serviceScope.launch {
                    val outcome = patrolEngine.runManual(ManualPatrolKind.DELAY, FxRuntime.settingsStore.current)
                    FxRuntime.showToast(outcome.message)
                    refreshUiSnapshotOnce()
                }
                return START_STICKY
            }
            ACTION_MANUAL_SWEEP -> {
                serviceScope.launch {
                    FxRuntime.showToast("开始全量下载实测，请稍候…")
                    val outcome = patrolEngine.runManual(ManualPatrolKind.SWEEP, FxRuntime.settingsStore.current)
                    FxRuntime.showToast(outcome.message)
                    refreshUiSnapshotOnce()
                }
                return START_STICKY
            }
            ACTION_HANDOFF_AUTO -> {
                serviceScope.launch {
                    val ok = mihomoClient.selectProxy("PROXY", "AUTO")
                    FxRuntime.showToast(if (ok) "已恢复自动选优 (AUTO)" else "恢复自动选优失败")
                    refreshUiSnapshotOnce()
                }
                return START_STICKY
            }
            ACTION_REFRESH_SUB -> {
                serviceScope.launch {
                    FxRuntime.showToast("正在直连刷新订阅…")
                    val ok = mihomoClient.updateProvider()
                    if (ok) {
                        delay(1500)
                        mihomoClient.testGroupDelay("PROXY", 4000)
                    }
                    FxRuntime.showToast(if (ok) "订阅已刷新" else "订阅刷新失败，请检查链接或网络")
                    refreshUiSnapshotOnce()
                }
                return START_STICKY
            }
            ACTION_RESTART_KERNEL -> {
                serviceScope.launch { restartKernelOnly() }
                return START_STICKY
            }
            ACTION_SET_MODE -> {
                val mode = RoutingMode.fromWire(intent.getStringExtra(EXTRA_MODE))
                val node = intent.getStringExtra(EXTRA_NODE)
                serviceScope.launch { applyRoutingMode(mode, node) }
                return START_STICKY
            }
            ACTION_SELECT_NODE -> {
                val node = intent.getStringExtra(EXTRA_NODE) ?: return START_STICKY
                serviceScope.launch {
                    val ok = mihomoClient.selectProxy("PROXY", node)
                    FxRuntime.showToast(if (ok) "已切换到 ${shortNodeName(node)}" else "切换节点失败")
                    refreshUiSnapshotOnce()
                }
                return START_STICKY
            }
            ACTION_START, SERVICE_INTERFACE, null -> {
                // Handle explicit start, Always-on VPN (SERVICE_INTERFACE), and START_STICKY redelivery (null)
                promoteToForeground("正在启动全自动代理网关…")
                FxRuntime.settingsStore.update { it.copy(vpnDesiredActive = true) }
                serviceScope.launch { startEngine() }
                return START_STICKY
            }
            else -> return START_STICKY
        }
    }

    override fun onRevoke() {
        processManager.appendLog("系统撤销了 VPN 权限，停止服务")
        FxRuntime.settingsStore.update { it.copy(vpnDesiredActive = false) }
        serviceScope.launch { stopEngine(stopSelfAfter = true) }
        super.onRevoke()
    }

    override fun onDestroy() {
        unregisterScreenReceiver()
        networkWatcher.stop()
        stopTunnelSync()
        processManager.stop()
        isRunning = false
        FxRuntime.updateState {
            it.copy(
                vpnRunning = false,
                vpnStarting = false,
                kernelRunning = false,
                level = HealthLevel.IDLE,
                statusTitle = "未启动",
                statusSubtitle = "点击下方按钮启动全自动分流代理",
                activeAllowedPackages = emptySet()
            )
        }
        requestTileRefresh()
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun startEngine() = lifecycleMutex.withLock {
        if (isRunning) {
            refreshUiSnapshotOnce()
            return@withLock
        }

        val settings = FxRuntime.settingsStore.current
        if (settings.subscriptionUrl.isBlank()) {
            failStart("请先在「设置与保活」中粘贴 Clash/Mihomo 订阅链接")
            return@withLock
        }

        val allowed = resolveAllowedInstalledPackages(settings.allowedPackages)
        if (allowed.isEmpty()) {
            failStart("请先在「分流应用」中至少勾选一个需要走代理的软件")
            return@withLock
        }

        FxRuntime.updateState {
            it.copy(
                vpnStarting = true,
                bannerMessage = null,
                statusTitle = "正在启动…",
                statusSubtitle = "正在校验配置并拉起 mihomo 内核"
            )
        }

        networkWatcher.start()

        val yaml = try {
            MihomoConfigBuilder.buildMihomoYaml(
                subscriptionUrl = settings.subscriptionUrl,
                controllerSecret = controllerSecret,
                splitMode = settings.tunnelSplitMode
            )
        } catch (e: Exception) {
            failStart("订阅链接格式无效：${e.message}")
            return@withLock
        }

        val valid = processManager.writeAndValidateConfig(yaml)
        if (valid.isFailure) {
            failStart(valid.exceptionOrNull()?.message ?: "mihomo 配置校验失败")
            return@withLock
        }

        processManager.startSupervised()
        val version = waitForKernelReady(timeoutMs = 10_000L)
        if (version == null) {
            processManager.stop()
            failStart("mihomo 内核启动超时，请查看「设置 → 运行日志」")
            return@withLock
        }
        processManager.appendLog("mihomo 已就绪 ($version)")

        val tunStarted = startTunnelSync(allowed)
        if (!tunStarted) {
            processManager.stop()
            failStart("无法建立 Android VPN 隧道，请确认已授予 VPN 权限")
            return@withLock
        }

        isRunning = true
        FxRuntime.updateState {
            it.copy(
                vpnRunning = true,
                vpnStarting = false,
                kernelRunning = true,
                kernelVersion = version,
                activeAllowedPackages = allowed,
                bannerMessage = null
            )
        }
        requestTileRefresh()

        // Apply saved routing mode (manual/delay) on startup
        applySavedModeOnStart(settings.routingMode, settings.manualNode)

        startBackgroundLoops()
        updateNotification("运行中 · ${allowed.size} 个应用分流")
        processManager.appendLog("VPN 隧道已建立，${allowed.size} 个应用走分流，其余全部系统直连")

        // Wait for provider nodes to load, then trigger an initial free delay check so latency populates promptly
        serviceScope.launch {
            repeat(15) {
                if (!isRunning) return@launch
                if (mihomoClient.getProviderProxies().isNotEmpty()) {
                    mihomoClient.testGroupDelay("PROXY", 4000)
                    refreshUiSnapshotOnce()
                    return@launch
                }
                delay(1000)
            }
        }
    }

    private suspend fun failStart(reason: String) {
        processManager.appendLog("启动终止：$reason")
        FxRuntime.updateState {
            it.copy(
                vpnRunning = false,
                vpnStarting = false,
                kernelRunning = false,
                level = HealthLevel.RED,
                statusTitle = "启动失败",
                statusSubtitle = reason,
                bannerMessage = reason
            )
        }
        FxRuntime.showToast(reason)
        FxRuntime.settingsStore.update { it.copy(vpnDesiredActive = false) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun stopEngine(stopSelfAfter: Boolean) = lifecycleMutex.withLock {
        monitorJob?.cancel()
        directJob?.cancel()
        patrolJob?.cancel()
        netSwitchRecoveryJob?.cancel()
        monitorJob = null
        directJob = null
        patrolJob = null

        stopTunnelSync()
        processManager.stop()
        networkWatcher.stop()
        isRunning = false

        FxRuntime.updateState {
            it.copy(
                vpnRunning = false,
                vpnStarting = false,
                kernelRunning = false,
                proxyOk = null,
                speedMbps = 0.0,
                proxyConns = 0,
                level = HealthLevel.IDLE,
                statusTitle = "未启动",
                statusSubtitle = "点击下方按钮启动全自动分流代理",
                bannerMessage = null,
                activeAllowedPackages = emptySet()
            )
        }
        requestTileRefresh()
        if (stopSelfAfter) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun reapplyTunnelOnly() = lifecycleMutex.withLock {
        if (!isRunning) return@withLock
        val allowed = resolveAllowedInstalledPackages(FxRuntime.settingsStore.current.allowedPackages)
        if (allowed.isEmpty()) {
            FxRuntime.showToast("至少需要保留一个分流应用")
            return@withLock
        }
        processManager.appendLog("热更新分流应用列表 (${allowed.size} 个)…")
        stopTunnelSync()
        val ok = startTunnelSync(allowed)
        if (ok) {
            FxRuntime.updateState { it.copy(activeAllowedPackages = allowed) }
            FxRuntime.showToast("已生效：当前 ${allowed.size} 个应用走分流")
            updateNotification("运行中 · ${allowed.size} 个应用分流")
        } else {
            FxRuntime.showToast("隧道重建失败，请重新开启代理")
        }
    }

    private suspend fun reloadKernelConfig() = lifecycleMutex.withLock {
        if (!isRunning) return@withLock
        val settings = FxRuntime.settingsStore.current
        val yaml = runCatching {
            MihomoConfigBuilder.buildMihomoYaml(
                subscriptionUrl = settings.subscriptionUrl,
                controllerSecret = controllerSecret,
                splitMode = settings.tunnelSplitMode
            )
        }.getOrElse {
            FxRuntime.showToast("配置无效：${it.message}")
            return@withLock
        }
        val valid = processManager.writeAndValidateConfig(yaml)
        if (valid.isFailure) {
            FxRuntime.showToast(valid.exceptionOrNull()?.message ?: "配置校验失败")
            return@withLock
        }
        processManager.stop()
        delay(300)
        processManager.startSupervised()
        val ver = waitForKernelReady(8000L)
        if (ver != null) {
            mihomoClient.testGroupDelay("PROXY", 4000)
            FxRuntime.showToast("配置已应用并重载内核")
        } else {
            FxRuntime.showToast("内核重载超时，请检查日志")
        }
        refreshUiSnapshotOnce()
    }

    private suspend fun restartKernelOnly() = lifecycleMutex.withLock {
        if (!isRunning) return@withLock
        processManager.appendLog("手动重启 mihomo 内核")
        processManager.stop()
        delay(300)
        processManager.startSupervised()
        val ver = waitForKernelReady(8000L)
        FxRuntime.showToast(if (ver != null) "内核已重启 ($ver)" else "内核重启超时")
        refreshUiSnapshotOnce()
    }

    private suspend fun applyRoutingMode(mode: RoutingMode, requestedNode: String?) {
        val proxies = mihomoClient.getProxies()
        val cur = proxies["PROXY"]?.now.orEmpty()
        when (mode) {
            RoutingMode.DELAY -> {
                if (cur != "AUTO") mihomoClient.selectProxy("PROXY", "AUTO")
                FxRuntime.showToast("已切换：按延迟自动选优（零实测流量）")
            }
            RoutingMode.SWEEP -> {
                if (cur != "AUTO") mihomoClient.selectProxy("PROXY", "AUTO")
                FxRuntime.showToast("已切换：按实测自动选优")
                val netKind = networkWatcher.currentKind()
                if (netKind == NetworkKind.WIFI || FxRuntime.settingsStore.current.cellularThroughputPatrol) {
                    serviceScope.launch {
                        patrolEngine.runAuto(
                            PatrolContext(
                                settings = FxRuntime.settingsStore.current,
                                networkKind = netKind,
                                screenOn = true,
                                proxyConns = FxRuntime.uiState.value.proxyConns,
                                forceSweep = true
                            )
                        )
                        refreshUiSnapshotOnce()
                    }
                }
            }
            RoutingMode.MANUAL -> {
                val target = requestedNode
                    ?: if (cur.isNotEmpty() && cur != "AUTO") cur else proxies["AUTO"]?.now.orEmpty()
                if (target.isNotEmpty()) {
                    mihomoClient.selectProxy("PROXY", target)
                    FxRuntime.settingsStore.update { it.copy(manualNode = target) }
                    FxRuntime.showToast("已切换：按手动模式 (${shortNodeName(target)})")
                } else {
                    FxRuntime.showToast("已切换：按手动模式，点击节点即可切换")
                }
            }
        }
        refreshUiSnapshotOnce()
    }

    private suspend fun applySavedModeOnStart(mode: RoutingMode, manualNode: String?) {
        if (mode == RoutingMode.MANUAL && !manualNode.isNullOrBlank()) {
            delay(800)
            mihomoClient.selectProxy("PROXY", manualNode)
        } else if (mode == RoutingMode.DELAY) {
            delay(800)
            mihomoClient.selectProxy("PROXY", "AUTO")
        }
    }

    private fun startTunnelSync(allowedPackages: Set<String>): Boolean {
        val tproxyFile = File(filesDir, "tproxy.yaml")
        tproxyFile.writeText(MihomoConfigBuilder.buildTunnelYaml())

        val builder = Builder()
            .setSession("fx-internet")
            .setBlocking(false)
            .setMtu(MihomoConfigBuilder.TUN_MTU)
            .addAddress(MihomoConfigBuilder.TUN_IPV4, 30)
            .addRoute("0.0.0.0", 0)
            .addAddress(MihomoConfigBuilder.TUN_IPV6, 128)
            .addRoute("::", 0)
            .addDnsServer(MihomoConfigBuilder.MAPDNS_ADDR)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        // Strict per-app allowlist: only selected apps enter TUN, all others go native DIRECT
        var added = 0
        for (pkg in allowedPackages) {
            if (pkg == packageName) continue
            try {
                builder.addAllowedApplication(pkg)
                added++
            } catch (_: Exception) {
                // App might have been uninstalled
            }
        }
        if (added == 0) return false

        lastUnderlyingNetwork?.let { net ->
            builder.setUnderlyingNetworks(arrayOf(net))
        }

        val pfd = builder.establish() ?: return false
        tunFd = pfd

        val started = runCatching {
            TProxyService.TProxyStartService(tproxyFile.absolutePath, pfd.fd)
        }.getOrDefault(false)

        if (!started) {
            runCatching { pfd.close() }
            tunFd = null
            return false
        }
        return true
    }

    private fun stopTunnelSync() {
        runCatching {
            if (TProxyService.TProxyIsRunning()) {
                TProxyService.TProxyStopService()
            }
        }
        val pfd = tunFd
        tunFd = null
        if (pfd != null) {
            runCatching { pfd.close() }
        }
    }

    private fun resolveAllowedInstalledPackages(configured: Set<String>): Set<String> {
        val pm = packageManager
        return configured.filter { pkg ->
            pkg != packageName && runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }.toSet()
    }

    private suspend fun waitForKernelReady(timeoutMs: Long): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val ver = mihomoClient.getVersion()
            if (!ver.isNullOrBlank()) return ver
            delay(250)
        }
        return null
    }

    private fun startBackgroundLoops() {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            var prevBytes: Long? = null
            var prevTsMs: Long = 0L
            while (isActive && isRunning) {
                val (newBytes, newTs) = pollKernelOnce(prevBytes, prevTsMs)
                prevBytes = newBytes
                prevTsMs = newTs
                val intervalMs = when {
                    FxRuntime.uiForeground -> 2_000L
                    screenOn -> 6_000L
                    else -> 20_000L
                }
                delay(intervalMs)
            }
        }

        directJob?.cancel()
        directJob = serviceScope.launch {
            while (isActive && isRunning) {
                if (screenOn || FxRuntime.uiForeground) {
                    val ok = mihomoClient.checkDirect204()
                    val nowStr = LocalTime.now().format(HHMMSS_FMT)
                    FxRuntime.updateState { it.copy(directOk = ok, directCheckedAt = nowStr) }
                }
                delay(if (screenOn) 30_000L else 90_000L)
            }
        }

        patrolJob?.cancel()
        patrolJob = serviceScope.launch {
            var lastPatrolHourKey = ""
            while (isActive && isRunning) {
                val now = LocalDateTime.now()
                val hourKey = now.format(HOUR_KEY_FMT)
                if (now.minute >= PATROL_MINUTE && hourKey != lastPatrolHourKey) {
                    lastPatrolHourKey = hourKey
                    val settings = FxRuntime.settingsStore.current
                    patrolEngine.runAuto(
                        PatrolContext(
                            settings = settings,
                            networkKind = networkWatcher.currentKind(),
                            screenOn = screenOn,
                            proxyConns = FxRuntime.uiState.value.proxyConns,
                            now = now
                        )
                    )
                    refreshUiSnapshotOnce()
                }
                delay(45_000L)
            }
        }
    }

    private suspend fun pollKernelOnce(
        prevTotalBytes: Long?,
        prevTsMs: Long
    ): Pair<Long?, Long> {
        val version = mihomoClient.getVersion()
        val nowMs = System.currentTimeMillis()
        if (version == null) {
            updateDerivedUiState(
                version = null,
                proxies = emptyMap(),
                proxyConns = 0,
                speedMbps = 0.0
            )
            return null to 0L
        }
        val proxies = mihomoClient.getProxies()
        val providerProxies = mihomoClient.getProviderProxies()
        val conns = mihomoClient.getConnections()
        var speedMbps = 0.0
        var nextTotal = prevTotalBytes
        if (conns != null) {
            val total = conns.downloadTotal + conns.uploadTotal
            if (prevTotalBytes != null && prevTsMs > 0L && nowMs > prevTsMs) {
                val deltaBytes = max(0L, total - prevTotalBytes)
                val deltaSec = (nowMs - prevTsMs) / 1000.0
                speedMbps = ((deltaBytes * 8.0 / deltaSec / 1e6) * 10.0).roundToInt() / 10.0
            }
            nextTotal = total
        }
        updateDerivedUiState(
            version = version,
            proxies = proxies,
            providerProxies = providerProxies,
            proxyConns = conns?.proxyConns ?: 0,
            speedMbps = speedMbps
        )
        return nextTotal to nowMs
    }

    private suspend fun refreshUiSnapshotOnce() {
        if (!isRunning) return
        pollKernelOnce(null, 0L)
    }

    private fun updateDerivedUiState(
        version: String?,
        proxies: Map<String, ProxyEntry>,
        providerProxies: Map<String, ProxyEntry> = emptyMap(),
        proxyConns: Int,
        speedMbps: Double
    ) {
        val settings = FxRuntime.settingsStore.current
        val persisted = FxRuntime.patrolStorage.loadState()
        val events = FxRuntime.patrolStorage.recentEvents(40)
        val lastEvent = events.lastOrNull()
        val costTodayMb = Math.round(
            (FxRuntime.patrolStorage.todayUsageBytes(LocalDate.now()) / 1e6) * 100.0
        ) / 100.0

        val proxyGroup = proxies["PROXY"]
        val autoGroup = proxies["AUTO"]
        val proxyNow = proxyGroup?.now.orEmpty()
        val autoNow = autoGroup?.now.orEmpty()
        val effective = if (proxyNow == "AUTO") autoNow else proxyNow
        val pinned = proxyNow.isNotEmpty() && proxyNow != "AUTO"

        val nodeNames = proxyGroup?.all.orEmpty().filter { n ->
            n != "AUTO" && n != "DIRECT" && n != "REJECT" &&
                (settings.nodeFilter.isBlank() || n.contains(settings.nodeFilter, ignoreCase = true))
        }

        val sweepMap = persisted.lastSweepMbps
        val hasSweep = sweepMap.values.any { it > 0.0 }
        val fastestMeasuredShort = sweepMap.filterValues { it > 0.0 }.maxByOrNull { it.value }?.key
        var latestHealthTime: String? = null

        val rawSnapshots = nodeNames.map { full ->
            // Provider leaf nodes live in /providers/proxies/SUB (not in /proxies)
            val entry = providerProxies[full] ?: proxies[full]
            val short = shortNodeName(full)
            val delay = entry?.lastDelayMs
            val checkTime = entry?.lastCheckTime
            val checked = entry != null && (delay != null || checkTime != null || !entry.alive)
            if (checkTime != null && (latestHealthTime == null || checkTime > latestHealthTime!!)) {
                latestHealthTime = checkTime
            }
            NodeSnapshot(
                fullName = full,
                shortName = short,
                displayLabel = com.fxinternet.android.data.displayNodeLabel(full),
                alive = entry?.alive ?: true,
                checked = checked,
                delayMs = delay,
                measuredMbps = sweepMap[short],
                isCurrent = full == effective,
                isFastest = false
            )
        }

        val lowestDelayFull = rawSnapshots
            .filter { it.alive && it.delayMs != null && it.delayMs > 0 }
            .minByOrNull { it.delayMs!! }
            ?.fullName

        val snapshots = rawSnapshots
            .map { snap ->
                val isFastest = if (hasSweep) {
                    snap.shortName == fastestMeasuredShort && (snap.measuredMbps ?: 0.0) > 0.0 && snap.alive
                } else {
                    snap.fullName == lowestDelayFull
                }
                snap.copy(isFastest = isFastest)
            }
            .sortedWith(
                if (hasSweep) {
                    compareByDescending<NodeSnapshot> { it.alive }
                        .thenByDescending { it.measuredMbps ?: -1.0 }
                        .thenBy { it.delayMs ?: Int.MAX_VALUE }
                } else {
                    compareByDescending<NodeSnapshot> { it.alive }
                        .thenBy { it.delayMs ?: Int.MAX_VALUE }
                }
            )

        val kernelUp = version != null
        val netKind = networkWatcher.currentKind()
        val anyAliveNode = snapshots.any { it.alive }
        val exitLabel = com.fxinternet.android.data.displayNodeLabel(effective)

        val level: HealthLevel
        val title: String
        val subtitle: String
        var banner: String? = null
        val proxyOk: Boolean

        when {
            !kernelUp -> {
                level = HealthLevel.RED
                title = "内核异常"
                subtitle = "mihomo 内核未响应，系统正在自动拉起"
                banner = "mihomo 内核未运行，正在自动重启；未选中的国内 App 不受影响。"
                proxyOk = false
            }
            netKind == NetworkKind.NONE -> {
                level = HealthLevel.YELLOW
                title = "等待网络恢复"
                subtitle = "当前无可用 Wi-Fi 或移动网络"
                proxyOk = false
            }
            nodeNames.isEmpty() -> {
                level = HealthLevel.RED
                title = "暂无可用节点"
                subtitle = "订阅尚未拉取成功或节点列表为空"
                banner = "订阅中没有可用节点，请检查订阅链接是否正确，或点击刷新订阅。国内直连 App 不受影响。"
                proxyOk = false
            }
            lastEvent?.type == "all_dead" && !anyAliveNode -> {
                level = HealthLevel.RED
                title = "全部节点失联"
                subtitle = "通常是订阅过期或服务商换 IP，系统将自动直连刷新重试"
                banner = "所有代理节点暂不可用，系统会通过直连定期更新订阅自动恢复。其余直连 App 照常可用。"
                proxyOk = false
            }
            pinned && settings.routingMode == RoutingMode.SWEEP -> {
                level = HealthLevel.YELLOW
                title = "已钉住最快节点"
                subtitle = "当前出口 $exitLabel · 拥堵消退后自动交还 AUTO"
                proxyOk = true
            }
            settings.routingMode == RoutingMode.MANUAL -> {
                level = HealthLevel.GREEN
                title = "手动选路运行中"
                subtitle = "当前出口 $exitLabel · 点击节点可随时切换"
                proxyOk = true
            }
            else -> {
                level = HealthLevel.GREEN
                val modeDesc = if (settings.routingMode == RoutingMode.DELAY ||
                    (netKind == NetworkKind.CELLULAR && !settings.cellularThroughputPatrol)
                ) {
                    "按延迟省流自动选优"
                } else {
                    "按实测自动选优"
                }
                title = "一切正常"
                subtitle = "$modeDesc · 出口 $exitLabel"
                proxyOk = true
            }
        }

        val healthAtShort = latestHealthTime?.let {
            if (it.length >= 16) it.substring(11, 16) else null
        }
        val sweepAtShort = persisted.lastSweepAt?.let {
            if (it.length >= 16) it.substring(11, 16) else null
        }

        FxRuntime.updateState {
            it.copy(
                vpnRunning = isRunning,
                kernelRunning = kernelUp,
                kernelVersion = version,
                networkKind = netKind,
                proxyOk = proxyOk,
                level = level,
                statusTitle = title,
                statusSubtitle = subtitle,
                bannerMessage = banner,
                routingMode = settings.routingMode,
                proxyNow = proxyNow,
                autoNow = autoNow,
                pinned = pinned,
                speedMbps = speedMbps,
                proxyConns = proxyConns,
                nodes = snapshots,
                lastSweepAt = sweepAtShort,
                lastHealthAt = healthAtShort,
                costTodayMb = costTodayMb,
                quotaMb = settings.dailyQuotaMb,
                nextPatrolAt = computeNextPatrolTime(),
                events = events.reversed(),
                recentLogs = processManager.recentLogs()
            )
        }

        val appCount = FxRuntime.uiState.value.activeAllowedPackages.size
        val exitShort = shortNodeName(effective).ifBlank { "选择中" }
        val notifLine = "$title · $exitShort · ${netKind.label} · ${appCount}个应用分流"
        if (notifLine != lastNotifSummary) {
            lastNotifSummary = notifLine
            updateNotification(notifLine)
        }
    }

    private fun handleUnderlyingNetworkChange(network: Network?, kind: NetworkKind) {
        val prev = lastUnderlyingNetwork
        lastUnderlyingNetwork = network
        FxRuntime.updateState { it.copy(networkKind = kind) }

        if (!isRunning) return

        runCatching {
            setUnderlyingNetworks(if (network != null) arrayOf(network) else null)
        }
        if (prev != network && network != null) {
            processManager.appendLog("底层网络切换 → ${kind.label}，清理失效连接并自检")
            netSwitchRecoveryJob?.cancel()
            netSwitchRecoveryJob = serviceScope.launch {
                delay(1500)
                mihomoClient.closeAllConnections()
                val directOk = mihomoClient.checkDirect204()
                FxRuntime.updateState {
                    it.copy(directOk = directOk, directCheckedAt = LocalTime.now().format(HHMMSS_FMT))
                }
                runLivenessPatrol("切网自检 (${kind.label})")
            }
        }
    }

    private suspend fun runLivenessPatrol(reason: String) {
        if (!isRunning) return
        processManager.appendLog(reason)
        patrolEngine.runAuto(
            PatrolContext(
                settings = FxRuntime.settingsStore.current,
                networkKind = networkWatcher.currentKind(),
                screenOn = screenOn,
                proxyConns = FxRuntime.uiState.value.proxyConns,
                livenessOnly = true
            )
        )
        refreshUiSnapshotOnce()
    }

    private fun computeNextPatrolTime(): String {
        val now = LocalDateTime.now()
        var next = now.withMinute(PATROL_MINUTE).withSecond(0).withNano(0)
        if (!next.isAfter(now)) {
            next = next.plusHours(1)
        }
        return next.format(HHMM_FMT)
    }

    private fun promoteToForeground(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FxVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_radar)
            .setContentTitle("fx-internet 智能分流网关")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, "停止", stopIntent)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_vpn),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    setShowBadge(false)
                    description = "保持智能代理网关后台常驻并展示当前节点状态"
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenReceiver, filter)
        screenReceiverRegistered = true
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { unregisterReceiver(screenReceiver) }
        screenReceiverRegistered = false
    }

    private fun requestTileRefresh() {
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, FxTileService::class.java)
            )
        }
    }

    private fun generateSecret(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val ACTION_START = "com.fxinternet.android.action.START"
        const val ACTION_STOP = "com.fxinternet.android.action.STOP"
        const val ACTION_REAPPLY_TUN = "com.fxinternet.android.action.REAPPLY_TUN"
        const val ACTION_RELOAD_CONFIG = "com.fxinternet.android.action.RELOAD_CONFIG"
        const val ACTION_MANUAL_DELAY = "com.fxinternet.android.action.MANUAL_DELAY"
        const val ACTION_MANUAL_SWEEP = "com.fxinternet.android.action.MANUAL_SWEEP"
        const val ACTION_HANDOFF_AUTO = "com.fxinternet.android.action.HANDOFF_AUTO"
        const val ACTION_REFRESH_SUB = "com.fxinternet.android.action.REFRESH_SUB"
        const val ACTION_RESTART_KERNEL = "com.fxinternet.android.action.RESTART_KERNEL"
        const val ACTION_SET_MODE = "com.fxinternet.android.action.SET_MODE"
        const val ACTION_SELECT_NODE = "com.fxinternet.android.action.SELECT_NODE"
        const val EXTRA_MODE = "mode"
        const val EXTRA_NODE = "node"

        private const val CHANNEL_ID = "fx_internet_vpn_channel"
        private const val NOTIF_ID = 1001
        private const val PATROL_MINUTE = 10

        private val HHMM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        private val HHMMSS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
        private val HOUR_KEY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd-HH")
    }
}
