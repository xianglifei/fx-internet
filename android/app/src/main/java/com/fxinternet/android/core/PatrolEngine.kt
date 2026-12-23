package com.fxinternet.android.core

import com.fxinternet.android.data.AppSettings
import com.fxinternet.android.data.FilePatrolStorage
import com.fxinternet.android.data.NetworkKind
import com.fxinternet.android.data.PatrolEvent
import com.fxinternet.android.data.PatrolStorage
import com.fxinternet.android.data.RoutingMode
import com.fxinternet.android.data.shortNodeName
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.max
import kotlin.math.roundToInt

enum class ManualPatrolKind {
    DELAY,
    SWEEP
}

data class PatrolContext(
    val settings: AppSettings,
    val networkKind: NetworkKind,
    val screenOn: Boolean,
    val proxyConns: Int,
    val now: LocalDateTime = LocalDateTime.now(),
    val forceSweep: Boolean = false,
    val livenessOnly: Boolean = false
)

data class PatrolOutcome(
    val eventType: String,
    val message: String,
    val skipped: Boolean = false
)

class PatrolEngine(
    private val gateway: MihomoGateway,
    private val storage: PatrolStorage,
    private val onLog: (String) -> Unit = {},
    private val onRunningChanged: (Boolean) -> Unit = {}
) {
    private val mutex = Mutex()

    fun isRunning(): Boolean = mutex.isLocked

    suspend fun runManual(
        kind: ManualPatrolKind,
        settings: AppSettings,
        now: LocalDateTime = LocalDateTime.now()
    ): PatrolOutcome {
        if (!mutex.tryLock()) {
            return PatrolOutcome("skip", "测试已在运行中，请稍候", skipped = true)
        }
        onRunningChanged(true)
        var runBytes = 0L
        try {
            val proxies = gateway.getProxies()
            val nodes = filterNodes(proxies, settings.nodeFilter)
            if (nodes.isEmpty()) {
                return PatrolOutcome("skip", "未找到可用节点", skipped = true)
            }
            val curGroup = proxies["PROXY"]?.now.orEmpty()
            val effective = if (curGroup == "AUTO") proxies["AUTO"]?.now.orEmpty() else curGroup
            val pinned = curGroup.isNotEmpty() && curGroup != "AUTO"

            if (kind == ManualPatrolKind.DELAY) {
                val delays = gateway.testGroupDelay("PROXY", 4000)
                if (delays == null) {
                    recordEvent(now, "manual_delay", "手动延迟测试失败", 0.0, manual = true)
                    return PatrolOutcome("manual_delay", "延迟测试失败")
                }
                val nodeSet = nodes.toSet()
                val alive = delays.filterKeys { it in nodeSet }
                val best = alive.minByOrNull { it.value }
                val msg = if (best != null) {
                    "延迟测试：${alive.size}/${nodes.size} 节点存活，最快 ${shortNodeName(best.key)} (${best.value}ms)"
                } else {
                    "延迟测试：0/${nodes.size} 节点存活"
                }
                onLog(msg)
                recordEvent(now, "manual_delay", msg, 0.0, manual = true)
                return PatrolOutcome("manual_delay", msg)
            }

            // Manual full throughput sweep (does not count toward daily quota)
            onLog("手动下载实测：开始全量扫描 ${nodes.size} 个节点")
            val (res, bytes) = sweepAllNodes(nodes, SWEEP_BYTES_WIFI)
            runBytes += bytes
            val costMb = round2(runBytes / 1e6)
            val sweepShort = res.mapKeys { shortNodeName(it.key) }.mapValues { round1(it.value) }
            saveLastSweep(now, sweepShort)

            val live = res.filterValues { it > 0.0 }
            if (live.isEmpty()) {
                val msg = "手动实测：所有节点不可用"
                onLog(msg)
                recordEvent(now, "manual_sweep", msg, costMb, manual = true, sweep = sweepShort)
                return PatrolOutcome("manual_sweep", msg)
            }
            val best = live.maxBy { it.value }
            val cur = live[effective] ?: 0.0
            if (settings.routingMode == RoutingMode.SWEEP &&
                pinned &&
                best.key != effective &&
                best.value >= max(cur * BETTER_RATIO, MIN_SWITCH_MBPS)
            ) {
                gateway.selectProxy("PROXY", best.key)
                val msg = "手动实测换钉 ${shortNodeName(best.key)} (${round1(best.value)}Mbps，原 ${round1(cur)}Mbps)"
                onLog(msg)
                recordEvent(now, "manual_sweep", msg, costMb, manual = true, sweep = sweepShort)
                return PatrolOutcome("manual_sweep", msg)
            }
            val msg = "手动实测完成：当前 ${shortNodeName(effective)} ${round1(cur)}Mbps，最快 ${shortNodeName(best.key)} ${round1(best.value)}Mbps"
            onLog(msg)
            recordEvent(now, "manual_sweep", msg, costMb, manual = true, sweep = sweepShort)
            return PatrolOutcome("manual_sweep", msg)
        } catch (e: Exception) {
            val msg = "手动测试异常: ${e.message}"
            onLog(msg)
            recordEvent(now, "error", msg, round2(runBytes / 1e6), manual = true)
            return PatrolOutcome("error", msg)
        } finally {
            onRunningChanged(false)
            mutex.unlock()
        }
    }

    suspend fun runAuto(ctx: PatrolContext): PatrolOutcome {
        if (!mutex.tryLock()) {
            return PatrolOutcome("skip", "已有巡检在运行，跳过", skipped = true)
        }
        onRunningChanged(true)
        var runBytes = 0L
        val now = ctx.now
        val today = now.toLocalDate()
        try {
            if (ctx.networkKind == NetworkKind.NONE) {
                return PatrolOutcome("skip", "当前无网络，跳过巡检", skipped = true)
            }

            val proxies = gateway.getProxies()
            val nodes = filterNodes(proxies, ctx.settings.nodeFilter)
            if (nodes.isEmpty()) {
                onLog("巡检：未找到节点，尝试直连刷新订阅")
                gateway.updateProvider()
                return PatrolOutcome("skip", "暂无可用节点，已触发订阅更新", skipped = true)
            }

            val curGroup = proxies["PROXY"]?.now.orEmpty()
            val effective = if (curGroup == "AUTO") proxies["AUTO"]?.now.orEmpty() else curGroup
            val pinned = curGroup.isNotEmpty() && curGroup != "AUTO"
            val mode = ctx.settings.routingMode
            val maySwitch = mode == RoutingMode.SWEEP

            // 1) Delay-only mode: zero throughput cost, free liveness only
            if (mode == RoutingMode.DELAY) {
                val alive = checkExitLiveness(effective, nodes)
                val msg = if (alive != false) {
                    "按延迟模式：出口 ${shortNodeName(effective)} 连通正常"
                } else {
                    "按延迟模式：出口异常，内核将自动切至低延迟节点"
                }
                recordEvent(now, if (alive != false) "delay_ok" else "delay_down", msg, 0.0)
                return PatrolOutcome(if (alive != false) "delay_ok" else "delay_down", msg)
            }

            // 2) Cellular zero-traffic mode (default on 4G/5G unless user explicitly enabled throughput patrol)
            val cellularSaver = ctx.networkKind == NetworkKind.CELLULAR && !ctx.settings.cellularThroughputPatrol
            if (cellularSaver || ctx.livenessOnly) {
                return runZeroTrafficLiveness(now, nodes, effective, maySwitch, cellularSaver)
            }

            // 3) Free liveness check before spending any download traffic
            val proxy204 = gateway.checkProxy204()
            val nodeAliveResult = if (proxy204) checkNodeAliveInGroup(effective, nodes) else false
            val exitDead = !proxy204 || nodeAliveResult == false

            if (exitDead) {
                onLog("出口 ${shortNodeName(effective)} 失联，立即应急全量扫描")
                return handleEmergencyFailover(now, today, ctx.settings, nodes, effective)
            }

            // 4) Quiet hours (00:00-07:59) or screen-off idle: skip throughput traffic
            if (ctx.settings.quietHoursEnabled && now.hour in QUIET_HOURS && !ctx.forceSweep) {
                val msg = "夜间静默 (${now.hour}:00)：出口 ${shortNodeName(effective)} 连通正常，跳过测速"
                recordEvent(now, "night_ok", msg, 0.0)
                return PatrolOutcome("night_ok", msg)
            }
            if (!ctx.screenOn && ctx.proxyConns == 0 && !ctx.forceSweep) {
                return PatrolOutcome("idle_ok", "息屏空闲且出口连通正常，跳过测速", skipped = true)
            }

            val scheduledSweep = ctx.forceSweep || (now.hour in SWEEP_HOURS)
            val quotaLimitBytes = (ctx.settings.dailyQuotaMb * 1_000_000L)

            if (scheduledSweep) {
                val needed = nodes.size * SWEEP_BYTES_WIFI
                if (!hasBudget(today, needed, quotaLimitBytes)) {
                    val msg = "今日实测预算已用尽（${ctx.settings.dailyQuotaMb}MB），仅维持连通检查"
                    recordEvent(now, "budget_exhausted", msg, 0.0)
                    return PatrolOutcome("budget_exhausted", msg)
                }
                onLog("定时全量实测 (${now.hour}点)")
                val (res, bytes) = sweepAllNodes(nodes, SWEEP_BYTES_WIFI)
                runBytes += bytes
                storage.addUsageBytes(today, bytes)
                val costMb = round2(runBytes / 1e6)
                val sweepShort = res.mapKeys { shortNodeName(it.key) }.mapValues { round1(it.value) }
                saveLastSweep(now, sweepShort)

                val live = res.filterValues { it > 0.0 }
                if (live.isEmpty()) {
                    return handleAllDead(now, effective, costMb, sweepShort)
                }
                val best = live.maxBy { it.value }
                val cur = live[effective] ?: 0.0
                resetStreak()
                if (maySwitch && pinned && best.key != effective &&
                    best.value >= max(cur * BETTER_RATIO, MIN_SWITCH_MBPS)
                ) {
                    gateway.selectProxy("PROXY", best.key)
                    val msg = "定时实测换钉 ${shortNodeName(best.key)} (${round1(best.value)}Mbps，原 ${round1(cur)}Mbps)"
                    onLog(msg)
                    recordEvent(now, "repin", msg, costMb, sweep = sweepShort)
                    return PatrolOutcome("repin", msg)
                }
                val etype = if (pinned) "keep_pin" else "keep_auto"
                val msg = "定时实测维持 ${shortNodeName(effective)} (${round1(cur)}Mbps)"
                onLog(msg)
                recordEvent(now, etype, msg, costMb, sweep = sweepShort)
                return PatrolOutcome(etype, msg)
            }

            // 5) Regular hourly light probe (4MB)
            if (!hasBudget(today, PROBE_BYTES_WIFI, quotaLimitBytes)) {
                val msg = "今日实测预算已用尽，出口连通正常"
                recordEvent(now, "budget_exhausted", msg, 0.0)
                return PatrolOutcome("budget_exhausted", msg)
            }
            val probe = gateway.measureProxyThroughput(PROBE_BYTES_WIFI)
            runBytes += probe.downloadedBytes
            storage.addUsageBytes(today, probe.downloadedBytes)

            if (!probe.ok) {
                onLog("出口 ${shortNodeName(effective)} 轻探测失败，触发应急扫描")
                return handleEmergencyFailover(now, today, ctx.settings, nodes, effective, runBytes)
            }

            val mbps = probe.mbps
            val state = storage.loadState()

            if (!pinned) {
                // Steady state: PROXY = AUTO
                if (mbps >= GOOD_MBPS) {
                    storage.saveState(state.copy(goodStreak = state.goodStreak + 1))
                    val msg = "AUTO 正常 (${shortNodeName(effective)} ${round1(mbps)}Mbps)"
                    onLog(msg)
                    recordEvent(now, "steady_ok", msg, round2(runBytes / 1e6))
                    return PatrolOutcome("steady_ok", msg)
                }
                // Congested under AUTO -> full sweep
                val needed = nodes.size * SWEEP_BYTES_WIFI
                if (!hasBudget(today, needed, quotaLimitBytes)) {
                    val msg = "出口仅 ${round1(mbps)}Mbps，但今日预算已用尽"
                    recordEvent(now, "budget_exhausted", msg, round2(runBytes / 1e6))
                    return PatrolOutcome("budget_exhausted", msg)
                }
                onLog("AUTO 节点 ${shortNodeName(effective)} 仅 ${round1(mbps)}Mbps，全量扫描")
                val (res, bytes) = sweepAllNodes(nodes, SWEEP_BYTES_WIFI)
                runBytes += bytes
                storage.addUsageBytes(today, bytes)
                val costMb = round2(runBytes / 1e6)
                val sweepShort = res.mapKeys { shortNodeName(it.key) }.mapValues { round1(it.value) }
                saveLastSweep(now, sweepShort)

                val live = res.filterValues { it > 0.0 }
                if (live.isEmpty()) return handleAllDead(now, effective, costMb, sweepShort)

                val best = live.maxBy { it.value }
                resetStreak()
                if (maySwitch && best.value >= max(mbps * BETTER_RATIO, MIN_SWITCH_MBPS)) {
                    gateway.selectProxy("PROXY", best.key)
                    val msg = "拥堵钉住 ${shortNodeName(best.key)} (${round1(best.value)}Mbps，原 AUTO ${round1(mbps)}Mbps)"
                    onLog(msg)
                    recordEvent(now, "congestion_pin", msg, costMb, sweep = sweepShort)
                    return PatrolOutcome("congestion_pin", msg)
                }
                val msg = "全量实测无显著更优，保持 AUTO (${round1(mbps)}Mbps)"
                onLog(msg)
                recordEvent(now, "keep_auto", msg, costMb, sweep = sweepShort)
                return PatrolOutcome("keep_auto", msg)
            }

            // Pinned state: PROXY pinned to a concrete node
            if (mbps < GOOD_MBPS) {
                val needed = nodes.size * SWEEP_BYTES_WIFI
                if (!hasBudget(today, needed, quotaLimitBytes)) {
                    val msg = "钉住节点降至 ${round1(mbps)}Mbps，今日预算已用尽"
                    recordEvent(now, "budget_exhausted", msg, round2(runBytes / 1e6))
                    return PatrolOutcome("budget_exhausted", msg)
                }
                onLog("钉住节点 ${shortNodeName(effective)} 降至 ${round1(mbps)}Mbps，全量扫描")
                val (res, bytes) = sweepAllNodes(nodes, SWEEP_BYTES_WIFI)
                runBytes += bytes
                storage.addUsageBytes(today, bytes)
                val costMb = round2(runBytes / 1e6)
                val sweepShort = res.mapKeys { shortNodeName(it.key) }.mapValues { round1(it.value) }
                saveLastSweep(now, sweepShort)

                val live = res.filterValues { it > 0.0 }
                if (live.isEmpty()) return handleAllDead(now, effective, costMb, sweepShort)

                val best = live.maxBy { it.value }
                resetStreak()
                if (maySwitch && best.key != effective && best.value >= max(mbps * BETTER_RATIO, MIN_SWITCH_MBPS)) {
                    gateway.selectProxy("PROXY", best.key)
                    val msg = "拥堵换钉 ${shortNodeName(best.key)} (${round1(best.value)}Mbps)"
                    onLog(msg)
                    recordEvent(now, "repin", msg, costMb, sweep = sweepShort)
                    return PatrolOutcome("repin", msg)
                }
                val msg = "维持现钉节点 ${shortNodeName(effective)} (${round1(mbps)}Mbps)"
                onLog(msg)
                recordEvent(now, "keep_pin", msg, costMb, sweep = sweepShort)
                return PatrolOutcome("keep_pin", msg)
            }

            // Pinned node meets GOOD_MBPS: count streak toward returning to AUTO
            val streak = state.goodStreak + 1
            if (streak < RETURN_AFTER || !maySwitch) {
                storage.saveState(state.copy(goodStreak = streak))
                val msg = if (!maySwitch) {
                    "手动模式：${shortNodeName(effective)} 正常 (${round1(mbps)}Mbps)"
                } else {
                    "钉住节点 ${shortNodeName(effective)} 正常 (${round1(mbps)}Mbps，连续达标 $streak/$RETURN_AFTER)"
                }
                onLog(msg)
                recordEvent(now, "pin_ok", msg, round2(runBytes / 1e6))
                return PatrolOutcome("pin_ok", msg)
            }

            // Re-verify whether AUTO's pick also recovered
            val needed = nodes.size * SWEEP_BYTES_WIFI
            if (!hasBudget(today, needed, quotaLimitBytes)) {
                storage.saveState(state.copy(goodStreak = streak))
                val msg = "钉住节点正常 (${round1(mbps)}Mbps)，预算不足暂不复测回归"
                recordEvent(now, "pin_ok", msg, round2(runBytes / 1e6))
                return PatrolOutcome("pin_ok", msg)
            }
            onLog("钉住节点连续 $streak 次达标，复测判断拥堵是否消退")
            val (res, bytes) = sweepAllNodes(nodes, SWEEP_BYTES_WIFI)
            runBytes += bytes
            storage.addUsageBytes(today, bytes)
            val costMb = round2(runBytes / 1e6)
            val sweepShort = res.mapKeys { shortNodeName(it.key) }.mapValues { round1(it.value) }
            saveLastSweep(now, sweepShort)

            val live = res.filterValues { it > 0.0 }
            if (live.isEmpty()) return handleAllDead(now, effective, costMb, sweepShort)

            val autoPick = gateway.getProxies()["AUTO"]?.now.orEmpty()
            val autoMbps = live[autoPick] ?: 0.0
            resetStreak()
            if (autoMbps >= GOOD_MBPS) {
                gateway.selectProxy("PROXY", "AUTO")
                val msg = "拥堵消退：AUTO (${shortNodeName(autoPick)} ${round1(autoMbps)}Mbps) 达标，已交还 AUTO"
                onLog(msg)
                recordEvent(now, "handoff", msg, costMb, sweep = sweepShort)
                return PatrolOutcome("handoff", msg)
            } else {
                val best = live.maxBy { it.value }
                val target = if (best.key != effective && best.value >= mbps * BETTER_RATIO) best.key else effective
                val targetMbps = live[target] ?: mbps
                gateway.selectProxy("PROXY", target)
                val msg = "拥堵仍在 (AUTO 仅 ${round1(autoMbps)}Mbps)，继续钉住 ${shortNodeName(target)} (${round1(targetMbps)}Mbps)"
                onLog(msg)
                recordEvent(now, "still_congested", msg, costMb, sweep = sweepShort)
                return PatrolOutcome("still_congested", msg)
            }
        } catch (e: Exception) {
            val msg = "巡检异常: ${e.message}"
            onLog(msg)
            recordEvent(now, "error", msg, round2(runBytes / 1e6))
            return PatrolOutcome("error", msg)
        } finally {
            onRunningChanged(false)
            mutex.unlock()
        }
    }

    private suspend fun runZeroTrafficLiveness(
        now: LocalDateTime,
        nodes: List<String>,
        effective: String,
        maySwitch: Boolean,
        isCellular: Boolean
    ): PatrolOutcome {
        val delays = gateway.testGroupDelay("PROXY", 4000)
        val nodeSet = nodes.toSet()
        val aliveMap = delays?.filterKeys { it in nodeSet }.orEmpty()
        if (effective in aliveMap) {
            val tag = if (isCellular) "移动网络省流" else "轻测活"
            val msg = "$tag：${shortNodeName(effective)} 存活 (${aliveMap[effective]}ms)"
            recordEvent(now, if (isCellular) "cellular_ok" else "liveness_ok", msg, 0.0)
            return PatrolOutcome(if (isCellular) "cellular_ok" else "liveness_ok", msg)
        }
        if (aliveMap.isNotEmpty()) {
            val best = aliveMap.minBy { it.value }
            if (maySwitch) {
                gateway.selectProxy("PROXY", best.key)
                val msg = "出口 ${shortNodeName(effective)} 失效，零流量应急切换至 ${shortNodeName(best.key)} (${best.value}ms)"
                onLog(msg)
                recordEvent(now, "fault_switch", msg, 0.0)
                return PatrolOutcome("fault_switch", msg)
            }
            val msg = "出口 ${shortNodeName(effective)} 失效（手动模式未自动切换）"
            recordEvent(now, "delay_down", msg, 0.0)
            return PatrolOutcome("delay_down", msg)
        }
        if (delays == null) {
            return PatrolOutcome("skip", "延迟探测无返回，暂不判死", skipped = true)
        }
        // All nodes timed out -> try direct provider refresh once
        onLog("全节点超时，尝试直连刷新订阅自愈")
        if (gateway.updateProvider()) {
            delay(2500)
            val retryDelays = gateway.testGroupDelay("PROXY", 4000)?.filterKeys { it in nodeSet }.orEmpty()
            if (retryDelays.isNotEmpty()) {
                val best = retryDelays.minBy { it.value }
                if (maySwitch) gateway.selectProxy("PROXY", best.key)
                val msg = "订阅刷新自愈成功，已切至 ${shortNodeName(best.key)} (${best.value}ms)"
                onLog(msg)
                recordEvent(now, "fault_switch", msg, 0.0)
                return PatrolOutcome("fault_switch", msg)
            }
        }
        return handleAllDead(now, effective, 0.0, emptyMap())
    }

    private suspend fun handleEmergencyFailover(
        now: LocalDateTime,
        today: LocalDate,
        settings: AppSettings,
        nodes: List<String>,
        effective: String,
        priorBytes: Long = 0L
    ): PatrolOutcome {
        val emergencyLimit = ((settings.dailyQuotaMb + EMERGENCY_EXTRA_MB) * 1_000_000L).toLong()
        val canSweep = hasBudget(today, nodes.size * SWEEP_BYTES_WIFI, emergencyLimit)
        if (!canSweep) {
            // Fall back to zero-traffic delay-based failover even if throughput budget is exhausted
            return runZeroTrafficLiveness(now, nodes, effective, maySwitch = true, isCellular = false)
        }
        val (res, bytes) = sweepAllNodes(nodes, SWEEP_BYTES_WIFI)
        storage.addUsageBytes(today, bytes)
        val costMb = round2((priorBytes + bytes) / 1e6)
        val sweepShort = res.mapKeys { shortNodeName(it.key) }.mapValues { round1(it.value) }
        saveLastSweep(now, sweepShort)

        val live = res.filterValues { it > 0.0 }
        if (live.isEmpty()) {
            // Try direct subscription refresh to recover from IP rotation
            onLog("应急扫描全节点失联，直连刷新订阅重试")
            gateway.updateProvider()
            return handleAllDead(now, effective, costMb, sweepShort)
        }
        val best = live.maxBy { it.value }
        gateway.selectProxy("PROXY", best.key)
        resetStreak()
        val msg = "故障切换 ${shortNodeName(effective)} → ${shortNodeName(best.key)} (${round1(best.value)}Mbps)"
        onLog(msg)
        recordEvent(now, "fault_switch", msg, costMb, sweep = sweepShort)
        return PatrolOutcome("fault_switch", msg)
    }

    private fun handleAllDead(
        now: LocalDateTime,
        effective: String,
        costMb: Double,
        sweepShort: Map<String, Double>
    ): PatrolOutcome {
        resetStreak()
        val msg = "所有节点不可用（原出口 ${shortNodeName(effective)}），系统将持续直连更新订阅并重试"
        onLog(msg)
        recordEvent(now, "all_dead", msg, costMb, sweep = sweepShort)
        return PatrolOutcome("all_dead", msg)
    }

    private suspend fun checkExitLiveness(effective: String, nodes: List<String>): Boolean? {
        if (!gateway.checkProxy204()) return false
        return checkNodeAliveInGroup(effective, nodes)
    }

    private suspend fun checkNodeAliveInGroup(effective: String, nodes: List<String>): Boolean? {
        if (effective.isBlank()) return false
        val delays = gateway.testGroupDelay("PROXY", 4000) ?: return null
        val nodeSet = nodes.toSet()
        val live = delays.filterKeys { it in nodeSet }
        if (effective in live) return true
        return if (live.isNotEmpty()) false else null
    }

    private suspend fun sweepAllNodes(
        nodes: List<String>,
        bytesPerNode: Long
    ): Pair<Map<String, Double>, Long> {
        val original = gateway.getProxies()["PROXY"]?.now.orEmpty()
        var totalBytes = 0L
        val results = LinkedHashMap<String, Double>(nodes.size)
        try {
            for (node in nodes) {
                if (!gateway.selectProxy("PROXY", node)) {
                    results[node] = 0.0
                    continue
                }
                val probe = gateway.measureProxyThroughput(bytesPerNode)
                totalBytes += probe.downloadedBytes
                results[node] = if (probe.ok) probe.mbps else 0.0
                onLog("  扫描 ${shortNodeName(node)}: ${round1(results[node] ?: 0.0)}Mbps")
            }
        } finally {
            if (original.isNotEmpty()) {
                gateway.selectProxy("PROXY", original)
            }
        }
        return results to totalBytes
    }

    private fun filterNodes(proxies: Map<String, ProxyEntry>, filter: String): List<String> {
        val all = proxies["PROXY"]?.all.orEmpty()
        return all.filter { name ->
            name != "AUTO" && name != "DIRECT" && name != "REJECT" &&
                (filter.isBlank() || name.contains(filter, ignoreCase = true))
        }
    }

    private fun hasBudget(today: LocalDate, neededBytes: Long, limitBytes: Long): Boolean {
        return storage.todayUsageBytes(today) + neededBytes <= limitBytes
    }

    private fun saveLastSweep(now: LocalDateTime, sweepShort: Map<String, Double>) {
        val cur = storage.loadState()
        storage.saveState(
            cur.copy(
                lastSweepAt = FilePatrolStorage.nowTs(now),
                lastSweepMbps = sweepShort
            )
        )
    }

    private fun resetStreak() {
        val cur = storage.loadState()
        if (cur.goodStreak != 0) {
            storage.saveState(cur.copy(goodStreak = 0))
        }
    }

    private fun recordEvent(
        now: LocalDateTime,
        type: String,
        summary: String,
        costMb: Double,
        manual: Boolean = false,
        sweep: Map<String, Double> = emptyMap()
    ) {
        storage.appendEvent(
            PatrolEvent(
                ts = FilePatrolStorage.nowTs(now),
                type = type,
                summary = summary,
                costMb = costMb,
                manual = manual,
                sweep = sweep
            )
        )
    }

    private fun round1(v: Double): Double = (v * 10.0).roundToInt() / 10.0
    private fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0

    companion object {
        const val PROBE_BYTES_WIFI = 4_000_000L
        const val SWEEP_BYTES_WIFI = 6_000_000L
        const val GOOD_MBPS = 15.0
        const val BETTER_RATIO = 1.3
        const val MIN_SWITCH_MBPS = 5.0
        const val RETURN_AFTER = 2
        const val EMERGENCY_EXTRA_MB = 52.0
        val QUIET_HOURS = 0..7
        val SWEEP_HOURS = setOf(8, 11, 14, 17, 20, 23)
    }
}
