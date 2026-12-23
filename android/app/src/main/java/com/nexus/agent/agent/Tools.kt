package com.nexus.agent.agent

import android.content.Context
import android.os.Build
import com.nexus.agent.data.AppData
import com.nexus.agent.data.AppJson
import com.nexus.agent.data.ChatSession
import com.nexus.agent.data.MODE_PLAN
import com.nexus.agent.data.MIN_MCP_TIMEOUT_SEC
import com.nexus.agent.data.McpServer
import com.nexus.agent.data.TOOL_MODE_FULL
import com.nexus.agent.data.newId
import com.nexus.agent.net.Http
import com.nexus.agent.net.McpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.E
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Satu tool yang bisa dipanggil agen (bawaan atau dari server MCP). */
data class AgentTool(
    /** Nama yang dikirim ke model & dipakai oleh permission rules. */
    val key: String,
    val title: String,
    val description: String,
    val schema: JsonObject,
    /** "builtin" atau nama server MCP. */
    val source: String,
    val readOnly: Boolean,
    /** Kategori untuk tampilan izin: "baca", "tulis", "shell", "jaringan", atau "mcp". */
    val category: String = if (source == "builtin") (if (readOnly) "baca" else "tulis") else "mcp",
    /** Batas waktu eksekusi satu panggilan (ms). */
    val timeoutMs: Long = 180_000,
    val exec: suspend (JsonObject) -> String,
)

fun objSchema(props: Map<String, String>, required: List<String> = props.keys.toList()): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", buildJsonObject {
        props.forEach { (k, v) ->
            put(k, buildJsonObject {
                put("type", "string")
                put("description", v)
            })
        }
    })
    put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
}

fun sanitizeToolName(s: String): String = s.replace(Regex("[^a-zA-Z0-9_-]"), "_")

private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.int(key: String, def: Int): Int =
    ((this[key] as? JsonPrimitive)?.contentOrNull)?.toIntOrNull() ?: def

/** Nama tool yang hanya boleh dipakai di mode Build. */
val WRITE_TOOL_KEYS = setOf(
    "write_file", "edit_file", "shell", "workspace_write", "workspace_delete",
    "make_dir", "delete_path", "move_path", "copy_path",
)

object ToolRegistry {

    /**
     * Bangun daftar tool untuk satu sesi.
     *
     * - Tool bawaan selalu dikirim (tool tulis disembunyikan di mode Plan).
     * - REA (+ Ghidra): mode `full` = semua tool, mode `compact` = hanya tool RE esensial ([ReaToolSets.ESSENTIAL])
     *   agar konteks LLM tidak penuh oleh 280+ tool.
     * - MCP lain: semua bila [McpServer.toolPolicy] = "all", hanya pilihan pengguna bila
     *   "selected", dan bila kosong dipilih otomatis berdasarkan relevansi dengan [query].
     */
    fun build(
        data: AppData,
        ctx: Context,
        session: ChatSession? = null,
        query: String = "",
    ): List<AgentTool> {
        val plan = session?.mode == MODE_PLAN
        val fs = ProjectFs(
            ctx,
            ProjectFs.rootFor(ctx, session?.projectPath.orEmpty()),
            session?.allowOutside ?: false,
            session?.id.orEmpty(),
        )
        val list = mutableListOf<AgentTool>()
        list += builtin(ctx, fs, session?.id.orEmpty()).filter { !plan || it.readOnly }
        val used = list.map { it.key }.toMutableSet()

        val servers = data.mcpServers.filter { it.enabled && it.tools.isNotEmpty() }
        for (server in servers) {
            val chosen = if (server.isRea) {
                if (data.settings.reaToolMode == TOOL_MODE_FULL) {
                    server.tools
                } else {
                    server.tools.filter { ReaToolSets.isEssential(it.name) }.ifEmpty { server.tools }
                }
            } else {
                when (server.toolPolicy) {
                    "all" -> server.tools
                    "selected" -> server.tools.filter { it.name in server.selectedTools }
                    else -> pickRelevant(server.tools, query, data.settings.mcpRelevance)
                }
            }
            val writeLike = Regex("debian_(exec|write_file|edit_file)")
            chosen.filter { !(plan && writeLike.containsMatchIn(it.name)) }.forEach { t ->
                var key = sanitizeToolName("${server.name}__${t.name}").take(64)
                if (key in used) key = key.take(59) + "_" + newId().take(4)
                used += key
                val parsed = runCatching { AppJson.parseToJsonElement(t.schema).jsonObject }.getOrNull()
                val schema = if (parsed == null || parsed.isEmpty()) objSchema(emptyMap()) else parsed
                val readOnly = t.readOnly || (server.isRea && ReaToolSets.isReadOnly(t.name))
                // Batas waktu engine = batas MCP + 60 dtk, supaya klien MCP yang membatalkan lebih dulu dengan rapi.
                val timeoutMs = data.settings.mcpTimeoutSec.coerceAtLeast(MIN_MCP_TIMEOUT_SEC) * 1000L + 60_000L
                list += mcpTool(key, server, t.name, t.description, schema, readOnly, timeoutMs)
            }
        }
        return list
    }

