package com.fxinternet.android.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fxinternet.android.data.AppPresetGroup
import com.fxinternet.android.data.AppSettings
import com.fxinternet.android.data.GatewayUiState
import com.fxinternet.android.data.InstalledAppInfo
import com.fxinternet.android.data.PresetApps
import com.fxinternet.android.data.RoutingMode
import com.fxinternet.android.data.TunnelSplitMode
import com.fxinternet.android.vpn.FxRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext

    val uiState: StateFlow<GatewayUiState> = FxRuntime.uiState
    val settings: StateFlow<AppSettings> = FxRuntime.settingsStore.settings

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading.asStateFlow()

    private val _keepAliveStatus = MutableStateFlow(HyperOsHelper.checkStatus(appContext))
    val keepAliveStatus: StateFlow<KeepAliveStatus> = _keepAliveStatus.asStateFlow()

    init {
        refreshInstalledApps()
    }

    fun refreshKeepAliveStatus() {
        _keepAliveStatus.value = HyperOsHelper.checkStatus(appContext)
    }

    fun refreshInstalledApps() {
        if (_appsLoading.value) return
        _appsLoading.value = true
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                val pm = appContext.packageManager
                val selfPkg = appContext.packageName
                val pkgs = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                pkgs.asSequence()
                    .filter { it.packageName != selfPkg }
                    .map { info ->
                        val isSys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                            (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                        val label = runCatching { pm.getApplicationLabel(info).toString() }
                            .getOrDefault(info.packageName)
                        InstalledAppInfo(
                            packageName = info.packageName,
                            label = label,
                            isSystem = isSys,
                            presetCategory = PresetApps.categoryOf(info.packageName)
                        )
                    }
                    .sortedWith(compareBy<InstalledAppInfo> { it.label.lowercase() }.thenBy { it.packageName })
                    .toList()
            }
            _installedApps.value = list
            _appsLoading.value = false
        }
    }

    fun togglePackage(packageName: String) {
        FxRuntime.settingsStore.update { cur ->
            val next = cur.allowedPackages.toMutableSet()
            if (!next.add(packageName)) next.remove(packageName)
            cur.copy(allowedPackages = next)
        }
    }

    fun applyPresetGroup(group: AppPresetGroup) {
        val installedSet = _installedApps.value.map { it.packageName }.toSet()
        val matching = group.packages.filter { it in installedSet }
        if (matching.isEmpty()) {
            FxRuntime.showToast("本机未检测到「${group.title}」中的常见应用")
            return
        }
        FxRuntime.settingsStore.update { cur ->
            val next = cur.allowedPackages.toMutableSet()
            val allSelected = matching.all { it in next }
            if (allSelected) {
                next.removeAll(matching.toSet())
            } else {
                next.addAll(matching)
            }
            cur.copy(allowedPackages = next)
        }
    }

    fun clearAllApps() {
        FxRuntime.settingsStore.update { it.copy(allowedPackages = emptySet()) }
    }

    fun saveSubscriptionAndFilter(url: String, nodeFilter: String) {
        val trimmed = url.trim()
        if (trimmed.isNotEmpty() && !trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            FxRuntime.showToast("订阅链接需以 http:// 或 https:// 开头")
            return
        }
        FxRuntime.settingsStore.update {
            it.copy(subscriptionUrl = trimmed, nodeFilter = nodeFilter.trim())
        }
        if (FxRuntime.uiState.value.vpnRunning) {
            FxRuntime.reloadConfig(appContext)
        } else {
            FxRuntime.showToast("订阅配置已保存")
        }
    }

    fun setTunnelSplitMode(mode: TunnelSplitMode) {
        FxRuntime.settingsStore.update { it.copy(tunnelSplitMode = mode) }
        if (FxRuntime.uiState.value.vpnRunning) {
            FxRuntime.reloadConfig(appContext)
        }
    }

    fun setAutoStartOnBoot(enabled: Boolean) {
        FxRuntime.settingsStore.update { it.copy(autoStartOnBoot = enabled) }
    }

    fun setCellularThroughputPatrol(enabled: Boolean) {
        FxRuntime.settingsStore.update { it.copy(cellularThroughputPatrol = enabled) }
    }

    fun setQuietHoursEnabled(enabled: Boolean) {
        FxRuntime.settingsStore.update { it.copy(quietHoursEnabled = enabled) }
    }

    fun setDailyQuotaMb(mb: Int) {
        FxRuntime.settingsStore.update { it.copy(dailyQuotaMb = mb) }
    }

    fun setRoutingMode(mode: RoutingMode) {
        FxRuntime.setRoutingMode(appContext, mode)
    }

    fun selectManualNode(nodeName: String) {
        FxRuntime.selectManualNode(appContext, nodeName)
    }

    fun reapplyTunnel() = FxRuntime.reapplyTunnel(appContext)
    fun manualDelay() = FxRuntime.triggerManualDelay(appContext)
    fun manualSweep() = FxRuntime.triggerManualSweep(appContext)
    fun handoffAuto() = FxRuntime.triggerHandoffAuto(appContext)
    fun refreshSubscription() = FxRuntime.triggerRefreshSubscription(appContext)
    fun restartKernel() = FxRuntime.triggerRestartKernel(appContext)
    fun stopVpn() = FxRuntime.stopVpn(appContext)
    fun startVpn() = FxRuntime.startVpn(appContext)
    fun clearToast() = FxRuntime.clearToast()
}
