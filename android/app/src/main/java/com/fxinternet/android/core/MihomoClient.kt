package com.fxinternet.android.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ProxyEntry(
    val name: String,
    val type: String,
    val now: String = "",
    val all: List<String> = emptyList(),
    val alive: Boolean = true,
    val lastDelayMs: Int? = null,
    val lastCheckTime: String? = null
)

data class ConnectionsSummary(
    val proxyConns: Int,
    val downloadTotal: Long,
    val uploadTotal: Long
)

data class SpeedProbeResult(
    val ok: Boolean,
    val mbps: Double,
    val downloadedBytes: Long
)

interface MihomoGateway {
    suspend fun getVersion(): String?
    suspend fun getProxies(): Map<String, ProxyEntry>
    suspend fun getConnections(): ConnectionsSummary?
    suspend fun closeAllConnections(): Boolean
    suspend fun selectProxy(group: String, nodeName: String): Boolean
    suspend fun testGroupDelay(group: String = "PROXY", timeoutMs: Int = 4000): Map<String, Int>?
    suspend fun updateProvider(providerName: String = MihomoConfigBuilder.PROVIDER_NAME): Boolean
    suspend fun checkDirect204(): Boolean
    suspend fun checkProxy204(): Boolean
    suspend fun measureProxyThroughput(bytes: Long, timeoutSec: Int = 14): SpeedProbeResult
}

