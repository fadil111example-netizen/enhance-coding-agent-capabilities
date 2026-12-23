package com.nexus.agent.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexus.agent.Graph
import com.nexus.agent.agent.ApprovalResult
import com.nexus.agent.agent.ProjectCopy
import com.nexus.agent.agent.ProjectFs
import com.nexus.agent.data.AppData
import com.nexus.agent.data.AppSettings
import com.nexus.agent.data.Attachment
import com.nexus.agent.data.AttachmentStore
import com.nexus.agent.data.ChatSession
import com.nexus.agent.data.CustomCommand
import com.nexus.agent.data.MODE_BUILD
import com.nexus.agent.data.McpServer
import com.nexus.agent.data.PermissionRule
import com.nexus.agent.data.Provider
import com.nexus.agent.data.Skill
import com.nexus.agent.data.newId
import com.nexus.agent.net.BridgeDoctor
import com.nexus.agent.net.Http
import com.nexus.agent.net.McpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

data class ReaStep(val label: String, val status: String = "pending", val detail: String = "")

/** Hasil "Tes koneksi" MCP untuk ditampilkan di kartu server. */
data class McpTestResult(val ok: Boolean, val latencyMs: Long, val tools: Int, val message: String)

/** Status kesehatan Nexus Bridge + REA + Java + Ghidra untuk kartu REA di tab MCP. */
data class DoctorState(
    val loading: Boolean = false,
    val doctor: BridgeDoctor? = null,
    val error: String = "",
)

class AppViewModel : ViewModel() {
    private val store = Graph.store
    private val engine = Graph.engine

    val data: StateFlow<AppData> = store.state
    val running = engine.running
    val approval = engine.approval
    val phase = engine.phase

    val reaSteps = MutableStateFlow<List<ReaStep>>(emptyList())
    val reaBusy = MutableStateFlow(false)

    /** Hasil `/doctor` bridge (indikator hijau/merah Bridge · REA · Ghidra). */
    val doctor = MutableStateFlow(DoctorState())

    /** Hasil tes MCP per id server. */
    val mcpTests = MutableStateFlow<Map<String, McpTestResult>>(emptyMap())

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    fun toast(msg: String) {
        _events.tryEmit(msg)
    }

    // ------------------------------------------------------------ sessions

    /** Sesi baru dengan folder proyek, nama proyek, dan opsi salin dari proyek lain. */
    fun newSession(
        projectPath: String = "",
        projectName: String = "",
        mode: String = data.value.settings.defaultMode.ifBlank { MODE_BUILD },
        copyFromSessionId: String? = null,
    ): String {
        val path = projectPath.trim()
        val name = projectName.trim().ifBlank { if (path.isNotBlank()) File(path).name else "" }
        val s = ChatSession(
            projectPath = path,
            projectName = name,
            mode = if (mode == "plan") "plan" else MODE_BUILD,
            title = name.ifBlank { com.nexus.agent.data.DEFAULT_SESSION_TITLE },
        )
        store.update { it.copy(sessions = listOf(s) + it.sessions) }
        if (copyFromSessionId != null) {
            val src = data.value.sessions.firstOrNull { it.id == copyFromSessionId }
            if (src != null && src.projectPath.isNotBlank() && path.isNotBlank() && src.projectPath != path) {
                viewModelScope.launch {
                    val res = withContext(Dispatchers.IO) {
                        ProjectCopy.copy(File(src.projectPath), File(path))
                    }
                    toast(res.message)
                }
            }
        }
        return s.id
    }

    fun updateSessionProject(id: String, path: String, name: String) {
        store.update { d ->
            d.copy(sessions = d.sessions.map { s ->
                if (s.id != id) s else s.copy(
                    projectPath = path.trim(),
                    projectName = name.trim().ifBlank { File(path.trim()).name },
                )
            })
        }
    }

