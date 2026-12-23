package com.fxinternet.android.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque

class MihomoProcessManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onLog: (String) -> Unit
) {
    val workDir: File = File(context.filesDir, "mihomo")
    val runtimeConfigFile: File = File(workDir, "runtime.yaml")

    @Volatile
    private var process: Process? = null
    private var supervisorJob: Job? = null
    private var desiredRunning: Boolean = false

    private val logBuffer = ArrayDeque<String>(MAX_LOG_LINES)
    private val logLock = Any()

    fun recentLogs(): List<String> = synchronized(logLock) { logBuffer.toList() }

    fun appendLog(msg: String) {
        val ts = LocalTime.now().format(TIME_FMT)
        val line = "[$ts] $msg"
        synchronized(logLock) {
            if (logBuffer.size >= MAX_LOG_LINES) logBuffer.removeFirst()
            logBuffer.addLast(line)
        }
        onLog(line)
    }

    private fun mihomoBinary(): File =
        File(context.applicationInfo.nativeLibraryDir, "libmihomo.so")

    suspend fun ensureGeoAssets() = withContext(Dispatchers.IO) {
        workDir.mkdirs()
        File(workDir, "providers").mkdirs()
        val marker = File(workDir, ".assets_v1")
        val needed = listOf("geosite.dat", "country.mmdb")
        val missing = needed.any { !File(workDir, it).exists() || File(workDir, it).length() == 0L }
        if (!missing && marker.exists()) return@withContext

        for (name in needed) {
            val out = File(workDir, name)
            val tmp = File(workDir, "$name.tmp")
            context.assets.open(name).use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (!tmp.renameTo(out)) {
                tmp.copyTo(out, overwrite = true)
                tmp.delete()
            }
        }
        marker.writeText("ok")
        appendLog("地理规则资产就绪 (geosite.dat / country.mmdb)")
    }

    suspend fun writeAndValidateConfig(yamlContent: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            ensureGeoAssets()
            val bin = mihomoBinary()
            require(bin.exists()) { "找不到内核二进制 ${bin.absolutePath}" }

            val tmp = File(workDir, "runtime.yaml.tmp")
            tmp.writeText(yamlContent)

            val checkProc = ProcessBuilder(
                bin.absolutePath, "-t", "-d", workDir.absolutePath, "-f", tmp.absolutePath
            )
                .directory(workDir)
                .redirectErrorStream(true)
                .start()

            val output = checkProc.inputStream.bufferedReader().readText()
            val code = checkProc.waitFor()
            if (code != 0) {
                tmp.delete()
                error("mihomo 配置校验失败 (exit=$code): ${output.take(300)}")
            }
            if (!tmp.renameTo(runtimeConfigFile)) {
                tmp.copyTo(runtimeConfigFile, overwrite = true)
                tmp.delete()
            }
            appendLog("runtime.yaml 校验通过")
        }
    }

    fun startSupervised() {
        desiredRunning = true
        supervisorJob?.cancel()
        supervisorJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 1000L
            while (isActive && desiredRunning) {
                val bin = mihomoBinary()
                if (!bin.exists()) {
                    appendLog("错误：缺少 libmihomo.so")
                    break
                }
                appendLog("启动 mihomo 内核…")
                val proc = try {
                    ProcessBuilder(
                        bin.absolutePath, "-d", workDir.absolutePath, "-f", runtimeConfigFile.absolutePath
                    )
                        .directory(workDir)
                        .redirectErrorStream(true)
                        .start()
                } catch (e: Exception) {
                    appendLog("启动 mihomo 失败: ${e.message}")
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
                    continue
                }
                process = proc
                val startedAt = System.currentTimeMillis()
                try {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            if (line.isNotBlank()) {
                                appendLog("mihomo: ${line.take(240)}")
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                val exitCode = runCatching { proc.waitFor() }.getOrDefault(-1)
                process = null
                if (!desiredRunning) {
                    appendLog("mihomo 已停止")
                    break
                }
                val aliveDuration = System.currentTimeMillis() - startedAt
                if (aliveDuration > 30_000L) backoffMs = 1000L
                appendLog("mihomo 异常退出 (code=$exitCode)，${backoffMs / 1000}s 后自动拉起")
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
            }
        }
    }

    fun stop() {
        desiredRunning = false
        supervisorJob?.cancel()
        supervisorJob = null
        val p = process
        process = null
        if (p != null) {
            runCatching { p.destroy() }
            runCatching {
                if (p.isAlive) p.destroyForcibly()
            }
        }
    }

    fun isAlive(): Boolean = process?.isAlive == true

    companion object {
        private const val MAX_LOG_LINES = 180
        private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
