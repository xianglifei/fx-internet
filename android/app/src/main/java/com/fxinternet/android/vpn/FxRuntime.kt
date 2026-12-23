package com.fxinternet.android.vpn

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.fxinternet.android.data.FilePatrolStorage
import com.fxinternet.android.data.GatewayUiState
import com.fxinternet.android.data.RoutingMode
import com.fxinternet.android.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.LocalDate

object FxRuntime {
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var patrolStorage: FilePatrolStorage
        private set

    private val _uiState = MutableStateFlow(GatewayUiState())
    val uiState: StateFlow<GatewayUiState> = _uiState.asStateFlow()

    @Volatile
    var uiForeground: Boolean = false

    fun init(context: Context) {
        if (!::settingsStore.isInitialized) {
            settingsStore = SettingsStore(context.applicationContext)
            patrolStorage = FilePatrolStorage(File(context.applicationContext.filesDir, "patrol"))
            val s = settingsStore.current
            val events = patrolStorage.recentEvents(40)
            val usageMb = patrolStorage.todayUsageBytes(LocalDate.now()) / 1e6
            val persisted = patrolStorage.loadState()
            _uiState.update {
                it.copy(
                    routingMode = s.routingMode,
                    quotaMb = s.dailyQuotaMb,
                    costTodayMb = Math.round(usageMb * 100.0) / 100.0,
                    lastSweepAt = persisted.lastSweepAt,
                    events = events
                )
            }
        }
    }

    internal fun updateState(block: (GatewayUiState) -> GatewayUiState) {
        _uiState.update(block)
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun startVpn(context: Context) {
        val intent = Intent(context, FxVpnService::class.java).apply {
            action = FxVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopVpn(context: Context) {
        val intent = Intent(context, FxVpnService::class.java).apply {
            action = FxVpnService.ACTION_STOP
        }
        context.startService(intent)
    }

    fun reapplyTunnel(context: Context) {
        if (!_uiState.value.vpnRunning) return
        val intent = Intent(context, FxVpnService::class.java).apply {
            action = FxVpnService.ACTION_REAPPLY_TUN
        }
        context.startService(intent)
    }

    fun reloadConfig(context: Context) {
        if (!_uiState.value.vpnRunning) return
        val intent = Intent(context, FxVpnService::class.java).apply {
            action = FxVpnService.ACTION_RELOAD_CONFIG
        }
        context.startService(intent)
    }

    fun triggerManualDelay(context: Context) = sendAction(context, FxVpnService.ACTION_MANUAL_DELAY)
    fun triggerManualSweep(context: Context) = sendAction(context, FxVpnService.ACTION_MANUAL_SWEEP)
    fun triggerHandoffAuto(context: Context) = sendAction(context, FxVpnService.ACTION_HANDOFF_AUTO)
    fun triggerRefreshSubscription(context: Context) = sendAction(context, FxVpnService.ACTION_REFRESH_SUB)
    fun triggerRestartKernel(context: Context) = sendAction(context, FxVpnService.ACTION_RESTART_KERNEL)

    fun setRoutingMode(context: Context, mode: RoutingMode, node: String? = null) {
        settingsStore.update { it.copy(routingMode = mode, manualNode = node ?: it.manualNode) }
        _uiState.update { it.copy(routingMode = mode) }
        if (_uiState.value.vpnRunning) {
            val intent = Intent(context, FxVpnService::class.java).apply {
                action = FxVpnService.ACTION_SET_MODE
                putExtra(FxVpnService.EXTRA_MODE, mode.wire)
                if (node != null) putExtra(FxVpnService.EXTRA_NODE, node)
            }
            context.startService(intent)
        }
    }

    fun selectManualNode(context: Context, nodeName: String) {
        if (settingsStore.current.routingMode != RoutingMode.MANUAL) {
            showToast("请先切换到「按手动」模式")
            return
        }
        settingsStore.update { it.copy(manualNode = nodeName) }
        if (_uiState.value.vpnRunning) {
            val intent = Intent(context, FxVpnService::class.java).apply {
                action = FxVpnService.ACTION_SELECT_NODE
                putExtra(FxVpnService.EXTRA_NODE, nodeName)
            }
            context.startService(intent)
        }
    }

    private fun sendAction(context: Context, actionName: String) {
        if (!_uiState.value.vpnRunning) {
            showToast("请先启动代理服务")
            return
        }
        val intent = Intent(context, FxVpnService::class.java).apply { action = actionName }
        context.startService(intent)
    }
}