    fun setMode(id: String, mode: String) {
        store.update { d ->
            d.copy(sessions = d.sessions.map { s -> if (s.id == id) s.copy(mode = if (mode == "plan") "plan" else MODE_BUILD) else s })
        }
    }

    /** Lupakan izin "untuk sesi ini" agar agen kembali bertanya. */
    fun clearSessionPermissions(id: String) {
        store.update { d ->
            d.copy(sessions = d.sessions.map { s ->
                if (s.id == id) s.copy(allowedTools = emptyList(), allowOutside = false) else s
            })
        }
        toast("Izin sesi direset — agen akan bertanya lagi")
    }

    /** Izinkan semua tool untuk sesi ini (tanpa mengubah pengaturan global). */
    fun allowAllForSession(id: String) {
        val data = data.value
        val keys = com.nexus.agent.agent.ToolRegistry.build(data, Graph.app, session(data, id), "")
            .map { it.key }
        store.update { d ->
            d.copy(sessions = d.sessions.map { s ->
                if (s.id == id) s.copy(allowedTools = (s.allowedTools + keys).distinct(), allowOutside = true) else s
            })
        }
        toast("Semua tool diizinkan untuk sesi ini")
    }

    private fun session(data: AppData, id: String): ChatSession? = data.sessions.firstOrNull { it.id == id }

    fun deleteSession(id: String) {
        engine.stop(id)
        store.update { d -> d.copy(sessions = d.sessions.filter { it.id != id }) }
    }

    fun clearSession(id: String) {
        engine.stop(id)
        store.update { d -> d.copy(sessions = d.sessions.map { if (it.id == id) it.copy(messages = emptyList()) else it }) }
    }

    fun clearAllSessions() {
        data.value.sessions.forEach { engine.stop(it.id) }
        store.update { it.copy(sessions = emptyList()) }
    }

    fun renameSession(id: String, title: String) {
        if (title.isBlank()) return
        store.update { d -> d.copy(sessions = d.sessions.map { if (it.id == id) it.copy(title = title.trim()) else it }) }
    }

    fun togglePin(id: String) {
        store.update { d -> d.copy(sessions = d.sessions.map { if (it.id == id) it.copy(pinned = !it.pinned) else it }) }
    }

    fun send(id: String, text: String, attachments: List<Attachment> = emptyList()) = engine.send(id, text, attachments)
    fun stop(id: String) = engine.stop(id)
    fun regenerate(id: String) = engine.regenerate(id)
    fun retry(id: String) = engine.retry(id)

    fun resolveApproval(result: ApprovalResult) {
        approval.value?.deferred?.complete(result)
    }

    // ------------------------------------------------------------ lampiran