    /** Pilih tool MCP yang paling relevan dengan permintaan pengguna. */
    private fun pickRelevant(
        tools: List<com.nexus.agent.data.McpTool>,
        query: String,
        limit: Int,
    ): List<com.nexus.agent.data.McpTool> {
        val n = limit.coerceIn(4, 200)
        if (tools.size <= n) return tools
        val words = tokenize(query)
        if (words.isEmpty()) return tools.take(n)
        return tools.map { t ->
            val hay = (t.name + " " + t.description).lowercase()
            val score = words.count { hay.contains(it) }
            t to score
        }.sortedByDescending { it.second }.take(n).map { it.first }
    }

    private fun tokenize(text: String): List<String> {
        val stop = setOf(
            "yang", "untuk", "dengan", "dari", "dan", "atau", "ini", "itu", "saya", "aku", "kamu",
            "the", "and", "for", "with", "this", "that", "please", "tolong", "bisa", "mau", "akan",
            "apa", "bagaimana", "cara", "file", "tool", "agent", "agen",
        )
        return text.lowercase().split(Regex("[^a-zA-Z0-9_]+"))
            .filter { it.length >= 3 && it !in stop }
            .distinct()
            .take(24)
    }

    private fun mcpTool(
        key: String,
        server: McpServer,
        name: String,
        desc: String,
        schema: JsonObject,
        readOnly: Boolean,
        timeoutMs: Long,
    ) =
        AgentTool(
            key = key,
            title = name,
            description = "[${server.name}] $desc",
            schema = schema,
            source = server.name,
            readOnly = readOnly,
            category = "mcp",
            timeoutMs = timeoutMs,
            exec = { args -> McpClient.callTool(server, name, args) },
        )

    // ---------------------------------------------------------------- builtin

    private fun builtin(ctx: Context, fs: ProjectFs, sessionId: String): List<AgentTool> = listOf(
        AgentTool(
            "get_datetime", "Tanggal & waktu", "Mengembalikan tanggal, waktu, dan zona waktu perangkat saat ini.",
            objSchema(emptyMap()), "builtin", true,
        ) {
            val tz = TimeZone.getDefault()
            val fmt = SimpleDateFormat("EEEE, dd MMMM yyyy HH:mm:ss", Locale.getDefault()).apply { timeZone = tz }
            "${fmt.format(Date())} (${tz.id})"
        },
        AgentTool(
            "calculate", "Kalkulator", "Menghitung ekspresi matematika: + - * / % ^ (), sqrt, sin, cos, tan, ln, log, abs, pi, e.",
            objSchema(mapOf("expression" to "Ekspresi matematika, mis. (12+3)*4/5")), "builtin", true,
        ) { args ->
            val v = Calc.eval(args.string("expression"))
            if (v == floor(v) && abs(v) < 1e15) v.toLong().toString() else v.toString()
        },
        AgentTool(
            "device_info", "Info perangkat", "Informasi model perangkat, versi Android, dan locale.",
            objSchema(emptyMap()), "builtin", true,
        ) {
            "Model: ${Build.MANUFACTURER} ${Build.MODEL}\nAndroid: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n" +
                "Locale: ${Locale.getDefault()}\nCPU ABI: ${Build.SUPPORTED_ABIS.joinToString()}"
        },
        AgentTool(
            "http_get", "HTTP GET", "Mengambil isi halaman web / API (http/https) dan mengembalikan teks (maks 20.000 karakter).",
            objSchema(mapOf("url" to "URL lengkap, diawali http:// atau https://")), "builtin", true, "jaringan",
        ) { args ->
            val url = args.string("url")
            require(url.startsWith("http://") || url.startsWith("https://")) { "URL harus http/https" }
            withContext(Dispatchers.IO) {
                val req = Request.Builder().url(url).header("User-Agent", "NexusAgent/1.0").build()
                Http.client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val ct = resp.header("Content-Type").orEmpty()
                    val text = if (ct.contains("html")) {
                        body.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
                            .replace(Regex("(?s)<[^>]+>"), " ")
                            .replace(Regex("&nbsp;"), " ")
                            .replace(Regex("\\s+"), " ").trim()
                    } else body
                    "HTTP ${resp.code}\n" + text.take(20_000)
                }
            }
        },

