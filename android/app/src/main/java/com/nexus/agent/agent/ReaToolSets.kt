package com.nexus.agent.agent

/**
 * Pengetahuan khusus REA (morluto/rea) + Ghidra di sisi aplikasi:
 *  - daftar tool "Compact / Essential RE" (REA mengekspos 280+ tool; mengirim semuanya ke LLM memboroskan token),
 *  - klasifikasi tool analisis hanya-baca (REA tidak memberi annotation readOnlyHint),
 *  - prompt alur kerja membedah APK / .so,
 *  - petunjuk pemulihan bila tool Ghidra/REA error atau koneksi terputus.
 */
object ReaToolSets {

    /** Tool inti untuk alur APK → .so → Ghidra (decompile, disassembly, simbol, string, xref, manifest/DEX). */
    val ESSENTIAL: Set<String> = linkedSetOf(
        // sesi & status
        "binary_session", "open_binary", "close_binary", "reset_investigation",
        "inspect_analysis_settings", "update_analysis_settings",
        "health_check", "doctor", "rea_status",
        // ikhtisar artefak
        "binary_overview", "inspect_artifact", "extract_artifact", "inspect_binary_layout",
        "inspect_native_exports", "inspect_elf_dependencies", "inspect_binary_hardening",
        "identify_native_toolchain", "inspect_file_strings", "inspect_byte_entropy",
        "inspect_native_load_image",
        // Ghidra: simbol, string, prosedur
        "list_procedures", "list_names", "list_segments", "list_strings", "list_architectures",
        "search_procedures", "search_strings", "search_bytes", "search_instructions",
        "procedure_info", "procedure_address", "procedure_assembly", "procedure_pseudo_code",
        "procedure_callers", "procedure_callees", "procedure_references",
        "resolve_containing_procedure", "read_function_instructions", "read_bytes",
        "address_to_file_offset", "address_name", "inspect_address_context",
        // Ghidra: dekompilasi, xref, call graph
        "analyze_function", "batch_decompile", "decompile_all", "get_call_graph", "trace_call_path",
        "xrefs", "find_xrefs_to_name", "inspect_native_instruction", "resolve_native_call_targets",
        "inspect_native_api", "inspect_with_objdump", "inspect_native_data_type",
        // Android: manifest, DEX, JNI
        "inspect_android_package", "search_android_classes", "inspect_android_class",
        "inspect_android_method", "trace_android_references", "inspect_android_jni_bindings",
        "inspect_apk_signature", "decode_android_resources", "project_android_application_graph",
        "identify_flutter_build", "inspect_dart_aot",
        // panduan & bukti
        "guided_workflows", "search_guidance", "read_guidance_section", "get_evidence_bundle",
        "list_unknowns", "record_unknown",
    )

    /** Pola nama tool REA yang aman dianggap hanya-baca (analisis statis, tidak mengubah sistem). */
    private val READ_ONLY = Regex(
        "^(inspect_|list_|search_|procedure_|read_|get_|resolve_|identify_|decode_|demangle_|compare_|cluster_|match_|verify_|" +
            "find_|binary_|analyze_|batch_decompile|decompile_all|trace_|xrefs|address_|current_|next_address|prev_address|" +
            "goto_address|open_binary|close_binary|guided_workflows|project_|health_check|doctor|rea_status|debian_info|" +
            "debian_storage_check|debian_list_dir|debian_tree|debian_read_file|debian_grep|debian_glob|debian_file_info|" +
            "debian_hexdump|debian_strings)",
    )

    /** Tool yang cocok pola di atas tetapi menjalankan/mengamati program (bukan analisis statis). */
    private val RUNTIME = Regex("(native_ui|native_values|native_calls|frida|gdb|rizin_debug|adb_(install|uninstall|push|start|stop))")

    fun isReadOnly(name: String): Boolean = READ_ONLY.containsMatchIn(name) && !RUNTIME.containsMatchIn(name)

    fun isEssential(name: String): Boolean = name in ESSENTIAL || name.startsWith("debian_")

