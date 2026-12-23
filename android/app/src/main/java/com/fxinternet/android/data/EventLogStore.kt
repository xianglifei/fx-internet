package com.fxinternet.android.data

import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class PatrolPersistentState(
    val goodStreak: Int = 0,
    val lastSweepAt: String? = null,
    val lastSweepMbps: Map<String, Double> = emptyMap()
)

interface PatrolStorage {
    fun loadState(): PatrolPersistentState
    fun saveState(state: PatrolPersistentState)
    fun todayUsageBytes(today: LocalDate): Long
    fun addUsageBytes(today: LocalDate, deltaBytes: Long)
    fun appendEvent(event: PatrolEvent)
    fun recentEvents(limit: Int = 50): List<PatrolEvent>
}

class FilePatrolStorage(private val dir: File) : PatrolStorage {
    private val stateFile = File(dir, "patrol_state.json")
    private val usageFile = File(dir, "patrol_usage.json")
    private val eventsFile = File(dir, "events.jsonl")
    private val lock = Any()

    init {
        dir.mkdirs()
    }

    override fun loadState(): PatrolPersistentState = synchronized(lock) {
        if (!stateFile.exists()) return PatrolPersistentState()
        runCatching {
            val obj = JSONObject(stateFile.readText())
            val sweepObj = obj.optJSONObject("last_sweep")
            val sweepMap = buildMap {
                if (sweepObj != null) {
                    val keys = sweepObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, sweepObj.optDouble(k, 0.0))
                    }
                }
            }
            PatrolPersistentState(
                goodStreak = obj.optInt("good_streak", 0),
                lastSweepAt = obj.optString("last_sweep_at", "").ifEmpty { null },
                lastSweepMbps = sweepMap
            )
        }.getOrDefault(PatrolPersistentState())
    }

    override fun saveState(state: PatrolPersistentState) = synchronized(lock) {
        dir.mkdirs()
        val obj = JSONObject().apply {
            put("good_streak", state.goodStreak)
            if (state.lastSweepAt != null) put("last_sweep_at", state.lastSweepAt)
            val sweepObj = JSONObject()
            state.lastSweepMbps.forEach { (k, v) -> sweepObj.put(k, v) }
            put("last_sweep", sweepObj)
        }
        atomicWrite(stateFile, obj.toString())
    }

    override fun todayUsageBytes(today: LocalDate): Long = synchronized(lock) {
        if (!usageFile.exists()) return 0L
        runCatching {
            val obj = JSONObject(usageFile.readText())
            if (obj.optString("date") == today.toString()) obj.optLong("bytes", 0L) else 0L
        }.getOrDefault(0L)
    }

    override fun addUsageBytes(today: LocalDate, deltaBytes: Long) = synchronized(lock) {
        if (deltaBytes <= 0L) return
        val cur = todayUsageBytes(today)
        val obj = JSONObject().apply {
            put("date", today.toString())
            put("bytes", cur + deltaBytes)
        }
        atomicWrite(usageFile, obj.toString())
    }

    override fun appendEvent(event: PatrolEvent) = synchronized(lock) {
        dir.mkdirs()
        val obj = JSONObject().apply {
            put("ts", event.ts)
            put("type", event.type)
            put("summary", event.summary)
            put("cost_mb", event.costMb)
            put("manual", event.manual)
            if (event.sweep.isNotEmpty()) {
                val sw = JSONObject()
                event.sweep.forEach { (k, v) -> sw.put(k, v) }
                put("sweep", sw)
            }
        }
        eventsFile.appendText(obj.toString() + "\n")
        if (eventsFile.length() > MAX_EVENTS_BYTES) {
            val lines = eventsFile.readLines().filter { it.isNotBlank() }.takeLast(KEEP_EVENT_LINES)
            atomicWrite(eventsFile, lines.joinToString("\n") + "\n")
        }
    }

    override fun recentEvents(limit: Int): List<PatrolEvent> = synchronized(lock) {
        if (!eventsFile.exists()) return emptyList()
        runCatching {
            eventsFile.readLines()
                .asSequence()
                .filter { it.isNotBlank() }
                .toList()
                .takeLast(limit)
                .mapNotNull { parseEventLine(it) }
        }.getOrDefault(emptyList())
    }

    private fun parseEventLine(line: String): PatrolEvent? = runCatching {
        val obj = JSONObject(line)
        val swObj = obj.optJSONObject("sweep")
        val sweepMap = buildMap {
            if (swObj != null) {
                val keys = swObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    put(k, swObj.optDouble(k, 0.0))
                }
            }
        }
        PatrolEvent(
            ts = obj.optString("ts", ""),
            type = obj.optString("type", "unknown"),
            summary = obj.optString("summary", ""),
            costMb = obj.optDouble("cost_mb", 0.0),
            manual = obj.optBoolean("manual", false),
            sweep = sweepMap
        )
    }.getOrNull()

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }

    companion object {
        private const val MAX_EVENTS_BYTES = 262_144L
        private const val KEEP_EVENT_LINES = 500
        val TS_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

        fun nowTs(now: LocalDateTime = LocalDateTime.now()): String = now.format(TS_FORMAT)
    }
}
