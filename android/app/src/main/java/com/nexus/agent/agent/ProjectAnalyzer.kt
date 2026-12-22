package com.nexus.agent.agent

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Analisis statis ringan tanpa dependensi luar: struktur, diagnosis, dan audit. */
object ProjectAnalyzer {

    private val skipDirs = setOf(
        ".git", "node_modules", "build", ".gradle", ".idea", "dist", "out", ".dart_tool",
        "vendor", "target", ".next", "__pycache__", ".venv", "venv", "Pods",
    )

    private val textExt = setOf(
        "kt", "kts", "java", "xml", "json", "md", "txt", "yml", "yaml", "js", "ts", "tsx", "jsx",
        "html", "css", "scss", "py", "rb", "go", "rs", "c", "h", "cpp", "hpp", "cs", "php", "sh",
        "gradle", "properties", "toml", "ini", "cfg", "sql", "swift", "dart", "lua", "vue",
    )

    private val langByExt = mapOf(
        "kt" to "Kotlin", "kts" to "Kotlin", "java" to "Java", "py" to "Python", "js" to "JavaScript",
        "jsx" to "JavaScript", "ts" to "TypeScript", "tsx" to "TypeScript", "go" to "Go",
        "rs" to "Rust", "c" to "C", "h" to "C/C++", "cpp" to "C++", "cs" to "C#", "rb" to "Ruby",
        "php" to "PHP", "swift" to "Swift", "dart" to "Dart", "sh" to "Shell", "html" to "HTML",
        "css" to "CSS", "scss" to "SCSS", "sql" to "SQL", "vue" to "Vue", "lua" to "Lua",
    )

    private data class Stat(
        val files: Int,
        val dirs: Int,
        val bytes: Long,
        val byExt: Map<String, Int>,
        val truncated: Boolean,
    )