    /** Teks panduan alur kerja RE. Disisipkan ke system prompt bila tool REA tersedia. */
    const val RE_WORKFLOW_PROMPT: String =
        "\n\n# Alur kerja Reverse Engineering (APK / .so + Ghidra via REA) — WAJIB diikuti\n" +
            "Hanya untuk software milik sendiri atau yang diizinkan. Analisis berat bisa 1–4 menit per panggilan: itu NORMAL, " +
            "tunggu hasilnya, jangan memanggil ulang tool yang sama selagi belum selesai.\n" +
            "1. Inspeksi dulu struktur APK: open_binary(path APK) → inspect_android_package (manifest, izin, komponen, DEX) → " +
            "search_android_classes / inspect_android_class / inspect_android_method → inspect_android_jni_bindings (cari fungsi native).\n" +
            "2. Ekstrak/arahkan ke library native lib/arm64-v8a/*.so (extract_artifact, atau debian_exec: " +
            "`unzip -o app.apk 'lib/arm64-v8a/*' -d /tmp/apk`). Path untuk REA harus path di dalam Debian.\n" +
            "3. Native lewat Ghidra: open_binary(.so) → binary_overview → list_procedures / list_names / list_strings / search_strings → " +
            "procedure_info + procedure_pseudo_code (dekompilasi ke C) → procedure_assembly (ARM64/x86) → xrefs / procedure_callers / " +
            "procedure_callees → analyze_function. Mulai dari JNI_OnLoad dan fungsi Java_*; pakai list/search dengan limit agar keluaran kecil.\n" +
            "4. SELALU panggil close_binary setelah selesai (RAM HP terbatas). Hanya satu binary terbuka pada satu waktu; sebelum open_binary " +
            "binary lain, close_binary dulu.\n" +
            "5. Bila tool error/timeout/terputus: JANGAN mengulang panggilan identik lebih dari sekali. Panggil close_binary (abaikan errornya), " +
            "lalu binary_session / health_check untuk memeriksa Java/Ghidra, baru open_binary ulang. Jika Ghidra start-up timeout, " +
            "naikkan ghidra.startup_timeout_ms lewat update_analysis_settings atau analisis fungsi yang lebih kecil.\n" +
            "6. Kutip bukti dari tool (alamat, nama fungsi, string) dan sebutkan hal yang belum diketahui."

    enum class Failure { TIMEOUT, CONNECTION, STARTUP, CLEANUP, SESSION, OTHER }

    fun classify(error: String): Failure {
        val e = error.lowercase()
        return when {
            "cleanup_incomplete" in e || "retry_cleanup" in e -> Failure.CLEANUP
            "provider_timeout" in e || "startup_timeout" in e || "ghidra" in e && "timeout" in e -> Failure.STARTUP
            "timeout" in e || "timed out" in e || "terlalu lama" in e || "tidak selesai dalam" in e || "tidak merespons" in e -> Failure.TIMEOUT
            "connection reset" in e || "unexpected end of stream" in e || "econnreset" in e || "broken pipe" in e ||
                "koneksi" in e || "failed to connect" in e || "tidak menjawab" in e || "stream was reset" in e ||
                "canceled" in e || "rea dihentikan" in e || "rea berhenti" in e -> Failure.CONNECTION
            "no open" in e || "tidak ada binary" in e || "session" in e && ("not" in e || "tidak" in e) ||
                "not open" in e || "sesi" in e -> Failure.SESSION
            else -> Failure.OTHER
        }
    }

    /**
     * Tambahkan penjelasan pemulihan yang jelas untuk LLM. [closeKey] = nama tool close_binary yang sebenarnya dikirim
     * ke model (mis. `REA__close_binary`), null bila tidak tersedia.
     */
    fun recoveryHint(toolName: String, error: String, closeKey: String?, statusKey: String?): String {
        val close = closeKey ?: "close_binary"
        val status = statusKey ?: "binary_session"
        val kind = classify(error)
        val head = when (kind) {
            Failure.TIMEOUT -> "Panggilan tool melewati batas waktu / tidak merespons. Analisis mungkin masih berjalan di Termux atau sesi Ghidra tersangkut."
            Failure.CONNECTION -> "Koneksi ke bridge/REA terputus di tengah jalan (Termux dimatikan Android, bridge restart, atau REA crash)."
            Failure.STARTUP -> "Ghidra gagal/terlambat start (import + auto-analysis melebihi batas startup)."
            Failure.CLEANUP -> "Penutupan binary belum bersih (cleanup_incomplete)."
            Failure.SESSION -> "Sesi binary tidak ada atau sudah tertutup."
            Failure.OTHER -> "Tool mengembalikan error."
        }
        val steps = when (kind) {
            Failure.CLEANUP -> "Panggil $close lagi (tanpa snapshot_path) sampai berhasil, lalu cek $status."
            Failure.SESSION -> "Panggil $status untuk melihat status; bila tidak ada binary terbuka, jalankan open_binary dengan path Debian yang benar."
            Failure.STARTUP -> "1) Panggil $close (abaikan error). 2) Panggil health_check/$status untuk memeriksa Java 25 & Ghidra. " +
                "3) Naikkan ghidra.startup_timeout_ms via update_analysis_settings atau pilih target lebih kecil, lalu open_binary sekali lagi."
            else -> "1) Panggil $close (abaikan errornya) agar sesi yang nyangkut dibersihkan. 2) Panggil health_check atau $status. " +
                "3) open_binary ulang, lalu lanjutkan dengan permintaan yang lebih sempit (limit/offset kecil)."
        }
        return error.trimEnd() + "\n\n[PEMULIHAN · $toolName] $head\nLangkah: $steps\n" +
            "Jangan mengulang panggilan yang sama persis lebih dari 1 kali; bila pemulihan gagal, laporkan ke pengguna apa yang terjadi."
    }
}