        // ------------------------------------------------------------- proyek (file, pencarian, izin)
        *ProjectTools.build(fs, sessionId).toTypedArray(),
        AgentTool(
            "shell", "Shell proyek",
            "Menjalankan perintah shell Android (sh/toybox) di folder proyek sesi. Butuh persetujuan pengguna. Ini BUKAN Debian/Termux; untuk Debian pakai tool debian_exec dari server REA/bridge bila tersedia. Contoh: \"ls -la\", \"cat file | head\".",
            objSchema(
                mapOf("command" to "Perintah shell", "timeout" to "Batas waktu detik (default 90)"),
                listOf("command"),
            ), "builtin", false, "shell", 650_000,
        ) { args ->
            val dir = fs.ensureRoot()
            // runInterruptible: tombol Stop / timeout benar-benar menghentikan proses (thread di-interrupt → ShellRunner mematikan proses).
            val res = runInterruptible(Dispatchers.IO) {
                ShellRunner.run(args.string("command"), dir, args.int("timeout", 90).coerceIn(5, 600).toLong())
            }
            val status = if (res.timedOut) "dihentikan (melewati batas waktu)" else "kode keluar ${res.code}"
            "Perintah: ${args.string("command")}\n$status\n\n${res.output}"
        },
        AgentTool(
            "analisis", "Analisis proyek",
            "Menganalisis struktur folder proyek: bahasa, teknologi, ukuran, dan isi folder akar.",
            objSchema(emptyMap(), emptyList()), "builtin", true,
        ) {
            withContext(Dispatchers.IO) { fs.requireProject(); ProjectAnalyzer.analyze(fs) }
        },
        AgentTool(
            "diagnosis", "Diagnosis proyek",
            "Memeriksa kesehatan proyek: konflik merge, file kosong, JSON rusak, rahasia yang tidak sengaja tersimpan, TODO, .gitignore.",
            objSchema(emptyMap(), emptyList()), "builtin", true,
        ) {
            withContext(Dispatchers.IO) { fs.requireProject(); ProjectAnalyzer.diagnose(fs) }
        },
        AgentTool(
            "audit", "Audit keamanan",
            "Audit keamanan statis: pola berbahaya di kode, izin Android sensitif, TLS tidak aman, WebView.",
            objSchema(emptyMap(), emptyList()), "builtin", true,
        ) {
            withContext(Dispatchers.IO) { fs.requireProject(); ProjectAnalyzer.audit(fs) }
        },

