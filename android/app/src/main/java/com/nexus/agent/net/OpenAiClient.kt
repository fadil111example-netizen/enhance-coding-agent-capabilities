package com.nexus.agent.net

import com.nexus.agent.data.AppJson
import com.nexus.agent.data.ChatMessage
import com.nexus.agent.data.Provider
import com.nexus.agent.data.ToolCall
import com.nexus.agent.data.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.ConnectException
import java.net.SocketException
import javax.net.ssl.SSLException
import java.util.concurrent.TimeUnit

object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.MINUTES)
        .writeTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
}

open class ApiException(
    val code: Int,
    message: String,
    val switchable: Boolean = false,
    /** Kode penyebab yang dipakai UI untuk menampilkan saran & tombol coba lagi. */
    val causeCode: String = "",
) : Exception(message)

/** Limit kuota / rate limit / saldo habis -> memicu auto-switch provider. */
class LimitException(code: Int, message: String) : ApiException(code, message, true, "limit")

data class ToolSpec(val name: String, val description: String, val schema: JsonObject)

data class StreamResult(val content: String, val reasoning: String, val toolCalls: List<ToolCall>)

/** Lampiran gambar yang siap dikirim sebagai input vision (base64 tanpa prefix data:). */
data class ImageInput(val mime: String, val base64: String)

