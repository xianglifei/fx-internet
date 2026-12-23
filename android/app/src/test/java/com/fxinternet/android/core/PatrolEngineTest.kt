package com.fxinternet.android.core

import com.fxinternet.android.data.AppSettings
import com.fxinternet.android.data.NetworkKind
import com.fxinternet.android.data.PatrolEvent
import com.fxinternet.android.data.PatrolPersistentState
import com.fxinternet.android.data.PatrolStorage
import com.fxinternet.android.data.RoutingMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

private class FakePatrolStorage : PatrolStorage {
    var state = PatrolPersistentState()
    val usageByDate = mutableMapOf<LocalDate, Long>()
    val events = mutableListOf<PatrolEvent>()

    override fun loadState(): PatrolPersistentState = state
    override fun saveState(state: PatrolPersistentState) {
        this.state = state
    }

    override fun todayUsageBytes(today: LocalDate): Long = usageByDate[today] ?: 0L
    override fun addUsageBytes(today: LocalDate, deltaBytes: Long) {
        usageByDate[today] = (usageByDate[today] ?: 0L) + deltaBytes
    }

    override fun appendEvent(event: PatrolEvent) {
        events.add(event)
    }

    override fun recentEvents(limit: Int): List<PatrolEvent> = events.takeLast(limit)
}

private class FakeGateway(
    val nodes: List<String>,
    var proxyNow: String = "AUTO",
    var autoNow: String = nodes.first(),
    val speedsMbps: MutableMap<String, Double> = mutableMapOf(),
    val delaysMs: MutableMap<String, Int> = mutableMapOf(),
    var proxy204Ok: Boolean = true
) : MihomoGateway {
    var providerUpdated = false

    override suspend fun getVersion(): String = "v1.19.35"

    override suspend fun getProxies(): Map<String, ProxyEntry> = buildMap {
        put("PROXY", ProxyEntry("PROXY", "Selector", now = proxyNow, all = listOf("AUTO") + nodes))
        put("AUTO", ProxyEntry("AUTO", "URLTest", now = autoNow, all = nodes))
        for (n in nodes) {
            val d = delaysMs[n]
            put(n, ProxyEntry(n, "Shadowsocks", alive = d != null, lastDelayMs = d))
        }
    }

    override suspend fun getConnections(): ConnectionsSummary = ConnectionsSummary(1, 0, 0)
    override suspend fun closeAllConnections(): Boolean = true

    override suspend fun selectProxy(group: String, nodeName: String): Boolean {
        if (group == "PROXY") proxyNow = nodeName
        return true
    }

    override suspend fun testGroupDelay(group: String, timeoutMs: Int): Map<String, Int> =
        delaysMs.toMap()

    override suspend fun updateProvider(providerName: String): Boolean {
        providerUpdated = true
        return true
    }

    override suspend fun checkDirect204(): Boolean = true
    override suspend fun checkProxy204(): Boolean = proxy204Ok

    override suspend fun measureProxyThroughput(bytes: Long, timeoutSec: Int): SpeedProbeResult {
        val effective = if (proxyNow == "AUTO") autoNow else proxyNow
        val sp = speedsMbps[effective] ?: 0.0
        return if (sp > 0.0) SpeedProbeResult(true, sp, bytes)
        else SpeedProbeResult(false, 0.0, 0L)
    }
}

class PatrolEngineTest {

    private val daytime = LocalDateTime.of(2026, 12, 22, 15, 10)
    private val quietNight = LocalDateTime.of(2026, 12, 22, 3, 10)

    @Test
    fun `steady state stays on AUTO when throughput meets threshold`() = runTest {
        val nodes = listOf("JMS@s1", "JMS@s2")
        val gw = FakeGateway(
            nodes = nodes,
            speedsMbps = mutableMapOf("JMS@s1" to 25.0, "JMS@s2" to 30.0),
            delaysMs = mutableMapOf("JMS@s1" to 120, "JMS@s2" to 140)
        )
        val storage = FakePatrolStorage()
        val engine = PatrolEngine(gw, storage)

        val outcome = engine.runAuto(
            PatrolContext(
                settings = AppSettings(routingMode = RoutingMode.SWEEP),
                networkKind = NetworkKind.WIFI,
                screenOn = true,
                proxyConns = 1,
                now = daytime
            )
        )

        assertEquals("steady_ok", outcome.eventType)
        assertEquals("AUTO", gw.proxyNow)
        assertEquals(PatrolEngine.PROBE_BYTES_WIFI, storage.todayUsageBytes(daytime.toLocalDate()))
    }