    /**
     * Salin lampiran pilihan pengguna ke penyimpanan aplikasi lalu kirim hasilnya
     * (yang gagal dilewati). Berjalan di IO agar UI tidak tersendat.
     */
    fun importAttachments(uris: List<Uri>, onDone: (List<Attachment>) -> Unit) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val out = mutableListOf<Attachment>()
            var failed = 0
            withContext(Dispatchers.IO) {
                uris.forEach { uri ->
                    val a = AttachmentStore.import(Graph.app, uri)
                    if (a != null) out += a else failed++
                }
            }
            if (failed > 0) toast("$failed lampiran gagal dibaca (mungkin terlalu besar atau tidak dapat diakses)")
            onDone(out)
        }
    }

    /** Impor gambar hasil kamera (file sementara dari FileProvider). */
    fun importCameraImage(file: File, onDone: (Attachment?) -> Unit) {
        viewModelScope.launch {
            val a = withContext(Dispatchers.IO) { AttachmentStore.fromFile(Graph.app, file, "image/jpeg", "image") }
            runCatching { file.delete() }
            if (a == null) toast("Foto gagal disimpan sebagai lampiran")
            onDone(a)
        }
    }

    fun deleteAttachmentFile(a: Attachment) {
        viewModelScope.launch(Dispatchers.IO) { AttachmentStore.delete(a) }
    }

    // ------------------------------------------------------------ settings

    fun settings(block: (AppSettings) -> AppSettings) {
        store.update { it.copy(settings = block(it.settings)) }
    }

    // ------------------------------------------------------------ providers

    fun saveProvider(p: Provider) {
        store.update { d ->
            val exists = d.providers.any { it.id == p.id }
            val list = if (exists) d.providers.map { if (it.id == p.id) p else it } else d.providers + p
            val active = d.settings.activeProviderId
            val newActive = if (active == null || list.none { it.id == active }) p.id else active
            d.copy(providers = list, settings = d.settings.copy(activeProviderId = newActive))
        }
    }

    fun deleteProvider(id: String) {
        store.update { d ->
            val list = d.providers.filter { it.id != id }
            val active = if (d.settings.activeProviderId == id) list.firstOrNull()?.id else d.settings.activeProviderId
            d.copy(providers = list, settings = d.settings.copy(activeProviderId = active))
        }
    }

    fun setActiveProvider(id: String) = settings { it.copy(activeProviderId = id) }

    fun setProviderModel(id: String, model: String) {
        store.update { d -> d.copy(providers = d.providers.map { if (it.id == id) it.copy(model = model) else it }) }
    }

    fun toggleProvider(id: String, enabled: Boolean) {
        store.update { d -> d.copy(providers = d.providers.map { if (it.id == id) it.copy(enabled = enabled) else it }) }
    }

    fun setProviderVision(id: String, enabled: Boolean) {
        store.update { d -> d.copy(providers = d.providers.map { if (it.id == id) it.copy(supportsVision = enabled) else it }) }
    }

    // ------------------------------------------------------------ MCP

    fun saveMcp(s: McpServer) {
        store.update { d ->
            val exists = d.mcpServers.any { it.id == s.id }
            d.copy(mcpServers = if (exists) d.mcpServers.map { if (it.id == s.id) s else it } else d.mcpServers + s)
        }
        refreshMcp(s.id)
    }

    fun deleteMcp(id: String) {
        McpClient.reset(id)
        store.update { d -> d.copy(mcpServers = d.mcpServers.filter { it.id != id }) }
        mcpTests.value = mcpTests.value - id
    }

    fun toggleMcp(id: String, enabled: Boolean) {
        store.update { d -> d.copy(mcpServers = d.mcpServers.map { if (it.id == id) it.copy(enabled = enabled) else it }) }
    }

    private fun patchMcp(id: String, block: (McpServer) -> McpServer) {
        store.update { d -> d.copy(mcpServers = d.mcpServers.map { if (it.id == id) block(it) else it }) }
    }

    fun refreshMcp(id: String) {
        val server = data.value.mcpServers.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            patchMcp(id) { it.copy(status = "checking", error = "") }
            try {
                val tools = McpClient.listTools(server)
                patchMcp(id) { it.copy(status = "ok", tools = tools, error = "", lastChecked = System.currentTimeMillis()) }
            } catch (e: Exception) {
                patchMcp(id) { it.copy(status = "error", error = e.message ?: e.toString(), lastChecked = System.currentTimeMillis()) }
            }
        }
    }

    /**
     * Tes koneksi MCP: handshake, hitung tool & latensi, dan simpan hasilnya.
     * Tidak mengubah konfigurasi server.
     */
    fun testMcp(id: String) {
        val server = data.value.mcpServers.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val start = System.currentTimeMillis()
            mcpTests.value = mcpTests.value + (id to McpTestResult(false, 0, 0, "Menguji koneksi…"))
            patchMcp(id) { it.copy(status = "checking", error = "") }
            try {
                McpClient.reset(id)
                val tools = McpClient.listTools(server)
                val ms = System.currentTimeMillis() - start
                val readOnly = tools.count { it.readOnly }
                patchMcp(id) {
                    it.copy(
                        status = "ok",
                        tools = tools,
                        error = "",
                        lastChecked = System.currentTimeMillis(),
                        lastLatency = ms,
                    )
                }
                mcpTests.value = mcpTests.value + (
                    id to McpTestResult(
                        ok = true,
                        latencyMs = ms,
                        tools = tools.size,
                        message = "Berhasil dalam ${ms} ms · ${tools.size} tool ($readOnly hanya-baca)",
                    )
                    )
            } catch (e: Exception) {
                val ms = System.currentTimeMillis() - start
                val msg = e.message ?: e.toString()
                patchMcp(id) { it.copy(status = "error", error = msg, lastChecked = System.currentTimeMillis(), lastLatency = ms) }
                mcpTests.value = mcpTests.value + (
                    id to McpTestResult(false, ms, 0, "Gagal: $msg")
                    )
            }
        }
    }

    /** Kebijakan tool MCP: "" (otomatis/relevan), "all", atau "selected". */
    fun setMcpPolicy(id: String, policy: String) {
        val p = if (policy in setOf("all", "selected")) policy else ""
        patchMcp(id) { it.copy(toolPolicy = p) }
    }

    fun toggleMcpTool(id: String, toolName: String) {
        patchMcp(id) { s ->
            val next = if (toolName in s.selectedTools) s.selectedTools - toolName else s.selectedTools + toolName
            s.copy(selectedTools = next, toolPolicy = if (s.toolPolicy == "selected") "selected" else s.toolPolicy)
        }
    }

    fun selectAllMcpTools(id: String) {
        patchMcp(id) { it.copy(selectedTools = it.tools.map { t -> t.name }, toolPolicy = "selected") }
    }

    fun clearMcpTools(id: String) {
        patchMcp(id) { it.copy(selectedTools = emptyList()) }
    }

    // ------------------------------------------------------------ REA

    fun setReaEndpoint(endpoint: String, headers: String) {
        store.update { it.copy(reaEndpoint = endpoint, reaHeaders = headers) }
    }

    /** Siapkan REA: validasi -> daftarkan server MCP -> handshake -> temukan tools -> siap. */
    fun installRea(endpoint: String, headers: String) {
        if (reaBusy.value) return
        viewModelScope.launch {
            reaBusy.value = true
            setReaEndpoint(endpoint, headers)
            val steps = mutableListOf(
                ReaStep("Validasi endpoint bridge REA"),
                ReaStep("Daftarkan server MCP \"REA\""),
                ReaStep("Handshake MCP (initialize)"),
                ReaStep("Temukan tool REA (tools/list)"),
                ReaStep("REA siap dipakai agen"),
            )

            fun mark(i: Int, status: String, detail: String = "") {
                steps[i] = steps[i].copy(status = status, detail = detail)
                reaSteps.value = steps.toList()
            }
            reaSteps.value = steps.toList()
            try {
                mark(0, "running")
                val url = endpoint.trim()
                val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()
                if (!(url.startsWith("http://") || url.startsWith("https://")) || host.isNullOrBlank()) {
                    mark(0, "error", "URL harus diawali http:// atau https://, contoh http://127.0.0.1:8000/mcp")
                    return@launch
                }
                mark(0, "ok", host)

                mark(1, "running")
                val existing = data.value.mcpServers.firstOrNull { it.isRea }
                val server = (existing ?: McpServer(id = newId(), name = "REA", isRea = true))
                    .copy(url = url, headers = headers, enabled = true, status = "checking", error = "")
                store.update { d ->
                    val has = d.mcpServers.any { it.id == server.id }
                    d.copy(mcpServers = if (has) d.mcpServers.map { if (it.id == server.id) server else it } else d.mcpServers + server)
                }
                mark(1, "ok", "Tersimpan di daftar MCP")

                mark(2, "running")
                val tools = try {
                    McpClient.listTools(server)
                } catch (e: Exception) {
                    val msg = e.message ?: e.toString()
                    mark(2, "error", msg + "\nPastikan bridge berjalan (lihat langkah 2 di atas) dan perangkat bisa menjangkau alamatnya.")
                    patchMcp(server.id) { it.copy(status = "error", error = msg, lastChecked = System.currentTimeMillis()) }
                    return@launch
                }
                mark(2, "ok", "Protokol MCP tersambung")

                mark(3, "running")
                if (tools.isEmpty()) {
                    mark(3, "error", "Server tersambung tetapi tidak mengekspos tool apa pun.")
                    patchMcp(server.id) { it.copy(status = "error", error = "Tidak ada tool", tools = emptyList(), lastChecked = System.currentTimeMillis()) }
                    return@launch
                }
                patchMcp(server.id) { it.copy(status = "ok", tools = tools, error = "", lastChecked = System.currentTimeMillis()) }
                mark(3, "ok", "${tools.size} tool ditemukan")
                mark(4, "ok", "Aktifkan skill \"REA Reverse Engineering\" di tab Skill untuk panduan agen.")
                toast("REA siap: ${tools.size} tool")
                checkDoctor(url, headers)
            } finally {
                reaBusy.value = false
            }
        }
    }

    /** Periksa Bridge, Node, REA, Java, Ghidra, dan decompiler native lewat endpoint `/doctor`. */
    fun checkDoctor(endpoint: String? = null, headers: String? = null) {
        if (doctor.value.loading) return
        val d = data.value
        val existing = d.mcpServers.firstOrNull { it.isRea }
        val server = (existing ?: McpServer(id = "rea-doctor", name = "REA", isRea = true))
            .copy(url = (endpoint ?: existing?.url ?: d.reaEndpoint).trim(), headers = headers ?: existing?.headers ?: d.reaHeaders)
        viewModelScope.launch {
            doctor.value = DoctorState(loading = true, doctor = doctor.value.doctor)
            doctor.value = try {
                DoctorState(doctor = McpClient.fetchDoctor(server))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                DoctorState(error = e.message ?: e.toString())
            }
        }
    }

    /** compact = tool RE esensial saja, full = seluruh tool REA/Ghidra. */
    fun setReaToolMode(mode: String) {
        settings { it.copy(reaToolMode = mode) }
        toast(if (mode == com.nexus.agent.data.TOOL_MODE_FULL) "Mode tool: Full (semua tool REA)" else "Mode tool: Compact (tool RE esensial)")
    }

    fun removeRea() {
        data.value.mcpServers.filter { it.isRea }.forEach { deleteMcp(it.id) }
        reaSteps.value = emptyList()
    }

    // ------------------------------------------------------------ permission rules

    fun addRule(pattern: String, action: String) {
        if (pattern.isBlank()) return
        store.update { it.copy(rules = it.rules + PermissionRule(pattern = pattern.trim(), action = action)) }
    }

    fun updateRule(rule: PermissionRule) {
        store.update { d -> d.copy(rules = d.rules.map { if (it.id == rule.id) rule else it }) }
    }

    fun deleteRule(id: String) {
        store.update { d -> d.copy(rules = d.rules.filter { it.id != id }) }
    }

    // ------------------------------------------------------------ skills

    fun saveSkill(s: Skill) {
        store.update { d ->
            val exists = d.skills.any { it.id == s.id }
            d.copy(skills = if (exists) d.skills.map { if (it.id == s.id) s else it } else d.skills + s)
        }
    }

    fun toggleSkill(id: String, enabled: Boolean) {
        store.update { d -> d.copy(skills = d.skills.map { if (it.id == id) it.copy(enabled = enabled) else it }) }
    }

    fun deleteSkill(id: String) {
        store.update { d -> d.copy(skills = d.skills.filter { it.id != id }) }
    }

    fun importSkill(url: String) {
        viewModelScope.launch {
            try {
                var raw = url.trim()
                if (raw.contains("github.com") && raw.contains("/blob/")) {
                    raw = raw.replace("github.com", "raw.githubusercontent.com").replace("/blob/", "/")
                }
                val text = withContext(Dispatchers.IO) {
                    Http.client.newCall(Request.Builder().url(raw).build()).execute().use { r ->
                        if (!r.isSuccessful) error("HTTP ${r.code}")
                        r.body?.string().orEmpty()
                    }
                }
                val skill = parseSkillFile(text, raw)
                saveSkill(skill)
                toast("Skill \"${skill.name}\" diimpor")
            } catch (e: Exception) {
                toast("Gagal impor skill: ${e.message}")
            }
        }
    }

    private fun parseSkillFile(text: String, url: String): Skill {
        var name = ""
        var desc = ""
        var body = text
        if (text.startsWith("---")) {
            val end = text.indexOf("\n---", 3)
            if (end > 0) {
                text.substring(3, end).lines().forEach { l ->
                    val i = l.indexOf(':')
                    if (i > 0) {
                        val k = l.substring(0, i).trim().lowercase()
                        val v = l.substring(i + 1).trim().trim('"', '\'')
                        if (k == "name") name = v
                        if (k == "description") desc = v
                    }
                }
                body = text.substring(end + 4).trim()
            }
        }
        if (name.isBlank()) {
            name = url.substringBeforeLast('/').substringAfterLast('/').ifBlank { "Skill impor" }
        }
        return Skill(name = name, description = desc, instructions = body.take(20_000), source = url)
    }

    // ------------------------------------------------------------ custom commands

    fun saveCommand(c: CustomCommand) {
        val name = if (c.name.startsWith("/")) c.name.trim() else "/" + c.name.trim()
        val clean = c.copy(name = name.replace(" ", "-").lowercase())
        store.update { d ->
            val exists = d.commands.any { it.id == clean.id }
            d.copy(commands = if (exists) d.commands.map { if (it.id == clean.id) clean else it } else d.commands + clean)
        }
    }

    fun deleteCommand(id: String) {
        store.update { d -> d.copy(commands = d.commands.filter { it.id != id }) }
    }

    fun toggleCommand(id: String, enabled: Boolean) {
        store.update { d -> d.copy(commands = d.commands.map { if (it.id == id) it.copy(enabled = enabled) else it }) }
    }

    fun resetCommands() {
        store.update { it.copy(commands = com.nexus.agent.data.defaultCommands()) }
    }

    /** Cari command aktif yang cocok dengan awal teks (mis. "/rev"). */
    fun matchCommands(text: String): List<CustomCommand> {
        val t = text.trim()
        if (!t.startsWith("/")) return emptyList()
        val word = t.substringBefore(' ')
        return data.value.commands.filter {
            it.enabled && (word.length <= 1 || it.name.startsWith(word, true))
        }.take(8)
    }

    /** Perluas "/nama sisa teks" menjadi prompt command + sisa teks. */
    fun expandCommand(text: String): String {
        val t = text.trim()
        if (!t.startsWith("/")) return text
        val word = t.substringBefore(' ')
        val rest = t.substringAfter(' ', "").trim()
        val cmd = data.value.commands.firstOrNull { it.enabled && it.name.equals(word, true) } ?: return text
        return if (rest.isBlank()) cmd.prompt else cmd.prompt + "\n\nPermintaan tambahan pengguna: " + rest
    }

    // ------------------------------------------------------------ file access

    /** true bila folder proyek sesi bisa dibaca (folder ada). */
    fun projectExists(session: ChatSession): Boolean {
        val p = session.projectPath.trim()
        return p.isNotEmpty() && File(p).isDirectory
    }

    fun projectRoot(session: ChatSession): File = ProjectFs.rootFor(Graph.app, session.projectPath)
}