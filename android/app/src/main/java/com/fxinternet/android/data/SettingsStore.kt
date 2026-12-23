package com.fxinternet.android.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    val current: AppSettings get() = _settings.value

    private fun load(): AppSettings {
        return AppSettings(
            subscriptionUrl = prefs.getString(KEY_SUB_URL, "") ?: "",
            allowedPackages = (prefs.getStringSet(KEY_ALLOWED_PKGS, emptySet()) ?: emptySet()).toSet(),
            routingMode = RoutingMode.fromWire(prefs.getString(KEY_ROUTING_MODE, RoutingMode.SWEEP.wire)),
            manualNode = prefs.getString(KEY_MANUAL_NODE, null),
            tunnelSplitMode = TunnelSplitMode.fromWire(
                prefs.getString(KEY_SPLIT_MODE, TunnelSplitMode.SMART_HYBRID.wire)
            ),
            nodeFilter = prefs.getString(KEY_NODE_FILTER, "") ?: "",
            autoStartOnBoot = prefs.getBoolean(KEY_AUTO_START, true),
            cellularThroughputPatrol = prefs.getBoolean(KEY_CELLULAR_PATROL, false),
            dailyQuotaMb = prefs.getInt(KEY_DAILY_QUOTA_MB, 250).coerceIn(50, 2000),
            quietHoursEnabled = prefs.getBoolean(KEY_QUIET_HOURS, true),
            vpnDesiredActive = prefs.getBoolean(KEY_VPN_DESIRED, false)
        )
    }

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val next = transform(_settings.value)
        save(next)
        _settings.value = next
        return next
    }

    private fun save(s: AppSettings) {
        prefs.edit()
            .putString(KEY_SUB_URL, s.subscriptionUrl.trim())
            .putStringSet(KEY_ALLOWED_PKGS, s.allowedPackages.toSet())
            .putString(KEY_ROUTING_MODE, s.routingMode.wire)
            .putString(KEY_MANUAL_NODE, s.manualNode)
            .putString(KEY_SPLIT_MODE, s.tunnelSplitMode.wire)
            .putString(KEY_NODE_FILTER, s.nodeFilter.trim())
            .putBoolean(KEY_AUTO_START, s.autoStartOnBoot)
            .putBoolean(KEY_CELLULAR_PATROL, s.cellularThroughputPatrol)
            .putInt(KEY_DAILY_QUOTA_MB, s.dailyQuotaMb)
            .putBoolean(KEY_QUIET_HOURS, s.quietHoursEnabled)
            .putBoolean(KEY_VPN_DESIRED, s.vpnDesiredActive)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "fx_internet_settings"
        private const val KEY_SUB_URL = "subscription_url"
        private const val KEY_ALLOWED_PKGS = "allowed_packages"
        private const val KEY_ROUTING_MODE = "routing_mode"
        private const val KEY_MANUAL_NODE = "manual_node"
        private const val KEY_SPLIT_MODE = "tunnel_split_mode"
        private const val KEY_NODE_FILTER = "node_filter"
        private const val KEY_AUTO_START = "auto_start_on_boot"
        private const val KEY_CELLULAR_PATROL = "cellular_throughput_patrol"
        private const val KEY_DAILY_QUOTA_MB = "daily_quota_mb"
        private const val KEY_QUIET_HOURS = "quiet_hours_enabled"
        private const val KEY_VPN_DESIRED = "vpn_desired_active"
    }
}