    private fun walk(root: File, maxFiles: Int = 4000): Stat {
        var files = 0
        var dirs = 0
        var bytes = 0L
        var truncated = false
        val byExt = mutableMapOf<String, Int>()
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            if (!dir.isDirectory) continue
            val children = dir.listFiles() ?: continue
            for (c in children) {
                if (c.isDirectory) {
                    if (c.name in skipDirs || (c.name.startsWith(".") && c.name != ".github")) continue
                    dirs++
                    stack.addLast(c)
                } else {
                    if (files >= maxFiles) {
                        truncated = true
                        break
                    }
                    files++
                    runCatching { bytes += c.length() }
                    val ext = c.name.substringAfterLast('.', "").lowercase()
                    byExt[ext] = (byExt[ext] ?: 0) + 1
                }
            }
        }
        return Stat(files, dirs, bytes, byExt.entries.sortedByDescending { it.value }.associate { it.key to it.value }, truncated)
    }

    private fun human(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        else -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
    }

    private fun textFiles(root: File, maxFiles: Int = 1200, maxBytes: Long = 400_000): List<File> {
        val out = mutableListOf<File>()
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty() && out.size < maxFiles) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (c in children) {
                if (c.isDirectory) {
                    if (c.name in skipDirs || (c.name.startsWith(".") && c.name != ".github")) continue
                    stack.addLast(c)
                } else if (c.length() <= maxBytes) {
                    val ext = c.name.substringAfterLast('.', "").lowercase()
                    if (ext in textExt) out += c
                }
            }
        }
        return out
    }

    // -------------------------------------------------------------- analisis

    fun analyze(fs: ProjectFs): String {
        val root = fs.ensureRoot()
        val st = walk(root)
        if (st.files == 0) return "Folder proyek masih kosong: ${root.absolutePath}"
        val langs = st.byExt.mapNotNull { (ext, n) -> langByExt[ext]?.let { it to n } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }.entries.sortedByDescending { it.value }
        val sb = StringBuilder()
        sb.append("Analisis folder proyek: ").append(root.absolutePath).append('\n')
        sb.append("Ukuran: ").append(human(st.bytes)).append(" · ").append(st.files).append(" file · ")
            .append(st.dirs).append(" folder\n")
        if (st.truncated) sb.append("(pemindaian dibatasi 4.000 file)\n")
        sb.append("\nBahasa utama: ").append(
            if (langs.isEmpty()) "tidak dikenali" else langs.take(4).joinToString(", ") { "${it.key} (${it.value})" },
        ).append('\n')
        sb.append("Jenis file terbanyak: ").append(
            st.byExt.entries.take(10).joinToString(", ") { (e, n) -> ".${e.ifBlank { "tanpa ekstensi" }} ×$n" },
        ).append('\n')

        val markers = listOf(
            "package.json" to "Node.js / JavaScript",
            "build.gradle.kts" to "Android/Gradle (Kotlin DSL)",
            "build.gradle" to "Gradle",
            "settings.gradle.kts" to "Gradle multi-modul",
            "pom.xml" to "Maven / Java",
            "Cargo.toml" to "Rust (Cargo)",
            "go.mod" to "Go module",
            "requirements.txt" to "Python",
            "pyproject.toml" to "Python (pyproject)",
            "pubspec.yaml" to "Flutter / Dart",
            "composer.json" to "PHP (Composer)",
            "Gemfile" to "Ruby (Bundler)",
            "Dockerfile" to "Docker",
            "AndroidManifest.xml" to "Aplikasi Android",
        )
        val found = markers.filter { m ->
            val f = File(root, m.first)
            f.exists() || runCatching { File(root, m.first).walkTopDown().take(400).any { it.name == m.first } }.getOrDefault(false)
        }
        if (found.isNotEmpty()) {
            sb.append("\nTeknologi terdeteksi:\n")
            found.forEach { sb.append("• ").append(it.second).append(" (").append(it.first).append(")\n") }
        }

        val entries = root.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))?.take(40).orEmpty()
        sb.append("\nIsi folder akar:\n")
        entries.forEach { sb.append(if (it.isDirectory) "[dir]  " else "[file] ").append(it.name).append('\n') }

        val readme = File(root, "README.md").takeIf { it.isFile }
        if (readme != null) {
            sb.append("\nRingkasan README:\n").append(readme.readText().take(1200)).append('\n')
        }
        sb.append("\nSaran langkah: buka file kunci dengan read_file, cari simbol dengan grep, lalu ubah dengan edit_file.")
        return sb.toString()
    }

    // ------------------------------------------------------------- diagnosis

    fun diagnose(fs: ProjectFs): String {
        val root = fs.ensureRoot()
        val st = walk(root)
        val issues = mutableListOf<Pair<String, String>>() // level to pesan
        val notes = mutableListOf<String>()

        if (st.files == 0) return "Diagnosis: folder proyek kosong (${root.absolutePath}). Tidak ada yang bisa diperiksa."

        // File kosong & file sangat besar & TODO.
        var empty = 0
        var huge = 0
        var todos = 0
        var conflicts = 0
        val files = textFiles(root)
        files.forEach { f ->
            if (f.length() == 0L) empty++
            if (f.length() > 2_000_000) huge++
            val t = runCatching { f.readText() }.getOrNull() ?: return@forEach
            if (Regex("\\b(TODO|FIXME|XXX|HACK)\\b").containsMatchIn(t)) todos++
            if (t.contains("<<<<<<<") && t.contains(">>>>>>>")) conflicts++
        }
        if (conflicts > 0) issues += "BAHAYA" to "$conflicts file masih berisi penanda konflik merge (<<<<<<< / >>>>>>>)."
        if (empty > 5) issues += "RINGAN" to "$empty file berukuran 0 byte — mungkin file sisa."
        if (huge > 0) issues += "SEDANG" to "$huge file sangat besar (> 2 MB) yang dibaca sebagai teks — bisa memperlambat agen."
        if (todos > 0) notes += "$todos file berisi TODO/FIXME yang belum selesai."

        // Rahasia yang mungkin bocor.
        val secretRes = listOf(
            Regex("AKIA[0-9A-Z]{16}") to "AWS access key",
            Regex("-----BEGIN (RSA|OPENSSH|EC|PGP) PRIVATE KEY-----") to "private key",
            Regex("xox[baprs]-[0-9A-Za-z-]{10,}") to "token Slack",
            Regex("ghp_[0-9A-Za-z]{30,}") to "token GitHub",
            Regex("sk-[A-Za-z0-9]{20,}") to "API key bergaya OpenAI",
        )
        val hits = mutableListOf<String>()
        files.forEach { f ->
            val t = runCatching { f.readText() }.getOrNull() ?: return@forEach
            secretRes.forEach { (re, label) ->
                if (re.containsMatchIn(t) && hits.size < 12) hits += "${fs.display(f)} → $label"
            }
        }
        if (hits.isNotEmpty()) issues += "BAHAYA" to "Kemungkinan rahasia tersimpan di file:\n  " + hits.joinToString("\n  ")

        // .gitignore untuk proyek kode.
        val gitignore = File(root, ".gitignore")
        if (gitignore.isFile) {
            val gi = gitignore.readText()
            val missing = listOf(".env", "build/", "node_modules/").filter { !gi.contains(it) }
            if (missing.isNotEmpty()) notes += ".gitignore belum memuat: ${missing.joinToString(", ")}"
        } else if (st.files > 3) {
            notes += "Belum ada .gitignore — file build/rahasia bisa ikut ter-commit."
        }

        // Berkas build yang ikut ke folder proyek.
        if (File(root, "build").isDirectory || File(root, "node_modules").isDirectory) {
            notes += "Folder build/node_modules ada di dalam proyek; pastikan tidak ikut di-commit."
        }

        // JSON tidak valid.
        val badJson = mutableListOf<String>()
        files.filter { it.name.endsWith(".json") }.take(200).forEach { f ->
            val t = runCatching { f.readText() }.getOrNull() ?: return@forEach
            val ok = runCatching { com.nexus.agent.data.AppJson.parseToJsonElement(t) }.isSuccess
            if (!ok && badJson.size < 8) badJson += fs.display(f)
        }
        if (badJson.isNotEmpty()) issues += "SEDANG" to "JSON tidak valid: ${badJson.joinToString(", ")}"

        // AndroidManifest wajib punya package/namespace bila ada folder Android.
        if (File(root, "AndroidManifest.xml").isFile) {
            notes += "AndroidManifest.xml ditemukan di akar; SDK Gradle biasanya menaruhnya di app/src/main/."
        }

        // Skor sederhana.
        val penalty = issues.map { when (it.first) { "BAHAYA" -> 30; "SEDANG" -> 12; else -> 4 } }.sum()
        val score = (100 - penalty).coerceIn(5, 100)

        val sb = StringBuilder()
        sb.append("Diagnosis folder proyek: ").append(root.absolutePath).append('\n')
        sb.append("Skor kesehatan: ").append(score).append("/100\n")
        sb.append("Dipindai: ").append(st.files).append(" file, ").append(files.size).append(" file teks diperiksa\n")
        sb.append("\nMasalah:\n")
        if (issues.isEmpty()) sb.append("• Tidak ada masalah besar yang terdeteksi.\n")
        issues.sortedBy { listOf("BAHAYA", "SEDANG", "RINGAN").indexOf(it.first) }.forEach {
            sb.append("• [").append(it.first).append("] ").append(it.second).append('\n')
        }
        if (notes.isNotEmpty()) {
            sb.append("\nCatatan:\n")
            notes.forEach { sb.append("• ").append(it).append('\n') }
        }
        sb.append("\nLangkah berikut: perbaiki temuan berurutan dari tingkat BAHAYA, lalu jalankan diagnosis lagi.")
        return sb.toString()
    }

    // ----------------------------------------------------------------- audit

    private val dangerPatterns = listOf(
        Regex("Runtime\\.getRuntime\\(\\)\\.exec|ProcessBuilder\\(") to "menjalankan proses sistem",
        Regex("\\beval\\s*\\(") to "memakai eval()",
        Regex("WebView\\s*\\(|setJavaScriptEnabled\\s*\\(\\s*true") to "WebView dengan JavaScript",
        Regex("addJavascriptInterface") to "jembatan JavaScript ke kode asli",
        Regex("TrustAllCerts|ALLOW_ALL_HOSTNAME_VERIFIER|HostnameVerifier\\s*\\{") to "mempercayai semua sertifikat (TLS tidak aman)",
        Regex("MODE_WORLD_READABLE|MODE_WORLD_WRITEABLE") to "file mode world-readable/writable",
        Regex("http://") to "URL tanpa enkripsi (http://)",
        Regex("System\\.loadLibrary|dlopen\\(") to "memuat library native",
        Regex("setAllowFileAccessFromFileURLs\\s*\\(\\s*true|setAllowUniversalAccessFromFileURLs\\s*\\(\\s*true") to "akses file lintas asal di WebView",
        Regex("android:exported\\s*=\\s*\"true\"") to "komponen Android diekspor",
        Regex("android:debuggable\\s*=\\s*\"true\"") to "aplikasi debuggable",
    )

    fun audit(fs: ProjectFs): String {
        val root = fs.ensureRoot()
        val files = textFiles(root).filter {
            it.name.endsWith(".kt") || it.name.endsWith(".java") || it.name.endsWith(".xml") ||
                it.name.endsWith(".js") || it.name.endsWith(".ts") || it.name.endsWith(".py")
        }
        if (files.isEmpty()) return "Audit: tidak ada file kode yang bisa diaudit di ${root.absolutePath}."

        val findings = mutableListOf<Triple<String, String, Int>>() // level, pesan, jumlah
        val counter = mutableMapOf<String, MutableList<String>>()
        for (f in files) {
            val text = runCatching { f.readText() }.getOrNull() ?: continue
            for ((re, label) in dangerPatterns) {
                val n = runCatching { re.findAll(text).count() }.getOrDefault(0)
                if (n > 0) counter.getOrPut(label) { mutableListOf() }.add("${fs.display(f)} ×$n")
            }
        }
        counter.forEach { (label, places) ->
            val level = when {
                label.contains("eval") || label.contains("sertifikat") || label.contains("world") -> "TINGGI"
                label.contains("proses") || label.contains("native") || label.contains("debuggable") -> "SEDANG"
                else -> "RENDAH"
            }
            findings += Triple(level, "$label — ${places.take(6).joinToString(", ")}", places.size)
        }

        // Izin Android yang berbahaya.
        val manifests = root.walkTopDown().onEnter { it.name !in skipDirs }.filter { it.name == "AndroidManifest.xml" }.take(6).toList()
        val riskyPerms = listOf(
            "READ_SMS", "RECEIVE_SMS", "READ_CONTACTS", "ACCESS_FINE_LOCATION", "RECORD_AUDIO",
            "MANAGE_EXTERNAL_STORAGE", "SYSTEM_ALERT_WINDOW", "REQUEST_INSTALL_PACKAGES", "READ_PHONE_STATE",
        )
        manifests.forEach { m ->
            val t = runCatching { m.readText() }.getOrNull() ?: return@forEach
            val used = riskyPerms.filter { t.contains(it) }
            if (used.isNotEmpty()) {
                findings += Triple("SEDANG", "Izin sensitif di ${fs.display(m)}: ${used.joinToString(", ")}", used.size)
            }
        }

        val sb = StringBuilder()
        sb.append("Audit keamanan folder proyek: ").append(root.absolutePath).append('\n')
        sb.append("File kode diperiksa: ").append(files.size).append(" · Manifest: ").append(manifests.size).append('\n')
        val score = (100 - findings.map { when (it.first) { "TINGGI" -> 25; "SEDANG" -> 10; else -> 3 } }.sum()).coerceIn(5, 100)
        sb.append("Skor keamanan: ").append(score).append("/100\n\n")
        if (findings.isEmpty()) {
            sb.append("Tidak ada pola berisiko yang terdeteksi. Tetap periksa logika bisnis & validasi input secara manual.\n")
        } else {
            sb.append("Temuan (urut dari yang paling berbahaya):\n")
            findings.sortedBy { listOf("TINGGI", "SEDANG", "RENDAH").indexOf(it.first) }.forEach {
                sb.append("• [").append(it.first).append("] ").append(it.second).append('\n')
            }
        }
        sb.append("\nHasil pemeriksaan otomatis: bukan pengganti audit manual atau pemindaian dependency (mis. Gradle/npm audit).")
        sb.append("\nWaktu pemeriksaan: ").append(SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault()).format(Date()))
        return sb.toString()
    }
}
