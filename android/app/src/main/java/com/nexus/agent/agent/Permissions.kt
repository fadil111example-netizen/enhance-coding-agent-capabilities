package com.nexus.agent.agent

import com.nexus.agent.data.AppData
import com.nexus.agent.data.ChatSession
import com.nexus.agent.data.MODE_PLAN

enum class Decision { ALLOW, ASK, DENY }

enum class ApprovalResult { ALLOW_ONCE, ALWAYS, DENY }

object Permissions {
    fun globMatch(pattern: String, text: String): Boolean {
        val p = pattern.trim()
        if (p.isEmpty()) return false
        val regex = p.split("*").joinToString(".*") { Regex.escape(it) }
        return Regex(regex, RegexOption.IGNORE_CASE).matches(text)
    }

    /**
     * Urutan keputusan:
     * 1. Mode Plan: tool tulis & shell selalu ditolak, sisanya hanya baca.
     * 2. Rule `deny` selalu menang.
     * 3. "Izinkan untuk sesi ini": tool ada di daftar sesi -> boleh.
     * 4. "Auto izinkan semua" aktif -> boleh sepenuhnya (kecuali deny & Plan).
     * 5. Rule `ask` -> tanya.
     * 6. Rule `allow` -> boleh.
     * 7. Tool hanya-baca -> boleh.
     * 8. Selain itu (tulis, hapus, shell) -> selalu tanya.
     */
    fun decide(tool: AgentTool, data: AppData, session: ChatSession? = null): Decision {
        if (session?.mode == MODE_PLAN && tool.key in WRITE_TOOL_KEYS) return Decision.DENY

        val matches = data.rules.filter { it.enabled && globMatch(it.pattern, tool.key) }.map { it.action }
        if (matches.contains("deny")) return Decision.DENY

        if (session != null && tool.key in session.allowedTools) return Decision.ALLOW

        if (data.settings.autoAllowAll) return Decision.ALLOW

        if (matches.contains("ask")) return Decision.ASK
        if (matches.contains("allow")) return Decision.ALLOW

        return if (tool.readOnly) Decision.ALLOW else Decision.ASK
    }

    /** Alasan singkat untuk dialog konfirmasi. */
    fun reason(tool: AgentTool, data: AppData, session: ChatSession?): String = when {
        session?.mode == MODE_PLAN && tool.key in WRITE_TOOL_KEYS ->
            "Mode Plan hanya boleh membaca. Ubah ke mode Build untuk menulis atau menjalankan shell."
        data.rules.any { it.enabled && it.action == "ask" && globMatch(it.pattern, tool.key) } ->
            "Aturan izin Anda meminta konfirmasi untuk tool ini."
        !data.settings.autoAllowAll ->
            "Auto izinkan semua sedang mati, jadi tindakan ini selalu meminta konfirmasi."
        else -> "Tool ini memerlukan persetujuan Anda."
    }
}