        // -------------------------------------------- workspace lama (sandbox)
        AgentTool(
            "workspace_list", "Daftar file sandbox", "Menampilkan isi folder sandbox aplikasi (workspace lama).",
            objSchema(mapOf("path" to "Sub-folder relatif, kosong = root"), emptyList()), "builtin", true,
        ) { args ->
            val root = File(ctx.filesDir, "workspace").also { it.mkdirs() }
            val dir = File(root, args.string("path")).let { if (it.exists()) it.canonicalFile else root }
            val files = dir.listFiles()?.sortedBy { it.name }.orEmpty()
            if (files.isEmpty()) "(kosong)" else files.joinToString("\n") {
                (if (it.isDirectory) "[dir]  " else "[file] ") + it.name + (if (it.isFile) "  (${it.length()} B)" else "")
            }
        },
        AgentTool(
            "workspace_read", "Baca file sandbox", "Membaca file teks dari sandbox aplikasi (workspace lama).",
            objSchema(mapOf("path" to "Path file relatif")), "builtin", true,
        ) { args ->
            val root = File(ctx.filesDir, "workspace").also { it.mkdirs() }
            val f = File(root, args.string("path"))
            require(f.isFile) { "File tidak ditemukan" }
            f.readText().take(30_000)
        },
        AgentTool(
            "workspace_write", "Tulis file sandbox", "Menulis (menimpa) file teks di sandbox aplikasi (workspace lama).",
            objSchema(mapOf("path" to "Path file relatif", "content" to "Isi file")), "builtin", false,
        ) { args ->
            val root = File(ctx.filesDir, "workspace").also { it.mkdirs() }
            val f = File(root, args.string("path"))
            f.parentFile?.mkdirs()
            val content = args.string("content")
            f.writeText(content)
            "Tersimpan: ${f.name} (${content.length} karakter)"
        },
        AgentTool(
            "workspace_delete", "Hapus file sandbox", "Menghapus file di sandbox aplikasi (workspace lama).",
            objSchema(mapOf("path" to "Path file relatif")), "builtin", false,
        ) { args ->
            val root = File(ctx.filesDir, "workspace").also { it.mkdirs() }
            val f = File(root, args.string("path"))
            if (f.isFile && f.delete()) "Terhapus: ${f.name}" else "Tidak ada file untuk dihapus"
        },
    )

    /** Ubah pola glob sederhana menjadi Regex. */
    fun globToRegex(pattern: String): Regex {
        val p = pattern.replace(File.separatorChar, '/')
        val sb = StringBuilder("^")
        var i = 0
        while (i < p.length) {
            when (val c = p[i]) {
                '*' -> {
                    if (i + 1 < p.length && p[i + 1] == '*') {
                        sb.append(".*")
                        i++
                        if (i + 1 < p.length && p[i + 1] == '/') i++
                    } else sb.append("[^/]*")
                }
                '?' -> sb.append("[^/]")
                '.', '(', ')', '+', '|', '^', '$', '@', '%', '[', ']', '{', '}', '\\' -> sb.append('\\').append(c)
                else -> sb.append(c)
            }
            i++
        }
        sb.append("$")
        return Regex(sb.toString())
    }
}

/** Evaluator ekspresi matematika (recursive descent). */
object Calc {
    fun eval(input: String): Double {
        val p = Parser(input)
        val v = p.expr()
        p.skip()
        require(p.i >= input.length) { "Karakter tak terduga '${input[p.i]}'" }
        return v
    }

    private class Parser(val s: String) {
        var i = 0

        fun skip() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun eat(c: Char): Boolean {
            skip()
            if (i < s.length && s[i] == c) {
                i++
                return true
            }
            return false
        }

        fun expr(): Double {
            var v = term()
            while (true) {
                v = if (eat('+')) v + term() else if (eat('-')) v - term() else return v
            }
        }

        fun term(): Double {
            var v = power()
            while (true) {
                v = if (eat('*')) v * power() else if (eat('/')) v / power() else if (eat('%')) v % power() else return v
            }
        }

        fun power(): Double {
            val base = unary()
            return if (eat('^')) base.pow(power()) else base
        }

        fun unary(): Double = if (eat('-')) -unary() else if (eat('+')) unary() else atom()

        fun atom(): Double {
            skip()
            require(i < s.length) { "Ekspresi tidak lengkap" }
            if (eat('(')) {
                val v = expr()
                require(eat(')')) { "Kurung tutup hilang" }
                return v
            }
            val c = s[i]
            if (c.isLetter()) {
                val start = i
                while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                val name = s.substring(start, i).lowercase()
                if (eat('(')) {
                    val a = expr()
                    require(eat(')')) { "Kurung tutup hilang" }
                    return when (name) {
                        "sqrt" -> sqrt(a)
                        "sin" -> sin(a)
                        "cos" -> cos(a)
                        "tan" -> tan(a)
                        "ln" -> ln(a)
                        "log" -> log10(a)
                        "abs" -> abs(a)
                        "floor" -> floor(a)
                        "ceil" -> ceil(a)
                        else -> throw IllegalArgumentException("Fungsi tidak dikenal: $name")
                    }
                }
                return when (name) {
                    "pi" -> PI
                    "e" -> E
                    else -> throw IllegalArgumentException("Simbol tidak dikenal: $name")
                }
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            require(i > start) { "Karakter tak terduga '${s[i]}'" }
            return s.substring(start, i).toDouble()
        }
    }
}