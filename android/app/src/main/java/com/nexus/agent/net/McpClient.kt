package com.nexus.agent.net

import com.nexus.agent.data.AppJson
import com.nexus.agent.data.McpServer
import com.nexus.agent.data.McpTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

open class McpException(message: String) : Exception(message)

/** Kegagalan tingkat HTTP (status bukan 2xx). */
class McpHttpException(val code: Int, message: String) : McpException(message)

/** Server mengeksekusi tool lalu melaporkan `isError`. Tidak boleh diulang otomatis. */
class McpToolError(message: String) : McpException(message)

/**
 * Klien MCP (Model Context Protocol) via Streamable HTTP (JSON-RPC 2.0; respons JSON atau SSE).
 *
 * Perilaku penting:
 * - `tools/call` TIDAK diulang otomatis kecuali koneksi gagal sebelum terkirim atau sesi kedaluwarsa
 *   (agar tool dengan efek samping tidak berjalan dua kali).
 * - Timeout baca panjang (10 menit) karena analisis REA bisa lama.
 * - Pesan error menjelaskan cara menyalakan server saat koneksi ditolak.
 */
object McpClient {
    private const val PROTOCOL = "2025-03-26"
    private val sessions = ConcurrentHashMap<String, String>()
    private val initialized: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val locks = ConcurrentHashMap<String, Any>()
    private val counter = AtomicInteger(1)

    private val client: OkHttpClient = Http.client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES)
        .callTimeout(15, TimeUnit.MINUTES)
        .build()

    private fun lockFor(id: String): Any = locks.getOrPut(id) { Any() }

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
                "Server tidak menjawab di $url. Pastikan REA/bridge sedang berjalan " +
                    "(Termux/Debian: jalankan bridge, lalu cek `curl $url`-nya hidup) dan endpoint-nya benar."
            is UnknownHostException -> "Alamat server tidak dikenali: $url. Periksa penulisan host."
            is SocketTimeoutException -> "Server $url terlalu lama merespons (timeout)."
            else -> "Koneksi ke $url gagal: ${e.message ?: e.javaClass.simpleName}"
        }
        return McpException(hint)
    }

    private fun rpc(server: McpServer, method: String, params: JsonObject?, notify: Boolean = false): JsonElement? {
        val id = counter.getAndIncrement()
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

        return client.newCall(builder.build()).execute().use { resp ->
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
            if (notify) return null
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
            val msg = message ?: throw McpException("Tidak ada respons untuk '$method'")
            (msg["error"] as? JsonObject)?.let { err ->
                throw McpException(str(err["message"]).ifBlank { "Error JSON-RPC" })
            }
            msg["result"]
        }
    }

    private fun ensureInit(server: McpServer) {
        if (initialized.contains(server.id)) return
        synchronized(lockFor(server.id)) {
            if (initialized.contains(server.id)) return
            rpc(
                server, "initialize",
                buildJsonObject {
                    put("protocolVersion", PROTOCOL)
                    put("capabilities", buildJsonObject { })
                    put("clientInfo", buildJsonObject {
                        put("name", "nexus-agent")
                        put("version", "2.0.0")
                    })
                },
            )
            runCatching { rpc(server, "notifications/initialized", null, notify = true) }
            initialized.add(server.id)
        }
    }

    /**
     * Jalankan [block] setelah handshake. Bila gagal, ulang sekali dengan sesi baru.
     * Untuk panggilan yang tidak idempotent ([idempotent] = false) pengulangan hanya dilakukan bila
     * permintaan jelas belum dieksekusi server (koneksi ditolak / sesi tidak dikenal).
     */
    private fun <T> withRetry(server: McpServer, idempotent: Boolean, block: () -> T): T {
        try {
            ensureInit(server)
            return block()
        } catch (e: McpToolError) {
            throw e
        } catch (e: Exception) {
            val retriable = when {
                idempotent -> e is IOException || e is McpHttpException || e is McpException
                e is ConnectException -> true
                e is McpHttpException -> e.code == 404 || e.code == 400 || e.code == 410
                else -> false
            }
            if (!retriable) throw if (e is IOException) friendly(server, e) else e
            reset(server.id)
            try {
                ensureInit(server)
                return block()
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

    suspend fun callTool(server: McpServer, name: String, args: JsonObject): String = withContext(Dispatchers.IO) {
        val res = withRetry(server, false) {
            rpc(
                server, "tools/call",
                buildJsonObject {
                    put("name", name)
                    put("arguments", args)
                },
            ) as? JsonObject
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
}
