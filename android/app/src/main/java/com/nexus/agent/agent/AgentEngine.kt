package com.nexus.agent.agent

import android.content.Context
import com.nexus.agent.data.AppData
import com.nexus.agent.data.AppJson
import com.nexus.agent.data.Attachment
import com.nexus.agent.data.ChatMessage
import com.nexus.agent.data.ChatSession
import com.nexus.agent.data.DEFAULT_SESSION_TITLE
import com.nexus.agent.data.MODE_PLAN
import com.nexus.agent.data.TOOL_MODE_FULL
import com.nexus.agent.data.Provider
import com.nexus.agent.data.Store
import com.nexus.agent.data.ToolCall
import com.nexus.agent.net.ApiException
import com.nexus.agent.net.OpenAiClient
import com.nexus.agent.net.StreamResult
import com.nexus.agent.net.ToolSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class ApprovalRequest(
    val id: String,
    val sessionId: String,
    val tool: AgentTool,
    val args: String,
    /** Alasan mengapa konfirmasi diminta. */
    val reason: String = "",
    /** true bila ini permintaan izin mengakses di luar folder proyek. */
    val outsideFolder: Boolean = false,
    val target: String = "",
    val deferred: CompletableDeferred<ApprovalResult>,
)

/** Fase kerja agen untuk animasi progres di UI. */
data class AgentPhase(
    val sessionId: String = "",
    val label: String,
    val detail: String = "",
    val step: Int = 0,
    val kind: String = "think",
)

