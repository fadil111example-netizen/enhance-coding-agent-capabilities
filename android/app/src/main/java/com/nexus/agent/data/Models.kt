package com.nexus.agent.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
}

fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

const val DEFAULT_SESSION_TITLE = "Sesi baru"

const val MODE_BUILD = "build"
const val MODE_PLAN = "plan"

const val DEFAULT_SYSTEM_PROMPT =
    "Kamu adalah Nexus, agen AI yang cerdas, jujur, dan proaktif. Jawab dalam bahasa yang dipakai pengguna. " +
        "Pecah tugas kompleks menjadi langkah-langkah, gunakan tool yang tersedia bila membantu, " +
        "jelaskan hasilnya secara ringkas, dan jangan mengarang hasil tool. Minta konfirmasi sebelum tindakan berisiko."

@Serializable
data class Provider(
    val id: String = newId(),
    val name: String = "",
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val models: List<String> = emptyList(),
    val enabled: Boolean = true,
    /** Saat ini: "openai" = OpenAI Compatible (/v1/chat/completions). */
    val apiStyle: String = "openai",
    val supportsTools: Boolean = true,
    /** Kirim lampiran gambar sebagai input vision. */
    val supportsVision: Boolean = true,
)

@Serializable
data class ToolCall(
    val id: String,
    val name: String,
    val arguments: String = "{}",
)

/**
 * Lampiran pesan. Isi file disimpan di penyimpanan privat aplikasi ([path]) agar
 * JSON sesi tetap ringan; base64 dibuat saat permintaan ke model.
 */
@Serializable
data class Attachment(
    val id: String = newId(),
    val name: String = "",
    val mime: String = "application/octet-stream",
    /** image | file */
    val kind: String = "file",
    val size: Long = 0,
    val path: String = "",
    val uri: String = "",
)

@Serializable
data class ChatMessage(
    val id: String = newId(),
    /** user | assistant | tool | notice */
    val role: String,
    val content: String = "",
    val reasoning: String = "",
    val toolCalls: List<ToolCall> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    val ts: Long = System.currentTimeMillis(),
    val providerName: String? = null,
    val isError: Boolean = false,
    /** Kode penyebab error, mis. "timeout", "auth", "vision". */
    val errorCode: String = "",
    val streaming: Boolean = false,
)

@Serializable
data class ChatSession(
    val id: String = newId(),
    val title: String = DEFAULT_SESSION_TITLE,
    val messages: List<ChatMessage> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val pinned: Boolean = false,
    /** Folder proyek tempat semua tool file/shell berjalan. */
    val projectPath: String = "",
    val projectName: String = "",
    /** build = akses penuh, plan = hanya baca. */
    val mode: String = MODE_BUILD,
    /** Tool yang sudah diizinkan pengguna untuk sesi ini. */
    val allowedTools: List<String> = emptyList(),
    /** Pengguna mengizinkan agen menyentuh path di luar folder proyek untuk sesi ini. */
    val allowOutside: Boolean = false,
)

@Serializable
data class AppSettings(
    val activeProviderId: String? = null,
    val autoSwitch: Boolean = true,
    /** Bila aktif: semua tool langsung diizinkan tanpa konfirmasi. Bila mati: selalu tanya. */
    val autoAllowAll: Boolean = false,
    val backgroundWork: Boolean = false,
    val voiceEnabled: Boolean = true,
    val voiceReply: Boolean = false,
    /** auto | low | medium | high */
    val reasoningEffort: String = "auto",
    val palette: String = "aurora",
    /** system | light | dark | amoled */
    val darkMode: String = "system",
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val maxSteps: Int = 40,
    /** Jumlah maksimum tool MCP non-REA yang dikirim per langkah (mode otomatis). */
    val mcpRelevance: Int = 24,
    /** Mode default untuk sesi baru. */
    val defaultMode: String = MODE_BUILD,
    /**
     * Batas waktu (detik) satu panggilan tool MCP (connect/read/write). Minimum 300 (5 menit) karena dekompilasi
     * APK / .so lewat REA + Ghidra bisa memakan 1–4 menit.
     */
    val mcpTimeoutSec: Int = DEFAULT_MCP_TIMEOUT_SEC,
    /** compact = hanya tool RE esensial (cepat, hemat token) | full = seluruh tool REA/Ghidra. */
    val reaToolMode: String = TOOL_MODE_COMPACT,
    /** Sisipkan panduan alur kerja Reverse Engineering (APK/.so + Ghidra) otomatis bila tool REA tersedia. */
    val reBuiltinSkill: Boolean = true,
    /** Tahan CPU & Wi-Fi (WakeLock/WifiLock) selama tool berjalan agar koneksi ke Termux tidak diputus Android. */
    val keepAwakeOnTools: Boolean = true,
)