private fun JsonElement?.str(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

object OpenAiClient {

    /**
     * Siapkan lampiran dari riwayat: gambar -> input vision (maks 4 gambar terakhir,
     * 4 MB per gambar), file teks -> teks tempelan (maks 3 file, 40.000 karakter).
     */
    fun collectAttachments(history: List<ChatMessage>): Pair<Map<String, List<ImageInput>>, Map<String, String>> {
        val images = linkedMapOf<String, MutableList<ImageInput>>()
        val docs = linkedMapOf<String, String>()
        var totalDocChars = 0
        for (m in history) {
            if (m.role != "user" || m.attachments.isEmpty()) continue
            val pics = mutableListOf<ImageInput>()
            for (a in m.attachments) {
                val f = File(a.path)
                if (a.kind == "image" && f.isFile && f.length() <= 4_000_000 && pics.size < 4) {
                    val b64 = runCatching { android.util.Base64.encodeToString(f.readBytes(), android.util.Base64.NO_WRAP) }.getOrNull()
                    if (!b64.isNullOrBlank()) pics += ImageInput(a.mime.ifBlank { "image/jpeg" }, b64)
                } else if (a.kind == "file" && f.isFile && f.length() <= 200_000 && totalDocChars < 40_000) {
                    val text = runCatching { f.readText() }.getOrNull() ?: continue
                    val slice = text.take(24_000)
                    totalDocChars += slice.length
                    val prev = docs[m.id].orEmpty()
                    docs[m.id] = (prev + "\n\n--- Lampiran: ${a.name} ---\n" + slice).trim()
                }
            }
            if (pics.isNotEmpty()) images[m.id] = pics
        }
        return images to docs
    }

    /** Ubah exception jaringan menjadi pesan penyebab yang jelas (bukan sekadar "timeout"). */
    fun describeError(e: Throwable): Pair<String, String> = when (e) {
        is LimitException -> (
            (e.message ?: "Kuota/limit habis") + "\n\nPenyebab: provider membatasi kuota, kredit, atau laju permintaan. " +
                "Tunggu beberapa saat, ganti model/provider, atau aktifkan auto-switch."
            ) to "limit"
        is ApiException -> when (e.causeCode) {
            "auth" -> (e.message ?: "") + "\n\nPenyebab: API key ditolak atau kedaluwarsa. Periksa key di tab Provider."
            "notfound" -> (e.message ?: "") + "\n\nPenyebab: URL atau nama model tidak ditemukan. Periksa base URL dan model."
            "toolarge" -> (e.message ?: "") + "\n\nPenyebab: permintaan terlalu besar. Hapus sebagian lampiran atau riwayat."
            "vision" -> (e.message ?: "") + "\n\nPenyebab: model ini tidak menerima input gambar. Pilih model yang mendukung vision."
            "server" -> (e.message ?: "") + "\n\nPenyebab: server provider sedang bermasalah. Coba lagi atau pindah provider."
            "limit" -> (e.message ?: "") + "\n\nPenyebab: limit/kuota provider tercapai."
            else -> e.message ?: "Permintaan gagal"
        } to e.causeCode
        is SocketTimeoutException -> (
            "Koneksi ke provider melewati batas waktu (300 detik tanpa data).\n\n" +
                "Penyebab yang paling sering: model sedang antre/kelebihan beban, jawaban terlalu panjang, " +
                "atau jaringan lambat. Coba lagi, pilih model yang lebih cepat, atau periksa koneksi."
            ) to "timeout"
        is UnknownHostException -> (
            "Alamat server provider tidak ditemukan (DNS gagal).\n\nPeriksa URL di tab Provider dan koneksi internet."
            ) to "dns"
        is ConnectException -> (
            "Tidak bisa menyambung ke server provider.\n\nPenyebab: server mati, port salah, atau alamat tidak terjangkau dari perangkat ini."
            ) to "connect"
        is SSLException -> (
            "Koneksi aman (TLS) gagal.\n\nPenyebab: sertifikat server tidak valid atau jaringan memblokir. Untuk server lokal, gunakan http://."
            ) to "tls"
        is SocketException -> (
            "Koneksi terputus saat menunggu jawaban.\n\nPenyebab: jaringan berubah, server menutup koneksi, atau VPN memutus. Coba lagi."
            ) to "socket"
        is java.io.IOException -> (
            "Jaringan bermasalah: ${e.message ?: e.javaClass.simpleName}\n\nPeriksa koneksi lalu coba lagi."
            ) to "io"
        else -> (e.message ?: e.toString()) to ""
    }

    fun normalizeBase(url: String): String {
        var u = url.trim().trimEnd('/')
        for (suffix in listOf("/chat/completions", "/models", "/completions")) {
            if (u.endsWith(suffix)) u = u.removeSuffix(suffix).trimEnd('/')
        }
        if (!Regex("/v\\d+(beta|alpha)?$").containsMatchIn(u)) u += "/v1"
        return u
    }

    private fun authed(builder: Request.Builder, p: Provider): Request.Builder {
        if (p.apiKey.isNotBlank()) builder.header("Authorization", "Bearer ${p.apiKey.trim()}")
        return builder
    }

    private fun errorMessage(body: String): String {
        return try {
            val root = AppJson.parseToJsonElement(body)
            val err = (root as? JsonObject)?.get("error")
            when (err) {
                is JsonObject -> err["message"].str().ifBlank { body.take(300) }
                is JsonPrimitive -> err.content
                else -> (root as? JsonObject)?.get("message").str().ifBlank { body.take(300) }
            }
        } catch (e: Exception) {
            body.take(300)
        }
    }

    fun classify(code: Int, body: String): ApiException {
        val msg = "HTTP $code: " + errorMessage(body).ifBlank { "tanpa pesan" }
        val lower = body.lowercase()
        val limitWords = listOf(
            "quota", "rate limit", "rate_limit", "ratelimit", "insufficient", "exceeded",
            "credit", "billing", "too many requests", "limit reached", "usage limit",
        )
        val isLimit = code == 429 || code == 402 ||
            ((code == 403 || code == 400 || code == 200) && limitWords.any { lower.contains(it) })
        return when {
            isLimit -> LimitException(code, msg)
            code == 401 || code == 403 -> ApiException(code, msg, false, "auth")
            code == 404 -> ApiException(code, msg, false, "notfound")
            code == 413 -> ApiException(code, msg, false, "toolarge")
            code == 400 && (lower.contains("image") || lower.contains("vision") || lower.contains("multimodal")) ->
                ApiException(code, msg, false, "vision")
            code >= 500 -> ApiException(code, msg, true, "server")
            else -> ApiException(code, msg, false, "")
        }
    }

    suspend fun fetchModels(p: Provider): List<String> = withContext(Dispatchers.IO) {
        val req = authed(Request.Builder().url(normalizeBase(p.baseUrl) + "/models"), p).get().build()
        Http.client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw classify(resp.code, body)
            val root = AppJson.parseToJsonElement(body)
            val arr: JsonArray = when {
                root is JsonArray -> root
                root is JsonObject && root["data"] is JsonArray -> root["data"]!!.jsonArray
                root is JsonObject && root["models"] is JsonArray -> root["models"]!!.jsonArray
                else -> JsonArray(emptyList())
            }
            arr.mapNotNull { el ->
                when (el) {
                    is JsonObject -> el["id"].str().ifBlank { el["name"].str() }.removePrefix("models/").ifBlank { null }
                    is JsonPrimitive -> el.contentOrNull
                    else -> null
                }
            }.distinct().sorted()
        }
    }

    /** Tes cepat: kirim satu pesan kecil dan kembalikan balasan. */
    suspend fun test(p: Provider): String {
        val res = streamChat(
            p,
            listOf(ChatMessage(role = "user", content = "Balas hanya dengan kata: OK")),
            system = "",
            tools = emptyList(),
            effort = "auto",
        ) { _, _ -> }
        return res.content.trim().ifBlank { "(respons kosong)" }.take(80)
    }

    /** Hasil tool lama dipadatkan agar konteks percakapan panjang tidak meledak (hemat token & cepat). */
    private fun compactToolOutput(content: String, old: Boolean): String {
        val c = content.ifBlank { "(kosong)" }
        if (!old || c.length <= 2500) return c
        return c.take(1800) + "\n… [" + (c.length - 1800) + " karakter lama dipadatkan; panggil tool lagi bila butuh detail]"
    }

    private fun buildMessages(
        system: String,
        history: List<ChatMessage>,
        images: Map<String, List<ImageInput>> = emptyMap(),
        textFiles: Map<String, String> = emptyMap(),
    ): JsonArray {
        val answered = history.filter { it.role == "tool" && it.toolCallId != null }.mapNotNull { it.toolCallId }.toSet()
        val validCalls = mutableSetOf<String>()
        return buildJsonArray {
            if (system.isNotBlank()) {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", system)
                })
            }
            for ((idx, m) in history.withIndex()) {
                when (m.role) {
                    "user" -> add(buildJsonObject {
                        put("role", "user")
                        val pics = images[m.id].orEmpty()
                        val docs = textFiles[m.id].orEmpty()
                        if (pics.isEmpty() && docs.isEmpty()) {
                            put("content", m.content)
                        } else {
                            put("content", buildJsonArray {
                                add(buildJsonObject {
                                    put("type", "text")
                                    put("text", if (docs.isBlank()) m.content else m.content + "\n\n" + docs)
                                })
                                pics.forEach { img ->
                                    add(buildJsonObject {
                                        put("type", "image_url")
                                        put("image_url", buildJsonObject {
                                            put("url", "data:${img.mime};base64,${img.base64}")
                                        })
                                    })
                                }
                            })
                        }
                    })
                    "assistant" -> {
                        val calls = m.toolCalls.filter { it.id in answered }
                        if (!m.isError && !(m.content.isBlank() && calls.isEmpty())) {
                            calls.forEach { validCalls += it.id }
                            add(buildJsonObject {
                                put("role", "assistant")
                                if (m.content.isBlank()) put("content", JsonNull) else put("content", m.content)
                                if (calls.isNotEmpty()) {
                                    put("tool_calls", buildJsonArray {
                                        calls.forEach { c ->
                                            add(buildJsonObject {
                                                put("id", c.id)
                                                put("type", "function")
                                                put("function", buildJsonObject {
                                                    put("name", c.name)
                                                    put("arguments", c.arguments.ifBlank { "{}" })
                                                })
                                            })
                                        }
                                    })
                                }
                            })
                        }
                    }
                    "tool" -> {
                        if (m.toolCallId != null && m.toolCallId in validCalls) {
                            add(buildJsonObject {
                                put("role", "tool")
                                put("tool_call_id", m.toolCallId)
                                put("content", compactToolOutput(m.content, idx < history.size - 14))
                            })
                        }
                    }
                }
            }
        }
    }

    suspend fun streamChat(
        p: Provider,
        history: List<ChatMessage>,
        system: String,
        tools: List<ToolSpec>,
        effort: String,
        images: Map<String, List<ImageInput>> = emptyMap(),
        textFiles: Map<String, String> = emptyMap(),
        onDelta: (content: String, reasoning: String) -> Unit,
    ): StreamResult {
        var eff = effort
        var retried = false
        while (true) {
            try {
                return attempt(p, history, system, tools, eff, images, textFiles, onDelta)
            } catch (e: ApiException) {
                val reasoningRejected = e.code == 400 && eff != "auto" && !retried &&
                    (e.message.orEmpty().contains("reasoning", true) || e.message.orEmpty().contains("unknown", true))
                if (reasoningRejected) {
                    retried = true
                    eff = "auto"
                    continue
                }
                throw e
            }
        }
    }

    private suspend fun attempt(
        p: Provider,
        history: List<ChatMessage>,
        system: String,
        tools: List<ToolSpec>,
        effort: String,
        images: Map<String, List<ImageInput>>,
        textFiles: Map<String, String>,
        onDelta: (String, String) -> Unit,
    ): StreamResult = withContext(Dispatchers.IO) {
        require(p.model.isNotBlank()) { "Model belum dipilih untuk provider ${p.name}" }
        val body = buildJsonObject {
            put("model", p.model)
            put("stream", true)
            put("messages", buildMessages(system, history, images, textFiles))
            if (tools.isNotEmpty() && p.supportsTools) {
                put("tools", buildJsonArray {
                    tools.forEach { t ->
                        add(buildJsonObject {
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", t.name)
                                put("description", t.description.take(1000))
                                put("parameters", t.schema)
                            })
                        })
                    }
                })
                put("tool_choice", "auto")
            }
            if (effort != "auto") put("reasoning_effort", effort)
        }
        val req = authed(Request.Builder().url(normalizeBase(p.baseUrl) + "/chat/completions"), p)
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val call = Http.client.newCall(req)
        val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause -> if (cause != null) call.cancel() }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    // Baca body error sebagai teks utuh (walau server mengirim event-stream)
                    // agar classify() mendapat pesan error asli untuk deteksi limit/vision/auth.
                    val errText = runCatching { resp.peekBody(65_536).string() }.getOrDefault("")
                    throw classify(resp.code, errText)
                }
                val content = StringBuilder()
                val reasoning = StringBuilder()
                val accs = sortedMapOf<Int, Acc>()

                fun consume(delta: JsonObject) {
                    val c = delta["content"].str()
                    val r = delta["reasoning_content"].str().ifEmpty { delta["reasoning"].str() }
                    if (c.isNotEmpty()) content.append(c)
                    if (r.isNotEmpty()) reasoning.append(r)
                    (delta["tool_calls"] as? JsonArray)?.forEach { tcEl ->
                        val tc = tcEl as? JsonObject ?: return@forEach
                        val id = tc["id"].str()
                        val idx = (tc["index"] as? JsonPrimitive)?.intOrNull
                            ?: if (id.isNotBlank()) accs.size else maxOf(accs.size - 1, 0)
                        val acc = accs.getOrPut(idx) { Acc() }
                        if (id.isNotBlank()) acc.id = id
                        val fn = tc["function"] as? JsonObject
                        if (fn != null) {
                            val n = fn["name"].str()
                            if (n.isNotEmpty()) acc.name = n
                            acc.args.append(fn["arguments"].str())
                        }
                    }
                    if (c.isNotEmpty() || r.isNotEmpty()) onDelta(content.toString(), reasoning.toString())
                }

                val ct = resp.header("Content-Type").orEmpty()
                val source = resp.body?.source() ?: throw ApiException(resp.code, "Respons kosong")
                if (ct.contains("event-stream") || ct.isEmpty()) {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data.isEmpty()) continue
                        if (data == "[DONE]") break
                        val obj = runCatching { AppJson.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: continue
                        if (obj["error"] != null) throw classify(200, data)
                        val choice = (obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: continue
                        val delta = (choice["delta"] as? JsonObject) ?: (choice["message"] as? JsonObject) ?: continue
                        consume(delta)
                    }
                } else {
                    // Server mengabaikan stream=true dan mengembalikan JSON utuh.
                    val text = source.readUtf8()
                    val obj = runCatching { AppJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
                        ?: throw ApiException(resp.code, "Respons bukan JSON valid: ${text.take(200)}")
                    if (obj["error"] != null) throw classify(200, text)
                    val msg = ((obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
                    if (msg != null) consume(msg)
                }

                val calls = accs.values.filter { it.name.isNotBlank() }.map {
                    ToolCall(
                        id = it.id.ifBlank { "call_" + newId() },
                        name = it.name,
                        arguments = it.args.toString().ifBlank { "{}" },
                    )
                }
                StreamResult(content.toString(), reasoning.toString(), calls)
            }
        } finally {
            handle?.dispose()
        }
    }

    private class Acc(var id: String = "", var name: String = "", val args: StringBuilder = StringBuilder())
}