    @Test
    fun `congestion triggers sweep and pins fastest node when 1_3x better`() = runTest {
        val nodes = listOf("JMS@s1", "JMS@s2")
        val gw = FakeGateway(
            nodes = nodes,
            speedsMbps = mutableMapOf("JMS@s1" to 6.0, "JMS@s2" to 28.0),
            delaysMs = mutableMapOf("JMS@s1" to 120, "JMS@s2" to 140)
        )
        val storage = FakePatrolStorage()
        val engine = PatrolEngine(gw, storage)

        val outcome = engine.runAuto(
            PatrolContext(
                settings = AppSettings(routingMode = RoutingMode.SWEEP),
                networkKind = NetworkKind.WIFI,
                screenOn = true,
                proxyConns = 1,
                now = daytime
            )
        )

        assertEquals("congestion_pin", outcome.eventType)
        assertEquals("JMS@s2", gw.proxyNow)
    }

    @Test
    fun `pinned node returns to AUTO after RETURN_AFTER consecutive good checks when AUTO recovered`() = runTest {
        val nodes = listOf("JMS@s1", "JMS@s2")
        val gw = FakeGateway(
            nodes = nodes,
            proxyNow = "JMS@s2",
            autoNow = "JMS@s1",
            speedsMbps = mutableMapOf("JMS@s1" to 22.0, "JMS@s2" to 26.0),
            delaysMs = mutableMapOf("JMS@s1" to 110, "JMS@s2" to 150)
        )
        val storage = FakePatrolStorage()
        val engine = PatrolEngine(gw, storage)

        // First good check: streak 1/2 -> stays pinned
        val first = engine.runAuto(
            PatrolContext(
                settings = AppSettings(routingMode = RoutingMode.SWEEP),
                networkKind = NetworkKind.WIFI,
                screenOn = true,
                proxyConns = 1,
                now = daytime
            )
        )
        assertEquals("pin_ok", first.eventType)
        assertEquals("JMS@s2", gw.proxyNow)

        // Second good check: streak 2/2 -> re-verifies AUTO -> hands off to AUTO
        val second = engine.runAuto(
            PatrolContext(
                settings = AppSettings(routingMode = RoutingMode.SWEEP),
                networkKind = NetworkKind.WIFI,
                screenOn = true,
                proxyConns = 1,
                now = daytime
            )
        )
        assertEquals("handoff", second.eventType)
        assertEquals("AUTO", gw.proxyNow)
    }

    @Test
    fun `cellular default mode uses zero traffic and switches on dead exit`() = runTest {
        val nodes = listOf("JMS@s1", "JMS@s2")
        val gw = FakeGateway(
            nodes = nodes,
            proxyNow = "JMS@s1",
            autoNow = "JMS@s1",
            delaysMs = mutableMapOf("JMS@s2" to 135) // s1 missing -> dead!
        )
        val storage = FakePatrolStorage()
        val engine = PatrolEngine(gw, storage)

        val outcome = engine.runAuto(
            PatrolContext(
                settings = AppSettings(routingMode = RoutingMode.SWEEP, cellularThroughputPatrol = false),
                networkKind = NetworkKind.CELLULAR,
                screenOn = true,
                proxyConns = 1,
                now = daytime
            )
        )

        assertEquals("fault_switch", outcome.eventType)
        assertEquals("JMS@s2", gw.proxyNow)
        assertEquals(0L, storage.todayUsageBytes(daytime.toLocalDate()))
    }

    @Test
    fun `quiet hours skips throughput download when healthy`() = runTest {
        val nodes = listOf("JMS@s1", "JMS@s2")
        val gw = FakeGateway(
            nodes = nodes,
            delaysMs = mutableMapOf("JMS@s1" to 120, "JMS@s2" to 140)
        )
        val storage = FakePatrolStorage()
        val engine = PatrolEngine(gw, storage)

        val outcome = engine.runAuto(
            PatrolContext(
                settings = AppSettings(routingMode = RoutingMode.SWEEP, quietHoursEnabled = true),
                networkKind = NetworkKind.WIFI,
                screenOn = true,
                proxyConns = 1,
                now = quietNight
            )
        )

        assertEquals("night_ok", outcome.eventType)
        assertEquals(0L, storage.todayUsageBytes(quietNight.toLocalDate()))
    }

    @Test
    fun `no network skips patrol without triggering all_dead`() = runTest {
        val nodes = listOf("JMS@s1")
        val gw = FakeGateway(nodes = nodes, proxy204Ok = false)
        val storage = FakePatrolStorage()
        val engine = PatrolEngine(gw, storage)

        val outcome = engine.runAuto(
            PatrolContext(
                settings = AppSettings(routingMode = RoutingMode.SWEEP),
                networkKind = NetworkKind.NONE,
                screenOn = true,
                proxyConns = 0,
                now = daytime
            )
        )

        assertTrue(outcome.skipped)
        assertEquals("skip", outcome.eventType)
        assertTrue(storage.events.isEmpty())
    }
}
