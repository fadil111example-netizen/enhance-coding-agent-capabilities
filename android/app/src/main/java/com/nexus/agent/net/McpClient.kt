package com.nexus.agent.net

import com.nexus.agent.data.AppJson
import com.nexus.agent.data.DEFAULT_MCP_TIMEOUT_SEC
import com.nexus.agent.data.MIN_MCP_TIMEOUT_SEC
import com.nexus.agent.data.McpServer
import com.nexus.agent.data.McpTool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

open class McpException(message: String) : Exception(message)

/** Kegagalan tingkat HTTP (status bukan 2xx). */
class McpHttpException(val code: Int, message: String) : McpException(message)

/** Server mengeksekusi tool lalu melaporkan `isError`. Tidak boleh diulang otomatis. */
class McpToolError(message: String) : McpException(message)

/** Satu pemeriksaan dari endpoint `/doctor` Nexus Bridge. status = ok | warn | error. */
data class DoctorCheck(val id: String, val label: String, val status: String, val detail: String)

/** Hasil `/doctor`: status Bridge, Node, REA, Java, Ghidra, dan decompiler native. */
data class BridgeDoctor(
    val version: String,
    val checks: List<DoctorCheck>,
    val fix: List<String>,
    val fetchedAt: Long = System.currentTimeMillis(),
) {
    fun check(id: String): DoctorCheck? = checks.firstOrNull { it.id == id }
}

/**
 * Klien MCP (Model Context Protocol) via Streamable HTTP (JSON-RPC 2.0; respons JSON atau SSE).
 *
 * Perilaku penting:
 * - `tools/call` memakai timeout connect/read/write yang panjang (minimal 5 menit, diatur di Pengaturan) karena
 *   dekompilasi APK / .so lewat REA + Ghidra bisa 1–4 menit. Bridge mengirim ping SSE tiap 15 dtk sehingga
 *   koneksi tidak pernah dianggap idle.
 * - Pemanggilan benar-benar dibatalkan (Call.cancel + notifications/cancelled ke server) saat korutin dibatalkan
 *   atau timeout, jadi tidak ada thread/koneksi yang menggantung.
 * - `tools/call` TIDAK diulang otomatis kecuali koneksi gagal sebelum terkirim atau sesi kedaluwarsa
 *   (agar tool dengan efek samping tidak berjalan dua kali).
 */
object McpClient {
    private const val PROTOCOL = "2025-03-26"
    private val sessions = ConcurrentHashMap<String, String>()
    private val initialized: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val counter = AtomicInteger(1)

    @Volatile
    private var toolTimeoutValue: Long = DEFAULT_MCP_TIMEOUT_SEC * 1000L

    /** Batas waktu tool MCP saat ini (ms). */
    val toolTimeoutMs: Long get() = toolTimeoutValue

    /** Dipanggil dari pengaturan. Minimum 300 detik (5 menit). */
    fun configure(timeoutSec: Int) {
        toolTimeoutValue = timeoutSec.coerceAtLeast(MIN_MCP_TIMEOUT_SEC).toLong() * 1000L
    }

    private class Limits(val connectMs: Long, val readMs: Long, val writeMs: Long, val callMs: Long)

    /** Handshake / tools/list: cepat gagal bila server mati, tetapi cukup longgar untuk REA yang start lambat. */
    private val shortLimits = Limits(20_000, 180_000, 30_000, 360_000)

    /** tools/call: connect = read = write = batas tool (>= 5 menit). */
    private fun longLimits(): Limits {
        val t = toolTimeoutValue
        return Limits(t, t, t, t + 120_000)
    }

    /**
     * Tanpa connection pool & tanpa retry otomatis: koneksi lama ke bridge yang sudah restart tidak dipakai ulang,
     * dan POST tool tidak pernah dikirim ulang diam-diam oleh OkHttp.
     */
    private val baseClient: OkHttpClient = Http.client.newBuilder()
        .retryOnConnectionFailure(false)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .build()