const val DEFAULT_MCP_TIMEOUT_SEC = 600
const val MIN_MCP_TIMEOUT_SEC = 300
const val TOOL_MODE_COMPACT = "compact"
const val TOOL_MODE_FULL = "full"

@Serializable
data class McpTool(
    val name: String,
    val description: String = "",
    val schema: String = "{}",
    val readOnly: Boolean = false,
)

@Serializable
data class McpServer(
    val id: String = newId(),
    val name: String = "",
    val url: String = "",
    /** Header opsional. Satu per baris: "Nama: nilai". Baris tanpa ':' dianggap token Bearer. */
    val headers: String = "",
    val enabled: Boolean = true,
    val tools: List<McpTool> = emptyList(),
    /** idle | checking | ok | error */
    val status: String = "idle",
    val error: String = "",
    val lastChecked: Long = 0,
    val isRea: Boolean = false,
    /** all = semua tool, auto = hanya yang relevan, selected = pilihan pengguna. */
    val toolPolicy: String = "",
    val selectedTools: List<String> = emptyList(),
    val lastLatency: Long = 0,
)

/** Perintah cepat yang bisa dipanggil dari kolom chat dengan mengetik "/nama". */
@Serializable
data class CustomCommand(
    val id: String = newId(),
    val name: String = "",
    val description: String = "",
    val prompt: String = "",
    val enabled: Boolean = true,
)

@Serializable
data class PermissionRule(
    val id: String = newId(),
    /** Pola nama tool, mendukung wildcard '*'. */
    val pattern: String,
    /** allow | ask | deny */
    val action: String = "ask",
    val enabled: Boolean = true,
)

@Serializable
data class Skill(
    val id: String = newId(),
    val name: String,
    val description: String = "",
    val instructions: String = "",
    val enabled: Boolean = true,
    val source: String = "custom",
)

@Serializable
data class AppData(
    val providers: List<Provider> = emptyList(),
    val sessions: List<ChatSession> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val mcpServers: List<McpServer> = emptyList(),
    val rules: List<PermissionRule> = emptyList(),
    val skills: List<Skill> = emptyList(),
    val commands: List<CustomCommand> = emptyList(),
    val reaEndpoint: String = "http://127.0.0.1:8000/mcp",
    val reaHeaders: String = "",
)

fun defaultRules(): List<PermissionRule> = listOf(
    PermissionRule(pattern = "*exec*", action = "ask"),
    PermissionRule(pattern = "*shell*", action = "ask"),
    PermissionRule(pattern = "workspace_delete", action = "ask"),
    PermissionRule(pattern = "get_datetime", action = "allow"),
    PermissionRule(pattern = "calculate", action = "allow"),
    PermissionRule(pattern = "http_get", action = "allow"),
)

fun defaultCommands(): List<CustomCommand> = listOf(
    CustomCommand(
        name = "/review",
        description = "Review kode di folder proyek",
        prompt = "Review kode di folder proyek ini. Fokus pada bug, keamanan, dan keterbacaan. " +
            "Sebutkan file dan baris yang bermasalah, lalu beri perbaikan.",
    ),
    CustomCommand(
        name = "/diagnosis",
        description = "Periksa kesehatan proyek",
        prompt = "Jalankan tool diagnosis pada folder proyek, lalu rangkum masalah yang ditemukan dan cara memperbaikinya.",
    ),
    CustomCommand(
        name = "/audit",
        description = "Audit keamanan proyek",
        prompt = "Jalankan tool audit pada folder proyek. Laporkan temuan berdasarkan tingkat bahaya dan beri langkah perbaikan.",
    ),
    CustomCommand(
        name = "/jelaskan",
        description = "Jelaskan struktur proyek",
        prompt = "Jelaskan struktur folder proyek ini: bahasa, entry point, alur utama, dan bagian yang paling penting.",
    ),
    CustomCommand(
        name = "/rapikan",
        description = "Rapikan kode tanpa mengubah perilaku",
        prompt = "Rapikan kode di folder proyek tanpa mengubah perilaku. Jelaskan setiap perubahan yang dilakukan.",
    ),
    CustomCommand(
        name = "/tes",
        description = "Susun dan jalankan pengujian",
        prompt = "Periksa apakah proyek punya pengujian. Bila belum ada, usulkan pengujian paling penting lalu buat filenya.",
    ),
)