class AgentEngine(
    private val store: Store,
    private val ctx: Context,
    private val scope: CoroutineScope,
) {
    val approval = MutableStateFlow<ApprovalRequest?>(null)
    val running = MutableStateFlow<Set<String>>(emptySet())
    val phase = MutableStateFlow<AgentPhase?>(null)

    /** Jumlah tool yang sedang dieksekusi (dipakai untuk menyalakan WakeLock/WifiLock di [com.nexus.agent.service.AgentService]). */
    val toolActive = MutableStateFlow(0)
    var onReply: ((String) -> Unit)? = null

    private val jobs = ConcurrentHashMap<String, Job>()

    fun isRunning(sessionId: String) = jobs.containsKey(sessionId)

    fun session(id: String): ChatSession? = store.state.value.sessions.firstOrNull { it.id == id }

    fun send(sessionId: String, text: String, attachments: List<Attachment> = emptyList()) {
        val clean = text.trim()
        if ((clean.isEmpty() && attachments.isEmpty()) || jobs.containsKey(sessionId)) return
        val titleText = clean.ifBlank { attachments.firstOrNull()?.name.orEmpty() }
        store.update { d ->
            d.copy(sessions = d.sessions.map { s ->
                if (s.id != sessionId) s else s.copy(
                    title = if (s.title == DEFAULT_SESSION_TITLE) titleText.lines().first().take(42) else s.title,
                    messages = s.messages + ChatMessage(role = "user", content = clean, attachments = attachments),
                    updatedAt = System.currentTimeMillis(),
                )
            })
        }
        start(sessionId)
    }

    /** Hapus jawaban terakhir agen lalu jalankan ulang dari pesan pengguna terakhir. */
    fun regenerate(sessionId: String) {
        if (jobs.containsKey(sessionId)) return
        store.update { d ->
            d.copy(sessions = d.sessions.map { s ->
                if (s.id != sessionId) s else {
                    val lastUser = s.messages.indexOfLast { it.role == "user" }
                    if (lastUser < 0) s else s.copy(messages = s.messages.take(lastUser + 1))
                }
            })
        }
        start(sessionId)
    }

    /** Coba lagi setelah error: buang pesan error terakhir lalu lanjutkan percakapan. */
    fun retry(sessionId: String) {
        if (jobs.containsKey(sessionId)) return
        store.update { d ->
            d.copy(sessions = d.sessions.map { s ->
                if (s.id != sessionId) s else {
                    val msgs = s.messages.toMutableList()
                    if (msgs.isNotEmpty() && msgs.last().let { it.isError || it.role == "notice" }) msgs.removeAt(msgs.size - 1)
                    s.copy(messages = msgs)
                }
            })
        }
        if (session(sessionId)?.messages.isNullOrEmpty()) return
        start(sessionId)
    }

    fun stop(sessionId: String) {
        jobs[sessionId]?.cancel()
    }

    private fun start(sessionId: String) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            running.update { it + sessionId }
            try {
                runLoop(sessionId)
            } catch (e: CancellationException) {
                addNotice(sessionId, "Dihentikan oleh pengguna.")
                throw e
            } catch (e: Exception) {
                val (msg, code) = OpenAiClient.describeError(e)
                addMessage(
                    sessionId,
                    ChatMessage(role = "assistant", content = msg, isError = true, errorCode = code),
                )
            } finally {
                clearStreaming(sessionId)
                jobs.remove(sessionId)
                running.update { it - sessionId }
                phase.value = null
            }
        }
        jobs[sessionId] = job
        job.start()
    }

    // ---------------------------------------------------------------- loop

    private fun candidateProviders(data: AppData): List<Provider> {
        val usable = data.providers.filter { it.enabled && it.model.isNotBlank() && it.baseUrl.isNotBlank() }
        val active = usable.firstOrNull { it.id == data.settings.activeProviderId } ?: usable.firstOrNull()
        if (active == null) return emptyList()
        return if (data.settings.autoSwitch) listOf(active) + usable.filter { it.id != active.id } else listOf(active)
    }

    private fun systemPrompt(data: AppData, session: ChatSession?, tools: List<AgentTool>): String {
        val sb = StringBuilder(data.settings.systemPrompt.trim())
        val now = SimpleDateFormat("EEEE, dd MMMM yyyy HH:mm", Locale.getDefault()).format(Date())
        sb.append("\n\nWaktu saat ini: ").append(now).append('.')

        sb.append(
            "\n\n# Cara berpikir & bekerja\n" +
                "1. Pahami tujuan pengguna, lalu periksa proyek dengan tool baca (analisis, list_dir, read_file, glob, grep) sebelum mengubah apa pun.\n" +
                "2. Berpikirlah terarah: tentukan langkah berikutnya dari bukti yang ada, gunakan tool hanya bila perlu, dan jangan mengarang hasil tool.\n" +
                "3. Setelah tool selesai, tinjau hasilnya lalu lanjutkan sampai tugas selesai atau memang butuh keputusan pengguna.\n" +
                "4. Bila terjadi error, jelaskan penyebabnya dengan jelas dan coba pendekatan lain; jangan menyerah pada percobaan pertama.\n" +
                "5. Jawaban akhir harus ringkas, akurat, dan menyebut file yang diubah.",
        )

        val project = session?.projectPath.orEmpty()
        if (session != null && project.isNotBlank()) {
            sb.append("\n\n# Proyek sesi ini")
            sb.append("\nNama proyek: ").append(session.projectName.ifBlank { File(project).name })
            sb.append("\nFolder proyek (akar semua path relatif): ").append(project)
            if (session.mode == MODE_PLAN) {
                sb.append("\nMode: PLAN (hanya baca). Jangan menulis, mengubah, atau menjalankan shell. ")
                sb.append("Rancang rencana langkah demi langkah dan tunjukkan potongan kode yang diusulkan; minta pengguna berganti ke mode Build untuk menerapkannya.")
            } else {
                sb.append("\nMode: BUILD (akses penuh). Gunakan list_dir, read_file, glob, grep untuk memahami kode sebelum mengubah. ")
                sb.append("Gunakan edit_file untuk perubahan kecil dan write_file untuk file baru. Jalankan shell hanya bila perlu.")
            }
            sb.append("\nSemua tool file/shell berjalan di folder proyek. Akses di luar folder proyek akan meminta izin pengguna.")
        }

        sb.append(
            "\n\n# Akses penyimpanan HP (PENTING — baca sebelum menjawab soal file)\n" +
                "- Kamu BISA membaca, menulis, mengedit, mencari, dan menganalisis file di penyimpanan HP lewat tool " +
                "(list_dir, tree, read_file, write_file, edit_file, glob, grep, analisis, diagnosis, audit, shell). " +
                "Path /sdcard, /storage/emulated/0, dan /storage/self/primary adalah folder yang sama.\n" +
                "- DILARANG menjawab \"saya tidak bisa mengakses penyimpanan\", \"folder kosong\", atau \"tidak ada file\" " +
                "sebelum benar-benar memanggil tool dan membaca hasilnya. Jangan menebak isi folder; selalu panggil tool.\n" +
                "- Bila pengguna menyebut folder (mis. /storage/emulated/0/ruangkerja atau /sdcard/ruangkerja): panggil set_project dengan path itu " +
                "(atau langsung list_dir dengan path absolut), lalu tree/analisis.\n" +
                "- Bila tool mengembalikan error izin/path, JANGAN menyerah: panggil storage_status, baca penyebabnya, lalu " +
                "beri tahu pengguna langkah persis untuk memperbaikinya (mis. aktifkan \"Akses semua file\"). " +
                "Folder yang benar-benar kosong dilaporkan tool dengan kalimat \"benar-benar kosong (izin akses OK)\".\n" +
                "- Untuk analisis/audit/perbaikan proyek: tree → baca file kunci (manifest, build, entry point) → grep pola relevan → " +
                "ubah dengan edit_file → verifikasi dengan membaca ulang. Kerjakan sampai selesai tanpa berhenti di tengah.\n" +
                "- Tool shell memakai shell Android, bukan Debian/Termux.",
        )

        val skills = data.skills.filter { it.enabled && it.instructions.isNotBlank() }
        if (skills.isNotEmpty()) {
            sb.append("\n\n# Skill aktif\n")
            skills.forEach { sb.append("\n## ").append(it.name).append('\n').append(it.instructions.trim()).append('\n') }
        }
        if (tools.any { it.key.startsWith("REA__") || it.source.equals("REA", true) }) {
            sb.append("\n\nTool REA (Reverse Engineer Anything) + Ghidra tersedia. Gunakan hanya untuk software yang dimiliki/diizinkan, kutip bukti dari tool, dan sebutkan batas analisis.")
            if (data.settings.reBuiltinSkill) sb.append(ReaToolSets.RE_WORKFLOW_PROMPT)
            if (data.settings.reaToolMode != TOOL_MODE_FULL) {
                sb.append(
                    "\n\nMode tool: COMPACT — hanya tool RE esensial yang dikirim (${tools.count { it.source.equals("REA", true) }} tool). " +
                        "Bila benar-benar butuh tool REA lain (adb, frida, gdb, firmware, web, dll.), minta pengguna beralih ke mode Full di tab MCP.",
                )
            }
        }
        if (tools.any { it.key.contains("debian_") }) {
            sb.append(
                "\n\n# Bridge Debian (tool debian_*)\n" +
                    "Tool debian_* berjalan DI DALAM Debian proot (bukan di Android) lewat server bridge. Path di sana berbeda: " +
                    "penyimpanan HP biasanya tampak sebagai /sdcard atau /storage/emulated/0 bila Termux sudah diberi izin penyimpanan. " +
                    "Mulai dengan debian_storage_check bila ragu. Pakai debian_exec untuk perintah Linux (git, python, node, objdump, strings, dll.) " +
                    "dan tool REA untuk analisis biner/reverse engineering. Path file untuk REA harus path di dalam Debian.",
            )
        }
        val mcpCount = tools.count { it.source != "builtin" && !it.source.equals("REA", true) }
        if (mcpCount > 0) {
            sb.append("\n\nAda ").append(mcpCount).append(" tool MCP eksternal yang dikirim untuk langkah ini. Bila butuh tool lain, sebutkan kepada pengguna agar diaktifkan di tab MCP.")
        }
        return sb.toString()
    }

    private suspend fun runLoop(sessionId: String) {
        var step = 0
        val failures = HashMap<String, Int>()
        while (true) {
            val data = store.state.value
            val session = data.sessions.firstOrNull { it.id == sessionId } ?: return
            if (step >= effectiveMaxSteps(data)) {
                addNotice(sessionId, "Batas langkah agen (${effectiveMaxSteps(data)}) tercapai. Kirim pesan lagi untuk melanjutkan.")
                return
            }
            step++

            val query = session.messages.filter { it.role == "user" }.takeLast(3).joinToString(" ") { it.content }
            val tools = ToolRegistry.build(data, ctx, session, query)
            val specs = tools.map { ToolSpec(it.key, it.description, it.schema) }

            val candidates = candidateProviders(data)
            if (candidates.isEmpty()) {
                addMessage(
                    sessionId,
                    ChatMessage(role = "assistant", isError = true, errorCode = "noprovider", content = "Belum ada provider aktif. Buka tab Provider, tambahkan endpoint, ambil model, lalu pilih model."),
                )
                return
            }

            phase.value = AgentPhase(
                sessionId,
                if (step == 1) "Agen sedang berpikir…" else "Melanjutkan langkah $step…",
                "",
                step,
                "think",
            )
            val system = systemPrompt(data, session, tools)
            val history = session.messages
            val (images, docs) = OpenAiClient.collectAttachments(history)
            val lastUser = history.lastOrNull { it.role == "user" }
            val lastImages = lastUser?.attachments?.filter { it.kind == "image" }.orEmpty()
            if (lastImages.isNotEmpty()) {
                val skipped = lastImages.filter { a ->
                    val f = File(a.path)
                    !f.isFile || f.length() > 4_000_000
                }
                if (skipped.isNotEmpty()) {
                    addNotice(
                        sessionId,
                        "Lampiran gambar dilewati (file hilang atau lebih dari 4 MB): " +
                            skipped.joinToString(", ") { it.name.ifBlank { "gambar" } },
                    )
                }
            }
            val lastHasImage = lastImages.any { a -> val f = File(a.path); f.isFile && f.length() <= 4_000_000 }
            var result: StreamResult? = null
            var lastError: Exception? = null
            var lastProvider: Provider? = null
            var assistantId = ""

            for ((i, p) in candidates.withIndex()) {
                lastProvider = p
                if (lastHasImage && !p.supportsVision) {
                    val e = ApiException(400, "Model ${p.model} ditandai tidak mendukung input gambar (vision)", false, "vision")
                    lastError = e
                    if (data.settings.autoSwitch && i < candidates.size - 1) {
                        val next = candidates[i + 1]
                        addNotice(sessionId, "⚡ ${p.name}: model tidak mendukung gambar → beralih otomatis ke ${next.name} (${next.model})")
                        continue
                    }
                    break
                }
                val providerImages = if (p.supportsVision) images else emptyMap()
                val placeholder = ChatMessage(role = "assistant", providerName = "${p.name} · ${p.model}", streaming = true)
                assistantId = placeholder.id
                addMessage(sessionId, placeholder)
                phase.value = AgentPhase(
                    sessionId,
                    if (i == 0) "Menghubungi ${p.name}…" else "Mencoba ${p.name}…",
                    p.model,
                    step,
                    "connect",
                )
                var lastEmit = 0L
                try {
                    result = OpenAiClient.streamChat(
                        p, history, system, specs, data.settings.reasoningEffort, providerImages, docs,
                    ) { c, r ->
                        val now = System.currentTimeMillis()
                        if (now - lastEmit > 70) {
                            lastEmit = now
                            updateMessage(sessionId, placeholder.id) { it.copy(content = c, reasoning = r) }
                            val thinking = r.isNotBlank() && c.isBlank()
                            phase.value = AgentPhase(
                                sessionId,
                                if (thinking) "Agen sedang berpikir…" else "Agen sedang menulis…",
                                p.model,
                                step,
                                if (thinking) "think" else "write",
                            )
                        }
                    }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    removeMessage(sessionId, placeholder.id)
                    val switchable = (e is ApiException && e.switchable) || e is IOException
                    if (data.settings.autoSwitch && switchable && i < candidates.size - 1) {
                        val next = candidates[i + 1]
                        addNotice(sessionId, "⚡ ${p.name}: ${shortReason(e)} → beralih otomatis ke ${next.name} (${next.model})")
                        continue
                    }
                    break
                }
            }

            val res = result
            if (res == null) {
                val (msg, code) = OpenAiClient.describeError(lastError ?: Exception("Permintaan gagal"))
                addMessage(
                    sessionId,
                    ChatMessage(
                        role = "assistant", isError = true, errorCode = code,
                        content = buildString {
                            append(msg)
                            if (lastProvider != null) append("\n\nProvider: ${lastProvider.name} · ${lastProvider.model}")
                        },
                    ),
                )
                return
            }

            updateMessage(sessionId, assistantId) {
                it.copy(content = res.content, reasoning = res.reasoning, toolCalls = res.toolCalls, streaming = false)
            }

            if (res.toolCalls.isEmpty()) {
                if (res.content.isNotBlank()) onReply?.invoke(res.content)
                return
            }

            for (call in res.toolCalls) {
                phase.value = AgentPhase(sessionId, "Menjalankan ${call.name}…", summarizeArgs(call.arguments), step, "tool")
                var (output, isError) = runTool(sessionId, call, tools)

                // Penjaga loop: panggilan identik yang terus gagal tidak boleh diulang tanpa akhir.
                val sig = call.name + "|" + call.arguments.hashCode()
                if (isError) {
                    val n = (failures[sig] ?: 0) + 1
                    failures[sig] = n
                    if (n >= 2) {
                        output += "\n\n[PENJAGA LOOP] Panggilan identik ini sudah gagal $n kali. Jangan ulangi dengan argumen yang sama: " +
                            "bersihkan sesi (close_binary bila ada), periksa status (health_check/binary_session), lalu ganti pendekatan atau laporkan ke pengguna."
                    }
                } else {
                    failures.remove(sig)
                }
                addMessage(
                    sessionId,
                    ChatMessage(role = "tool", content = output, toolCallId = call.id, toolName = call.name, isError = isError),
                )
                if ((failures[sig] ?: 0) >= LOOP_ABORT_AFTER) {
                    addNotice(
                        sessionId,
                        "Agen dihentikan otomatis: ${call.name} gagal $LOOP_ABORT_AFTER kali berturut-turut dengan argumen yang sama. " +
                            "Periksa tab MCP (status Bridge/REA/Ghidra) lalu kirim pesan lagi untuk melanjutkan.",
                    )
                    return
                }
            }
            phase.value = AgentPhase(sessionId, "Meninjau hasil tool…", "", step, "review")
        }
    }

    /** Ringkasan argumen tool untuk ditampilkan di indikator progres. */
    private fun summarizeArgs(raw: String): String {
        val obj = runCatching { AppJson.parseToJsonElement(raw.ifBlank { "{}" }) as? JsonObject }.getOrNull()
            ?: return raw.take(90)
        val keys = listOf("path", "pattern", "command", "url", "query", "expression")
        for (k in keys) {
            val v = (obj[k] as? JsonPrimitive)?.contentOrNull
            if (!v.isNullOrBlank()) return v.replace("\n", " ").take(90)
        }
        return raw.replace("\n", " ").take(90)
    }

    private fun shortReason(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            e is ApiException && e.code == 429 -> "rate limit / kuota habis"
            e is ApiException && e.code == 402 -> "saldo/kredit habis"
            e is ApiException && e.switchable && e.code < 500 -> "limit tercapai"
            e is ApiException && e.code >= 500 -> "server error ${e.code}"
            e is IOException -> "koneksi gagal"
            else -> m.take(80)
        }
    }

    // ---------------------------------------------------------------- tools

    private fun markAllowed(sessionId: String, key: String) {
        mapSession(sessionId) { s ->
            if (key in s.allowedTools) s else s.copy(allowedTools = s.allowedTools + key)
        }
    }

    private fun markOutside(sessionId: String) {
        mapSession(sessionId) { s -> s.copy(allowOutside = true) }
    }

    /** Nilai lama 12 (bawaan versi awal) dianggap belum diubah pengguna dan dinaikkan ke 40. */
    private fun effectiveMaxSteps(data: AppData): Int = data.settings.maxSteps.let { if (it == 12) 40 else it }

    /** Potong keluaran tool yang terlalu panjang, dengan catatan jelas agar model tahu ada yang terpotong. */
    private fun capOutput(text: String, max: Int = 24_000): String {
        if (text.length <= max) return text
        val cut = text.length - max
        return text.take(max) + "\n\n… [keluaran dipotong $cut karakter. Persempit permintaan: pakai offset/limit, path lebih spesifik, atau grep.]"
    }

    /** Hitung tool aktif agar service latar belakang menahan CPU/Wi-Fi selama tool (bisa 1–4 menit) berjalan. */
    private suspend fun runTool(sessionId: String, call: ToolCall, tools: List<AgentTool>): Pair<String, Boolean> {
        toolActive.update { it + 1 }
        try {
            return runToolInner(sessionId, call, tools)
        } finally {
            toolActive.update { (it - 1).coerceAtLeast(0) }
        }
    }

    /**
     * Ubah kegagalan tool REA/Ghidra (timeout, koneksi putus, sesi nyangkut) menjadi pesan yang jelas untuk LLM,
     * lengkap dengan langkah pemulihan (close_binary → health_check → open_binary ulang).
     */
    private fun failure(tool: AgentTool, tools: List<AgentTool>, msg: String): Pair<String, Boolean> {
        if (tool.category != "mcp" || !tool.source.equals("REA", ignoreCase = true)) return msg to true
        if (ReaToolSets.classify(msg) == ReaToolSets.Failure.OTHER) return msg to true
        val close = tools.firstOrNull { it.key.endsWith("__close_binary") }?.key
        val status = tools.firstOrNull { it.key.endsWith("__binary_session") }?.key
        return ReaToolSets.recoveryHint(tool.title, msg, close, status) to true
    }

    private suspend fun runToolInner(sessionId: String, call: ToolCall, tools: List<AgentTool>): Pair<String, Boolean> {
        val tool = tools.firstOrNull { it.key == call.name } ?: return "Tool tidak dikenal: ${call.name}" to true
        val data = store.state.value
        val session = data.sessions.firstOrNull { it.id == sessionId }

        when (Permissions.decide(tool, data, session)) {
            Decision.DENY -> {
                val why = if (session?.mode == MODE_PLAN && tool.key in WRITE_TOOL_KEYS)
                    "Mode Plan hanya boleh membaca. Minta pengguna mengubah sesi ke mode Build."
                else "Ditolak oleh permission rule."
                return why to true
            }
            Decision.ASK -> {
                when (requestApproval(sessionId, tool, call.arguments, Permissions.reason(tool, data, session))) {
                    ApprovalResult.DENY -> return "Pengguna menolak menjalankan tool ini." to true
                    ApprovalResult.ALWAYS -> markAllowed(sessionId, tool.key)
                    ApprovalResult.ALLOW_ONCE -> Unit
                }
            }
            Decision.ALLOW -> Unit
        }

        val args: JsonObject = runCatching { AppJson.parseToJsonElement(call.arguments.ifBlank { "{}" }) as? JsonObject }
            .getOrNull() ?: JsonObject(emptyMap())
        return try {
            capOutput(withTimeout(tool.timeoutMs) { tool.exec(args) }) to false
        } catch (e: OutsideAccess) {
            when (requestOutside(sessionId, e.target)) {
                ApprovalResult.DENY -> "Pengguna menolak akses di luar folder proyek." to true
                else -> {
                    markOutside(sessionId)
                    try {
                        capOutput(withTimeout(tool.timeoutMs) { tool.exec(args) }) to false
                    } catch (e2: CancellationException) {
                        throw e2
                    } catch (e2: Exception) {
                        failure(tool, tools, "Error: " + (e2.message ?: e2.toString()))
                    }
                }
            }
        } catch (e: ToolDenied) {
            (e.message ?: "Ditolak") to true
        } catch (e: TimeoutCancellationException) {
            failure(
                tool, tools,
                "Tool tidak selesai dalam ${tool.timeoutMs / 1000} detik. Coba perintah yang lebih kecil, " +
                    "atau pecah pekerjaan menjadi beberapa langkah.",
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure(tool, tools, "Error: " + (e.message ?: e.toString()))
        }
    }

    private suspend fun requestApproval(
        sessionId: String,
        tool: AgentTool,
        args: String,
        reason: String,
    ): ApprovalResult {
        val req = ApprovalRequest(com.nexus.agent.data.newId(), sessionId, tool, args, reason, deferred = CompletableDeferred())
        approval.value = req
        return try {
            req.deferred.await()
        } finally {
            if (approval.value === req) approval.value = null
        }
    }

    private suspend fun requestOutside(sessionId: String, target: String): ApprovalResult {
        val tool = AgentTool(
            key = "akses_luar_proyek", title = "Akses di luar folder proyek",
            description = "Agen ingin membaca/menulis path di luar folder proyek sesi.",
            schema = JsonObject(emptyMap()), source = "builtin", readOnly = false,
        ) { "" }
        val req = ApprovalRequest(
            com.nexus.agent.data.newId(), sessionId, tool, "{\"path\":\"${target.replace("\"", "'")}\"}",
            "Path ini berada di luar folder proyek. Izinkan untuk sesi ini agar agen bisa melanjutkan.",
            outsideFolder = true, target = target, deferred = CompletableDeferred(),
        )
        approval.value = req
        return try {
            req.deferred.await()
        } finally {
            if (approval.value === req) approval.value = null
        }
    }

    // ---------------------------------------------------------------- state helpers

    private fun mapSession(sessionId: String, block: (ChatSession) -> ChatSession) {
        store.update { d -> d.copy(sessions = d.sessions.map { if (it.id == sessionId) block(it) else it }) }
    }

    private fun addMessage(sessionId: String, m: ChatMessage) =
        mapSession(sessionId) { it.copy(messages = it.messages + m, updatedAt = System.currentTimeMillis()) }

    private fun addNotice(sessionId: String, text: String) =
        addMessage(sessionId, ChatMessage(role = "notice", content = text))

    private fun removeMessage(sessionId: String, id: String) =
        mapSession(sessionId) { s -> s.copy(messages = s.messages.filter { it.id != id }) }

    private fun updateMessage(sessionId: String, id: String, block: (ChatMessage) -> ChatMessage) =
        mapSession(sessionId) { s -> s.copy(messages = s.messages.map { if (it.id == id) block(it) else it }) }

    private fun clearStreaming(sessionId: String) =
        mapSession(sessionId) { s ->
            s.copy(
                messages = s.messages
                    .filterNot { it.streaming && it.content.isBlank() && it.toolCalls.isEmpty() }
                    .map { if (it.streaming) it.copy(streaming = false) else it },
            )
        }

    private companion object {
        /** Setelah sekian kali gagal identik berturut-turut, putaran agen dihentikan agar tidak looping. */
        const val LOOP_ABORT_AFTER = 4
    }
}