    private fun clientFor(l: Limits): OkHttpClient = baseClient.newBuilder()
        .connectTimeout(l.connectMs, TimeUnit.MILLISECONDS)
        .readTimeout(l.readMs, TimeUnit.MILLISECONDS)
        .writeTimeout(l.writeMs, TimeUnit.MILLISECONDS)
        .callTimeout(l.callMs, TimeUnit.MILLISECONDS)
        .build()

    private fun lockFor(id: String): Mutex = locks.getOrPut(id) { Mutex() }

    fun reset(serverId: String) {
        sessions.remove(serverId)
        initialized.remove(serverId)
    }

    fun parseHeaders(raw: String): Map<String, String> {
        val out = linkedMapOf<String, String>()
        raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                out[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            } else {
                out["Authorization"] = if (line.startsWith("Bearer ", true)) line else "Bearer $line"
            }
        }
        return out
    }

    private fun str(e: JsonElement?): String = (e as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun friendly(server: McpServer, e: IOException): McpException {
        val url = server.url.trim()
        val hint = when (e) {
            is ConnectException ->
                "Server tidak menjawab di $url. Pastikan Nexus Bridge berjalan di Termux/Debian " +
                    "(`~/nexus-bridge/nexus-bridge.sh status`) dan endpoint-nya benar."
            is UnknownHostException -> "Alamat server tidak dikenali: $url. Periksa penulisan host."
            is SocketTimeoutException ->
                "Server $url tidak mengirim data sampai batas waktu (${toolTimeoutValue / 1000} dtk). " +
                    "Analisis mungkin masih berjalan di bridge; naikkan batas waktu MCP di Pengaturan atau persempit permintaan."
            is EOFException, is SocketException ->
                "Koneksi ke $url terputus di tengah jalan (${e.message ?: e.javaClass.simpleName}). " +
                    "Kemungkinan Termux/bridge dimatikan Android atau REA crash. Jalankan `termux-wake-lock` di Termux " +
                    "dan cek `nexus-bridge.sh status`."
            else -> if (e.message?.contains("Canceled", true) == true) {
                "Koneksi ke $url dibatalkan."
            } else {
                "Koneksi ke $url gagal: ${e.message ?: e.javaClass.simpleName}"
            }
        }
        return McpException(hint)
    }

    /** Jalankan [call] secara asinkron dan batalkan ([Call.cancel]) bila korutin dibatalkan. */
    private suspend fun <T> awaitCall(call: Call, handler: (Response) -> T): T =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result: T = try {
                        response.use { handler(it) }
                    } catch (t: Throwable) {
                        if (cont.isActive) cont.resumeWithException(t)
                        return
                    }
                    if (cont.isActive) cont.resume(result)
                }
            })
        }

    private suspend fun rpc(
        server: McpServer,
        method: String,
        params: JsonObject?,
        notify: Boolean = false,
        id: Int = counter.getAndIncrement(),
        limits: Limits = shortLimits,
    ): JsonElement? {
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            if (!notify) put("id", id)
            put("method", method)
            if (params != null) put("params", params)
        }
        val builder = Request.Builder()
            .url(server.url.trim())
            .header("Accept", "application/json, text/event-stream")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
        parseHeaders(server.headers).forEach { (k, v) -> builder.header(k, v) }
        sessions[server.id]?.let { builder.header("Mcp-Session-Id", it) }
        if (method != "initialize") builder.header("MCP-Protocol-Version", PROTOCOL)

        val call = clientFor(limits).newCall(builder.build())
        return awaitCall(call) { resp ->
            resp.header("Mcp-Session-Id")?.let { sessions[server.id] = it }
            if (!resp.isSuccessful) {
                val text = resp.body?.string().orEmpty()
                if (resp.code == 404 || resp.code == 400) reset(server.id)
                val hint = when {
                    server.url.trimEnd('/').endsWith("/sse") ->
                        " (endpoint /sse = transport SSE lama; gunakan endpoint Streamable HTTP, mis. /mcp)"
                    resp.code == 401 || resp.code == 403 -> " (ditolak: periksa token/header Authorization di pengaturan MCP)"
                    else -> ""
                }
                throw McpHttpException(resp.code, "HTTP ${resp.code}: ${text.take(300)}$hint")
            }
            if (notify) return@awaitCall null
            val ct = resp.header("Content-Type").orEmpty()
            val source = resp.body?.source() ?: throw McpException("Respons kosong")
            var message: JsonObject? = null
            if (ct.contains("event-stream")) {
                val data = StringBuilder()
                fun flush(): Boolean {
                    if (data.isEmpty()) return false
                    val obj = runCatching { AppJson.parseToJsonElement(data.toString()) as? JsonObject }.getOrNull()
                    data.setLength(0)
                    if (obj != null && str(obj["id"]) == id.toString() && (obj.containsKey("result") || obj.containsKey("error"))) {
                        message = obj
                        return true
                    }
                    return false
                }
                // Baris komentar SSE (": ping") dari bridge hanya menjaga koneksi hidup dan diabaikan di sini.
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (line.isEmpty()) {
                        if (flush()) break
                        continue
                    }
                    if (line.startsWith("data:")) {
                        if (data.isNotEmpty()) data.append('\n')
                        data.append(line.removePrefix("data:").trimStart())
                    }
                }
                if (message == null) flush()
            } else {
                val text = source.readUtf8()
                message = runCatching { AppJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
                    ?: throw McpException("Respons bukan JSON-RPC: ${text.take(160)}")
            }
            val msg = message ?: throw McpException("Tidak ada respons untuk '$method' (koneksi ditutup server sebelum selesai)")
            (msg["error"] as? JsonObject)?.let { err ->
                throw McpException(str(err["message"]).ifBlank { "Error JSON-RPC" })
            }
            msg["result"]
        }
    }

    private suspend fun ensureInit(server: McpServer) {
        if (initialized.contains(server.id)) return
        lockFor(server.id).withLock {
            if (initialized.contains(server.id)) return
            rpc(
                server, "initialize",
                buildJsonObject {
                    put("protocolVersion", PROTOCOL)
                    put("capabilities", buildJsonObject { })
                    put("clientInfo", buildJsonObject {
                        put("name", "nexus-agent")
                        put("version", "2.1.0")
                    })
                },
            )
            try {
                rpc(server, "notifications/initialized", null, notify = true)
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
                // notifikasi opsional
            }
            initialized.add(server.id)
        }
    }

    /**
     * Jalankan [block] setelah handshake. Bila gagal, ulang sekali dengan sesi baru.
     * Untuk panggilan yang tidak idempotent ([idempotent] = false) pengulangan hanya dilakukan bila
     * permintaan jelas belum dieksekusi server (koneksi ditolak / sesi tidak dikenal).
     */
    private suspend fun <T> withRetry(server: McpServer, idempotent: Boolean, block: suspend () -> T): T {
        try {
            ensureInit(server)
            return block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: McpToolError) {
            throw e
        } catch (e: Exception) {
            val retriable = when {
                idempotent -> e is IOException || e is McpException
                e is ConnectException -> true
                e is McpHttpException -> e.code == 404 || e.code == 400 || e.code == 410
                else -> false
            }
            if (!retriable) throw if (e is IOException) friendly(server, e) else e
            reset(server.id)
            try {
                ensureInit(server)
                return block()
            } catch (e2: CancellationException) {
                throw e2
            } catch (e2: IOException) {
                throw friendly(server, e2)
            }
        }
    }

    suspend fun listTools(server: McpServer): List<McpTool> = withContext(Dispatchers.IO) {
        reset(server.id)
        val tools = mutableListOf<McpTool>()
        withRetry(server, true) {
            tools.clear()
            var cursor: String? = null
            var pages = 0
            do {
                val params = if (cursor != null) buildJsonObject { put("cursor", cursor) } else null
                val res = rpc(server, "tools/list", params) as? JsonObject
                (res?.get("tools") as? JsonArray)?.forEach { el ->
                    val o = el as? JsonObject ?: return@forEach
                    val name = str(o["name"])
                    if (name.isBlank()) return@forEach
                    val readOnly = ((o["annotations"] as? JsonObject)?.get("readOnlyHint") as? JsonPrimitive)?.booleanOrNull ?: false
                    tools += McpTool(
                        name = name,
                        description = str(o["description"]).ifBlank { str(o["title"]) },
                        schema = (o["inputSchema"] as? JsonObject)?.toString() ?: "{}",
                        readOnly = readOnly,
                    )
                }
                cursor = str(res?.get("nextCursor")).ifBlank { null }
                pages++
            } while (cursor != null && pages < 20)
        }
        tools
    }

    /** Beri tahu server bahwa permintaan [requestId] dibatalkan agar bridge/REA berhenti bekerja. */
    private suspend fun sendCancelled(server: McpServer, requestId: Int) {
        try {
            withTimeout(4_000) {
                rpc(
                    server, "notifications/cancelled",
                    buildJsonObject {
                        put("requestId", requestId)
                        put("reason", "Nexus Agent: dibatalkan atau melewati batas waktu")
                    },
                    notify = true,
                )
            }
        } catch (ignored: Exception) {
            // best effort
        }
    }

    suspend fun callTool(server: McpServer, name: String, args: JsonObject): String = withContext(Dispatchers.IO) {
        var lastId = 0
        val res = try {
            withRetry(server, false) {
                lastId = counter.getAndIncrement()
                rpc(
                    server, "tools/call",
                    buildJsonObject {
                        put("name", name)
                        put("arguments", args)
                    },
                    id = lastId,
                    limits = longLimits(),
                ) as? JsonObject
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) { if (lastId != 0) sendCancelled(server, lastId) }
            throw e
        }
        val isError = ((res?.get("isError")) as? JsonPrimitive)?.booleanOrNull ?: false
        val parts = (res?.get("content") as? JsonArray)?.map { el ->
            val o = el as? JsonObject
            when (str(o?.get("type"))) {
                "text" -> str(o?.get("text"))
                "image" -> "[gambar ${str(o?.get("mimeType"))}]"
                "resource" -> {
                    val r = o?.get("resource") as? JsonObject
                    str(r?.get("text")).ifBlank { "[resource ${str(r?.get("uri"))}]" }
                }
                "resource_link" -> "[tautan ${str(o?.get("uri"))}]"
                else -> o?.toString().orEmpty()
            }
        }.orEmpty()
        val text = parts.joinToString("\n").ifBlank {
            val sc = res?.get("structuredContent")
            if (sc != null && sc !is JsonNull) sc.toString() else "(tanpa output)"
        }
        if (isError) throw McpToolError(text)
        text
    }

    /** Ambil status kesehatan (Bridge, Node, REA, Java, Ghidra) dari endpoint `/doctor` bridge. */
    suspend fun fetchDoctor(server: McpServer): BridgeDoctor = withContext(Dispatchers.IO) {
        val u = server.url.trim().toHttpUrlOrNull() ?: throw McpException("URL server tidak valid: ${server.url}")
        val url = u.newBuilder().encodedPath("/doctor").query(null).build()
        val b = Request.Builder().url(url).header("Accept", "application/json")
        parseHeaders(server.headers).forEach { (k, v) -> b.header(k, v) }
        val call = clientFor(Limits(10_000, 90_000, 10_000, 120_000)).newCall(b.build())
        val text = try {
            awaitCall(call) { resp ->
                if (!resp.isSuccessful) {
                    throw McpHttpException(resp.code, "HTTP ${resp.code} dari /doctor — bridge lama? Jalankan ulang install.sh di Debian.")
                }
                resp.body?.string().orEmpty()
            }
        } catch (e: IOException) {
            throw friendly(server, e)
        }
        val o = runCatching { AppJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw McpException("Respons /doctor bukan JSON")
        val checks = (o["checks"] as? JsonArray).orEmpty().mapNotNull { el ->
            val c = el as? JsonObject ?: return@mapNotNull null
            DoctorCheck(
                id = str(c["id"]),
                label = str(c["label"]).ifBlank { str(c["id"]) },
                status = str(c["status"]).ifBlank { "error" },
                detail = str(c["detail"]),
            )
        }
        val fix = (o["fix"] as? JsonArray)?.map { str(it) }.orEmpty()
        BridgeDoctor(version = str(o["version"]), checks = checks, fix = fix)
    }
}