data class SkillTemplate(val name: String, val description: String, val instructions: String)

val SkillCatalog = listOf(
    SkillTemplate(
        "Code Reviewer",
        "Review kode: bug, keamanan, performa, keterbacaan.",
        "Saat diminta review kode: 1) ringkas tujuan kode, 2) daftar bug/risiko berdasarkan tingkat keparahan, " +
            "3) beri saran perbaikan dengan potongan kode, 4) sebut hal yang sudah baik. Jangan mengarang API yang tidak ada.",
    ),
    SkillTemplate(
        "Debugger Sistematis",
        "Cari akar masalah langkah demi langkah.",
        "Saat debugging: kumpulkan gejala, buat hipotesis berurutan, uji hipotesis paling murah lebih dulu, " +
            "minta log/error persis bila perlu, dan jelaskan akar masalah sebelum memberi perbaikan.",
    ),
    SkillTemplate(
        "Peneliti Web",
        "Riset dengan tool http_get dan rangkum sumbernya.",
        "Untuk riset: gunakan tool http_get untuk membaca halaman, bandingkan minimal dua sumber bila memungkinkan, " +
            "cantumkan URL sumber, dan bedakan fakta dari opini.",
    ),
    SkillTemplate(
        "REA Reverse Engineering",
        "Analisis software yang Anda miliki izinnya memakai tool REA (MCP).",
        "Jika tool REA tersedia (prefiks REA__): mulai dari target & pertanyaan yang spesifik, pilih tool secukupnya, " +
            "kutip bukti (fungsi, modul, request jaringan) yang dikembalikan tool, sebut batas analisis dan hal yang belum diketahui. " +
            "Hanya analisis software milik sendiri atau yang diizinkan secara hukum.",
    ),
    SkillTemplate(
        "Ghidra APK & .so Reverse Engineering",
        "Alur kerja baku membedah APK dan library native (.so) memakai REA + Ghidra.",
        "Alur wajib saat membedah APK / .so (hanya software milik sendiri atau yang diizinkan):\n" +
            "1) Panggil binary_session / debian_info untuk memastikan Ghidra & Java siap. Bila ragu panggil health_check.\n" +
            "2) APK: open_binary(APK) → inspect_android_package (manifest, komponen, izin, DEX) → search_android_classes / " +
            "inspect_android_class / inspect_android_method → inspect_android_jni_bindings untuk menemukan fungsi native.\n" +
            "3) Ekstrak lib/arm64-v8a/*.so (extract_artifact atau debian_exec: unzip -o app.apk 'lib/arm64-v8a/*' -d /tmp/apk) lalu open_binary(path .so).\n" +
            "4) Native (Ghidra): binary_overview → list_procedures / list_names / list_strings / search_strings → " +
            "procedure_info + procedure_pseudo_code (dekompilasi ke C) → procedure_assembly (ARM64) → xrefs / procedure_callers / " +
            "procedure_callees → analyze_function. Mulai dari JNI_OnLoad dan fungsi Java_*.\n" +
            "5) Kutip bukti (alamat, nama fungsi, string) dan sebut batas analisis.\n" +
            "6) SELALU panggil close_binary setelah selesai atau bila sesi nyangkut, supaya RAM HP lega. Satu binary per waktu.",
    ),
    SkillTemplate(
        "Penerjemah Pro",
        "Terjemahan natural dengan menjaga nada dan istilah teknis.",
        "Saat menerjemahkan: pertahankan makna, nada, dan format (markdown/kode). Biarkan istilah teknis dan nama produk " +
            "bila lazim. Jika ambigu, beri dua alternatif singkat.",
    ),
    SkillTemplate(
        "Penulis Teknis",
        "Dokumentasi dan README yang rapi.",
        "Tulis dokumentasi dengan struktur jelas: ringkasan, prasyarat, langkah instalasi, contoh pemakaian, troubleshooting. " +
            "Gunakan kalimat pendek dan contoh yang bisa dijalankan.",
    ),
)