class OkHttpMihomoClient(
    private val controllerHost: String = "127.0.0.1",
    private val controllerPort: Int = MihomoConfigBuilder.CONTROLLER_PORT,
    private val mixedPort: Int = MihomoConfigBuilder.MIXED_PORT,
    private val secretProvider: () -> String
) : MihomoGateway {

    private val directClient: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val proxyClient: OkHttpClient = OkHttpClient.Builder()
        .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", mixedPort)))
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val baseUrl: String get() = "http://$controllerHost:$controllerPort"

    private fun authReq(path: String): Request.Builder {
        val builder = Request.Builder().url("$baseUrl$path")
        val sec = secretProvider()
        if (sec.isNotEmpty()) {
            builder.header("Authorization", "Bearer $sec")
        }
        return builder
    }

    override suspend fun getVersion(): String? = withContext(Dispatchers.IO) {
        runCatching {
            directClient.newCall(authReq("/version").get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string() ?: return@runCatching null
                JSONObject(body).optString("version", "").ifEmpty { null }
            }
        }.getOrNull()
    }

    override suspend fun getProxies(): Map<String, ProxyEntry> = withContext(Dispatchers.IO) {
        runCatching {
            directClient.newCall(authReq("/proxies").get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyMap()
                val body = resp.body?.string() ?: return@runCatching emptyMap()
                val proxiesObj = JSONObject(body).optJSONObject("proxies") ?: return@runCatching emptyMap()
                buildMap {
                    val keys = proxiesObj.keys()
                    while (keys.hasNext()) {
                        val name = keys.next()
                        val item = proxiesObj.optJSONObject(name) ?: continue
                        val allArr = item.optJSONArray("all")
                        val allList = buildList {
                            if (allArr != null) {
                                for (i in 0 until allArr.length()) {
                                    add(allArr.optString(i))
                                }
                            }
                        }
                        val hist = item.optJSONArray("history")
                        var delayMs: Int? = null
                        var checkTime: String? = null
                        if (hist != null && hist.length() > 0) {
                            val last = hist.optJSONObject(hist.length() - 1)
                            if (last != null) {
                                val d = last.optInt("delay", 0)
                                delayMs = if (d > 0) d else null
                                checkTime = last.optString("time", "").ifEmpty { null }
                            }
                        }
                        put(
                            name,
                            ProxyEntry(
                                name = name,
                                type = item.optString("type", ""),
                                now = item.optString("now", ""),
                                all = allList,
                                alive = item.optBoolean("alive", delayMs != null),
                                lastDelayMs = delayMs,
                                lastCheckTime = checkTime
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    override suspend fun getConnections(): ConnectionsSummary? = withContext(Dispatchers.IO) {
        runCatching {
            directClient.newCall(authReq("/connections").get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string() ?: return@runCatching null
                val obj = JSONObject(body)
                val conns = obj.optJSONArray("connections")
                var proxyCount = 0
                if (conns != null) {
                    for (i in 0 until conns.length()) {
                        val c = conns.optJSONObject(i) ?: continue
                        val chains = c.optJSONArray("chains")
                        if (chains != null && chains.length() > 0) {
                            val lastChain = chains.optString(chains.length() - 1)
                            if (lastChain != "DIRECT") proxyCount++
                        }
                    }
                }
                ConnectionsSummary(
                    proxyConns = proxyCount,
                    downloadTotal = obj.optLong("downloadTotal", 0L),
                    uploadTotal = obj.optLong("uploadTotal", 0L)
                )
            }
        }.getOrNull()
    }

    override suspend fun closeAllConnections(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            directClient.newCall(authReq("/connections").delete().build()).execute().use { resp ->
                resp.isSuccessful || resp.code == 204
            }
        }.getOrDefault(false)
    }

    override suspend fun selectProxy(group: String, nodeName: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val encodedGroup = URLEncoder.encode(group, "UTF-8").replace("+", "%20")
            val payload = JSONObject().put("name", nodeName).toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            directClient.newCall(authReq("/proxies/$encodedGroup").put(payload).build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 204) return@runCatching false
            }
            val verify = getProxies()[group]?.now
            verify == nodeName
        }.getOrDefault(false)
    }

    override suspend fun testGroupDelay(group: String, timeoutMs: Int): Map<String, Int>? =
        withContext(Dispatchers.IO) {
            runCatching<Map<String, Int>?> {
                val encodedGroup = URLEncoder.encode(group, "UTF-8").replace("+", "%20")
                val encodedUrl = URLEncoder.encode("https://www.gstatic.com/generate_204", "UTF-8")
                val client = directClient.newBuilder()
                    .readTimeout((timeoutMs + 6000).toLong(), TimeUnit.MILLISECONDS)
                    .build()
                val req = authReq("/group/$encodedGroup/delay?url=$encodedUrl&timeout=$timeoutMs")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val body = resp.body?.string() ?: return@runCatching null
                    val obj = JSONObject(body)
                    buildMap<String, Int> {
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = obj.optInt(k, -1)
                            if (v > 0) put(k, v)
                        }
                    }
                }
            }.getOrNull()
        }

    override suspend fun updateProvider(providerName: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val emptyBody = ByteArray(0).toRequestBody(null)
            val client = directClient.newBuilder()
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            client.newCall(authReq("/providers/proxies/$providerName").put(emptyBody).build()).execute().use { resp ->
                resp.isSuccessful || resp.code == 204
            }
        }.getOrDefault(false)
    }

    override suspend fun checkDirect204(): Boolean = withContext(Dispatchers.IO) {
        for (url in DIRECT_PROBES) {
            val ok = runCatching {
                val req = Request.Builder().url(url).get().build()
                directClient.newCall(req).execute().use { resp -> resp.code == 204 }
            }.getOrDefault(false)
            if (ok) return@withContext true
        }
        false
    }

    override suspend fun checkProxy204(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val client = proxyClient.newBuilder()
                .callTimeout(8, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url("https://www.gstatic.com/generate_204").get().build()
            client.newCall(req).execute().use { resp -> resp.code == 204 }
        }.getOrDefault(false)
    }

    override suspend fun measureProxyThroughput(bytes: Long, timeoutSec: Int): SpeedProbeResult =
        withContext(Dispatchers.IO) {
            var downloaded = 0L
            val startNs = System.nanoTime()
            try {
                val client = proxyClient.newBuilder()
                    .callTimeout(timeoutSec.toLong(), TimeUnit.SECONDS)
                    .readTimeout(timeoutSec.toLong(), TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder()
                    .url("https://speed.cloudflare.com/__down?bytes=$bytes")
                    .header("Cache-Control", "no-store")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code != 200) {
                        return@withContext SpeedProbeResult(false, 0.0, 0L)
                    }
                    val stream = resp.body?.byteStream()
                        ?: return@withContext SpeedProbeResult(false, 0.0, 0L)
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        downloaded += n
                    }
                }
                val elapsedSec = (System.nanoTime() - startNs) / 1_000_000_000.0
                if (downloaded < bytes || elapsedSec <= 0.0) {
                    return@withContext SpeedProbeResult(false, 0.0, downloaded)
                }
                val mbps = (downloaded * 8.0) / elapsedSec / 1_000_000.0
                SpeedProbeResult(true, mbps, downloaded)
            } catch (_: Exception) {
                SpeedProbeResult(false, 0.0, downloaded)
            }
        }

    companion object {
        private val DIRECT_PROBES = listOf(
            "http://connect.rom.miui.com/generate_204",
            "http://223.5.5.5/generate_204"
        )
    }
}
