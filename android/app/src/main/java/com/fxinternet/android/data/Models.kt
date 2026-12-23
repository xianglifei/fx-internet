package com.fxinternet.android.data

enum class RoutingMode(val wire: String, val label: String) {
    DELAY("delay", "按延迟"),
    SWEEP("sweep", "按实测"),
    MANUAL("manual", "按手动");

    companion object {
        fun fromWire(value: String?): RoutingMode =
            entries.firstOrNull { it.wire == value } ?: SWEEP
    }
}

enum class TunnelSplitMode(val wire: String, val label: String, val description: String) {
    SMART_HYBRID(
        "smart_hybrid",
        "智能混合（推荐）",
        "未勾选 App 系统级直连；勾选 App 进隧道后，国内域名仍直连，境外走代理（适合浏览器）"
    ),
    ALL_PROXY(
        "all_proxy",
        "白名单全代理",
        "未勾选 App 系统级直连；勾选 App 内所有非局域网流量全部走代理"
    );

    companion object {
        fun fromWire(value: String?): TunnelSplitMode =
            entries.firstOrNull { it.wire == value } ?: SMART_HYBRID
    }
}

enum class NetworkKind(val label: String) {
    WIFI("Wi-Fi"),
    CELLULAR("移动网络"),
    OTHER("其他网络"),
    NONE("无网络")
}

enum class HealthLevel {
    IDLE,
    GREEN,
    YELLOW,
    RED
}

data class AppSettings(
    val subscriptionUrl: String = "",
    val allowedPackages: Set<String> = emptySet(),
    val routingMode: RoutingMode = RoutingMode.SWEEP,
    val manualNode: String? = null,
    val tunnelSplitMode: TunnelSplitMode = TunnelSplitMode.SMART_HYBRID,
    val nodeFilter: String = "",
    val autoStartOnBoot: Boolean = true,
    val cellularThroughputPatrol: Boolean = false,
    val dailyQuotaMb: Int = 250,
    val quietHoursEnabled: Boolean = true,
    val vpnDesiredActive: Boolean = false
)

data class NodeSnapshot(
    val fullName: String,
    val shortName: String,
    val displayLabel: String = displayNodeLabel(fullName),
    val alive: Boolean,
    val checked: Boolean = true,
    val delayMs: Int?,
    val measuredMbps: Double?,
    val isCurrent: Boolean,
    val isFastest: Boolean
)

data class PatrolEvent(
    val ts: String,
    val type: String,
    val summary: String,
    val costMb: Double = 0.0,
    val manual: Boolean = false,
    val sweep: Map<String, Double> = emptyMap(),
    val rawFields: Map<String, String> = emptyMap()
)

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val presetCategory: String? = null
)

data class GatewayUiState(
    val vpnRunning: Boolean = false,
    val vpnStarting: Boolean = false,
    val kernelRunning: Boolean = false,
    val kernelVersion: String? = null,
    val networkKind: NetworkKind = NetworkKind.NONE,
    val directOk: Boolean? = null,
    val directCheckedAt: String? = null,
    val proxyOk: Boolean? = null,
    val level: HealthLevel = HealthLevel.IDLE,
    val statusTitle: String = "未启动",
    val statusSubtitle: String = "点击下方按钮启动全自动分流代理",
    val bannerMessage: String? = null,
    val routingMode: RoutingMode = RoutingMode.SWEEP,
    val proxyNow: String = "",
    val autoNow: String = "",
    val pinned: Boolean = false,
    val speedMbps: Double = 0.0,
    val proxyConns: Int = 0,
    val nodes: List<NodeSnapshot> = emptyList(),
    val lastSweepAt: String? = null,
    val lastHealthAt: String? = null,
    val costTodayMb: Double = 0.0,
    val quotaMb: Int = 250,
    val nextPatrolAt: String? = null,
    val patrolRunning: Boolean = false,
    val events: List<PatrolEvent> = emptyList(),
    val activeAllowedPackages: Set<String> = emptySet(),
    val recentLogs: List<String> = emptyList(),
    val toastMessage: String? = null
)

fun shortNodeName(name: String): String {
    val idx = name.lastIndexOf('@')
    return if (idx >= 0 && idx + 1 < name.length) name.substring(idx + 1) else name
}

private val FQDN_HOST_PORT_REGEX = Regex("^([a-zA-Z0-9-]+)\\.(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(?::(\\d+))?$")

fun displayNodeLabel(name: String): String {
    val short = shortNodeName(name).trim()
    if (short.isEmpty()) return short
    val match = FQDN_HOST_PORT_REGEX.matchEntire(short) ?: return short
    val hostPrefix = match.groupValues[1]
    val port = match.groupValues[2]
    return if (port.isEmpty() || port == "443") hostPrefix else "$hostPrefix :$port"
}
