package com.nexus.agent.agent

import com.nexus.agent.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.num(key: String, def: Int): Int =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.toIntOrNull() ?: def

private fun JsonObject.flag(key: String): Boolean =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.equals("true", ignoreCase = true) == true

/** Tool file/proyek yang bekerja langsung di penyimpanan Android (butuh "Akses semua file" untuk /sdcard). */
object ProjectTools {

    /** Folder berat yang dilewati saat glob/grep/tree agar cepat & hemat memori. */
    private val skipDirs = setOf(
        ".git", "node_modules", "build", ".gradle", ".idea", ".kotlin", "dist", ".next", "__pycache__",
        ".venv", "venv", "target", "Pods", ".dart_tool", ".cxx", ".externalNativeBuild",
    )

    private val binaryExt = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "mp3", "mp4", "mkv", "avi", "mov", "wav", "ogg", "flac",
        "zip", "jar", "aar", "apk", "aab", "dex", "so", "o", "a", "class", "exe", "dll", "bin", "dat", "db", "sqlite",
        "pdf", "ttf", "otf", "woff", "woff2", "gz", "tar", "7z", "rar", "xz", "bz2", "keystore", "jks", "arsc", "odex", "vdex",
    )

    private const val MAX_READ_CHARS = 60_000

    private fun walker(base: File, maxDepth: Int = 30): Sequence<File> =
        base.walkTopDown().maxDepth(maxDepth).onEnter { it == base || it.name !in skipDirs }

    private fun looksBinary(f: File): Boolean = runCatching {
        f.inputStream().use { ins ->
            val buf = ByteArray(2048)
            val n = ins.read(buf)
            n > 0 && (0 until n).any { buf[it].toInt() == 0 }
        }
    }.getOrDefault(false)

    private fun binarySummary(f: File): String {
        val head = ByteArray(256)
        val n = f.inputStream().use { it.read(head) }.coerceAtLeast(0)
        val hex = StringBuilder()
        var i = 0
        while (i < n) {
            val end = minOf(i + 16, n)
            hex.append("%08x  ".format(i))
            for (j in i until end) hex.append("%02x ".format(head[j].toInt() and 0xff))
            for (j in end until i + 16) hex.append("   ")
            hex.append(" |")
            for (j in i until end) {
                val c = head[j].toInt() and 0xff
                hex.append(if (c in 32..126) c.toChar() else '.')
            }
            hex.append("|\n")
            i += 16
        }
        val strings = printableStrings(f, 40)
        return "Hexdump 256 byte pertama:\n$hex" +
            if (strings.isEmpty()) "" else "\nString yang terbaca (ASCII ≥6 karakter):\n" + strings.joinToString("\n")
    }

    private fun printableStrings(f: File, max: Int): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        f.inputStream().buffered().use { ins ->
            var read = 0L
            while (out.size < max && read < 4_000_000L) {
                val b = ins.read()
                if (b < 0) break
                read++
                if (b in 32..126) {
                    sb.append(b.toChar())
                } else {
                    if (sb.length >= 6) out += sb.toString().take(160)
                    sb.setLength(0)
                }
            }
            if (sb.length >= 6 && out.size < max) out += sb.toString().take(160)
        }
        return out
    }

    private fun readText(fs: ProjectFs, f: File, offset: Int, limitArg: Int): String {
        val size = f.length()
        if (size == 0L) return "${fs.display(f)} · file kosong (0 B)"
        if (looksBinary(f)) {
            return "${fs.display(f)} · FILE BINER ($size B), tidak dibaca sebagai teks.\n" + binarySummary(f)
        }
        val max = limitArg.coerceIn(20, 3000)
        val start = offset.coerceAtLeast(1)
        val countAll = size <= 30_000_000L
        val sb = StringBuilder()
        var total = 0
        var shown = 0
        var lastShown = 0
        var more = false
        f.bufferedReader().useLines { seq ->
            for (line in seq) {
                total++
                if (total < start) continue
                if (shown < max && sb.length < MAX_READ_CHARS) {
                    sb.append("%5d│ ".format(total))
                    sb.append(if (line.length > 2000) line.take(2000) + " …[baris dipotong]" else line)
                    sb.append('\n')
                    shown++
                    lastShown = total
                } else if (!countAll) {
                    more = true
                    break
                }
            }
        }
        if (total < start) return "(file hanya $total baris)"
        val header = "${fs.display(f)} · baris $start–$lastShown dari ${if (countAll) total.toString() else "?"} · $size B\n"
        val remaining = if (countAll) total > lastShown else more
        val tail = if (remaining) "\n… masih ada baris lagi. Lanjutkan dengan offset=${lastShown + 1}." else ""
        return header + sb.toString().trimEnd('\n') + tail
    }

    private fun countOcc(h: String, n: String): Int {
        var c = 0
        var i = h.indexOf(n)
        while (i >= 0) {
            c++
            i = h.indexOf(n, i + n.length)
        }
        return c
    }

    /** Cocokkan blok baris dengan mengabaikan spasi/indentasi; hanya berhasil bila tepat satu kecocokan. */
    private fun fuzzyEdit(text: String, old: String, new: String): String? {
        val lines = text.split("\n")
        val oldLines = old.replace("\r\n", "\n").trim('\n').split("\n").map { it.trim() }
        if (oldLines.all { it.isEmpty() }) return null
        val hits = mutableListOf<Int>()
        var i = 0
        while (i + oldLines.size <= lines.size) {
            var ok = true
            for (j in oldLines.indices) {
                if (lines[i + j].trim() != oldLines[j]) {
                    ok = false
                    break
                }
            }
            if (ok) hits += i
            i++
        }
        if (hits.size != 1) return null
        val s = hits[0]
        val cr = if (text.contains("\r\n")) "\r" else ""
        val newLines = new.replace("\r\n", "\n").trim('\n').split("\n").map { it + cr }
        val rebuilt = lines.subList(0, s) + newLines + lines.subList(s + oldLines.size, lines.size)
        return rebuilt.joinToString("\n")
    }

    private fun snippet(updated: String, firstLine: Int, newLineCount: Int): String {
        val lines = updated.split("\n")
        val from = (firstLine - 3).coerceAtLeast(0)
        val to = (firstLine + newLineCount + 2).coerceAtMost(lines.size)
        if (from >= to) return ""
        return (from until to).joinToString("\n") { "%5d│ %s".format(it + 1, lines[it].trimEnd('\r').take(200)) }
    }

    private fun fmtTime(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ms))

    private fun protectedTarget(fs: ProjectFs, f: File): Boolean {
        val p = f.path.trimEnd('/')
        val roots = setOf(PathUtil.primary(), "", "/storage", "/storage/emulated", "/sdcard", "/data", "/system", "/storage/self")
        return p in roots || ProjectFs.canon(fs.root).path.trimEnd('/') == p
    }

    fun build(fs: ProjectFs, sessionId: String): List<AgentTool> = listOf(
        AgentTool(
            "storage_status", "Status akses penyimpanan",
            "Memeriksa izin penyimpanan, folder proyek sesi, dan folder umum. PANGGIL INI dulu bila list_dir/read_file gagal, " +
                "terasa kosong, atau folder yang jelas ada tidak ditemukan.",
            objSchema(emptyMap(), emptyList()), "builtin", true,
        ) {
            withContext(Dispatchers.IO) { fs.statusReport() }
        },
        AgentTool(
            "set_project", "Atur folder proyek",
            "Menetapkan folder proyek sesi ini ke path absolut (mis. /storage/emulated/0/ruangkerja atau /sdcard/ruangkerja). " +
                "Setelah itu semua tool file, shell, analisis, diagnosis, dan audit bekerja di folder tersebut (mulai langkah berikutnya).",
            objSchema(
                mapOf("path" to "Path absolut folder proyek", "name" to "Nama proyek, opsional"),
                listOf("path"),
            ), "builtin", true,
        ) { args ->
            val p = PathUtil.normalize(args.str("path"))
            require(p.startsWith("/")) { "Path harus absolut, mis. /storage/emulated/0/ruangkerja" }
            val dir = File(p)
            val entries = withContext(Dispatchers.IO) { dir.list() }
            if (!dir.isDirectory || entries == null) {
                throw ToolDenied(fs.explain(dir).ifBlank { "Folder tidak dapat dibuka: $p" })
            }
            val nm = args.str("name").ifBlank { dir.name.ifBlank { "proyek" } }
            if (sessionId.isNotBlank()) {
                Graph.store.update { d ->
                    d.copy(sessions = d.sessions.map { s ->
                        if (s.id == sessionId) s.copy(projectPath = p, projectName = nm) else s
                    })
                }
            }
            "Folder proyek diatur ke $p (${entries.size} entri). Gunakan tool file pada langkah berikutnya " +
                "(list_dir, tree, analisis, read_file, grep)."
        },
        AgentTool(
            "list_dir", "Daftar folder",
            "Menampilkan isi folder. Path kosong = folder proyek. Path absolut (/sdcard/…, /storage/emulated/0/…) juga diterima. " +
                "Bila gagal, pesan error menjelaskan penyebab sebenarnya (izin, path salah) — jangan menyimpulkan 'kosong' tanpa itu.",
            objSchema(mapOf("path" to "Path folder (relatif ke proyek, atau absolut); kosong = folder proyek"), emptyList()),
            "builtin", true,
        ) { args ->
            val dir = fs.resolve(args.str("path"))
            withContext(Dispatchers.IO) {
                fs.requireDir(dir)
                val files = fs.listDir(dir)
                if (files.isEmpty()) {
                    "${fs.display(dir)} · folder ini benar-benar kosong (izin akses OK)."
                } else buildString {
                    append(fs.display(dir)).append(" · ").append(files.size).append(" entri\n")
                    files.take(500).forEach { f ->
                        append(if (f.isDirectory) "[dir]  " else "[file] ").append(f.name)
                        if (f.isFile) append("  (").append(f.length()).append(" B)")
                        append('\n')
                    }
                    if (files.size > 500) append("… dan ").append(files.size - 500).append(" entri lagi")
                }
            }
        },
        AgentTool(
            "tree", "Pohon folder",
            "Menampilkan struktur folder bertingkat sekaligus (lebih cepat daripada list_dir berulang). Melewati .git, node_modules, build.",
            objSchema(
                mapOf("path" to "Folder awal, kosong = proyek", "depth" to "Kedalaman 1-8 (default 3)"),
                emptyList(),
            ), "builtin", true,
        ) { args ->
            val dir = fs.resolve(args.str("path"))
            val depth = args.num("depth", 3).coerceIn(1, 8)
            withContext(Dispatchers.IO) {
                fs.requireDir(dir)
                val sb = StringBuilder(fs.display(dir)).append("/\n")
                var count = 0
                fun rec(d: File, level: Int, prefix: String) {
                    val kids = runCatching { fs.listDir(d) }.getOrElse {
                        sb.append(prefix).append("(tidak bisa dibuka)\n")
                        return
                    }
                    for (k in kids) {
                        if (count >= 700) return
                        count++
                        if (k.isDirectory) {
                            if (k.name in skipDirs) {
                                sb.append(prefix).append(k.name).append("/ (dilewati)\n")
                            } else {
                                sb.append(prefix).append(k.name).append("/\n")
                                if (level < depth) rec(k, level + 1, "$prefix  ")
                            }
                        } else {
                            sb.append(prefix).append(k.name).append("  (").append(k.length()).append(" B)\n")
                        }
                    }
                }
                rec(dir, 1, "  ")
                if (count >= 700) sb.append("… (dipotong di 700 entri; turunkan depth atau tentukan path lebih spesifik)")
                sb.toString().trimEnd()
            }
        },
        AgentTool(
            "file_info", "Info file",
            "Metadata sebuah path: tipe, ukuran, waktu ubah, izin baca/tulis, symlink.",
            objSchema(mapOf("path" to "Path file/folder")), "builtin", true,
        ) { args ->
            val f = fs.resolve(args.str("path"))
            withContext(Dispatchers.IO) {
                if (!f.exists()) throw ToolDenied(fs.explain(f).ifBlank { "Path tidak ada: ${fs.display(f)}" })
                buildString {
                    append("Path: ").append(f.path).append('\n')
                    append("Tipe: ").append(if (f.isDirectory) "folder" else "file").append('\n')
                    if (f.isFile) append("Ukuran: ").append(f.length()).append(" B\n")
                    else append("Entri: ").append(f.list()?.size ?: "tidak bisa dibuka").append('\n')
                    append("Diubah: ").append(fmtTime(f.lastModified())).append('\n')
                    append("Bisa dibaca: ").append(f.canRead()).append(" · Bisa ditulis: ").append(f.canWrite())
                }
            }
        },
        AgentTool(
            "read_file", "Baca file",
            "Membaca file teks (dengan nomor baris). Gunakan offset/limit untuk file besar. File biner otomatis diringkas (hexdump + strings).",
            objSchema(
                mapOf(
                    "path" to "Path file (relatif atau absolut)",
                    "offset" to "Baris awal (mulai 1), opsional",
                    "limit" to "Jumlah baris maksimum, opsional (default 800)",
                ),
                listOf("path"),
            ), "builtin", true,
        ) { args ->
            val f = fs.resolve(args.str("path"))
            withContext(Dispatchers.IO) {
                fs.requireFile(f)
                readText(fs, f, args.num("offset", 1), args.num("limit", 800))
            }
        },
        AgentTool(
            "write_file", "Tulis file",
            "Membuat atau menimpa file teks. Folder induk dibuat otomatis. Selalu kirim isi file LENGKAP.",
            objSchema(mapOf("path" to "Path file", "content" to "Isi file lengkap")), "builtin", false,
        ) { args ->
            require(args.containsKey("content")) { "Parameter content wajib diisi (isi file lengkap)." }
            val f = fs.resolve(args.str("path"))
            val content = args.str("content")
            withContext(Dispatchers.IO) {
                if (f.isDirectory) throw ToolDenied("${fs.display(f)} adalah folder, bukan file.")
                val parent = f.parentFile
                if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
                    throw ToolDenied("Tidak bisa membuat folder ${parent.path}. " + fs.explain(parent))
                }
                val existed = f.exists()
                try {
                    f.writeText(content)
                } catch (e: IOException) {
                    throw ToolDenied("Gagal menulis ${fs.display(f)}: ${e.message}. " + fs.explain(f))
                }
                if (!f.isFile || f.length() == 0L && content.isNotEmpty()) {
                    throw ToolDenied("Penulisan ke ${fs.display(f)} tidak terverifikasi. " + fs.explain(f))
                }
                "${if (existed) "Ditimpa" else "Dibuat"}: ${fs.display(f)} (${content.length} karakter, ${content.lines().size} baris)"
            }
        },
        AgentTool(
            "edit_file", "Ubah file",
            "Mengganti potongan teks di file. old_string harus unik (tambahkan konteks bila perlu) atau pakai replace_all=true. " +
                "Toleran terhadap perbedaan CRLF dan indentasi.",
            objSchema(
                mapOf(
                    "path" to "Path file",
                    "old_string" to "Teks lama yang harus cocok",
                    "new_string" to "Teks pengganti",
                    "replace_all" to "true untuk mengganti semua kemunculan (opsional)",
                ),
                listOf("path", "old_string", "new_string"),
            ), "builtin", false,
        ) { args ->
            val f = fs.resolve(args.str("path"))
            withContext(Dispatchers.IO) {
                fs.requireFile(f)
                var old = args.str("old_string")
                var new = args.str("new_string")
                require(old.isNotEmpty()) { "old_string tidak boleh kosong" }
                val text = f.readText()
                val all = args.flag("replace_all")
                var count = countOcc(text, old)
                if (count == 0 && text.contains("\r\n")) {
                    val o2 = old.replace("\r\n", "\n").replace("\n", "\r\n")
                    val c2 = countOcc(text, o2)
                    if (c2 > 0) {
                        old = o2
                        new = new.replace("\r\n", "\n").replace("\n", "\r\n")
                        count = c2
                    }
                }
                if (count == 0) {
                    val fuzzy = fuzzyEdit(text, old, new)
                        ?: run {
                            val probe = old.lines().map { it.trim() }.firstOrNull { it.length > 3 }.orEmpty()
                            val hintLine = if (probe.isEmpty()) -1 else text.lines().indexOfFirst { it.contains(probe) }
                            throw IllegalArgumentException(
                                "old_string tidak ditemukan di ${fs.display(f)}." +
                                    (if (hintLine >= 0) " Baris mirip ada di sekitar baris ${hintLine + 1}; baca ulang dengan read_file lalu salin teks persisnya." else " Baca ulang file dengan read_file dan salin teks persisnya."),
                            )
                        }
                    f.writeText(fuzzy)
                    return@withContext "Diubah: ${fs.display(f)} (cocok dengan mengabaikan spasi/indentasi)"
                }
                if (count > 1 && !all) {
                    throw IllegalArgumentException("old_string muncul $count kali. Sertakan konteks lebih banyak atau set replace_all=true.")
                }
                val firstIdx = text.indexOf(old)
                val firstLine = text.substring(0, firstIdx).count { it == '\n' }
                val updated = if (all) text.replace(old, new) else text.replaceFirst(old, new)
                f.writeText(updated)
                val diff = new.length - old.length
                "Diubah: ${fs.display(f)} ($count penggantian, ${if (diff >= 0) "+" else ""}$diff karakter)\n" +
                    snippet(updated, firstLine, new.count { it == '\n' } + 1)
            }
        },
        AgentTool(
            "make_dir", "Buat folder", "Membuat folder (beserta induknya).",
            objSchema(mapOf("path" to "Path folder")), "builtin", false,
        ) { args ->
            val d = fs.resolve(args.str("path"))
            withContext(Dispatchers.IO) {
                if (d.isDirectory) "Folder sudah ada: ${fs.display(d)}"
                else if (d.mkdirs()) "Folder dibuat: ${fs.display(d)}"
                else throw ToolDenied("Gagal membuat folder ${fs.display(d)}. " + fs.explain(d))
            }
        },
        AgentTool(
            "delete_path", "Hapus file/folder",
            "Menghapus file atau folder. Folder berisi butuh recursive=true. Akar penyimpanan & folder proyek dilindungi.",
            objSchema(
                mapOf("path" to "Path yang dihapus", "recursive" to "true untuk menghapus folder beserta isinya"),
                listOf("path"),
            ), "builtin", false,
        ) { args ->
            val f = fs.resolve(args.str("path"))
            withContext(Dispatchers.IO) {
                if (!f.exists()) throw ToolDenied(fs.explain(f).ifBlank { "Path tidak ada: ${fs.display(f)}" })
                if (protectedTarget(fs, f)) throw ToolDenied("Path ini dilindungi dan tidak boleh dihapus: ${f.path}")
                val ok = if (f.isDirectory) {
                    if (args.flag("recursive")) f.deleteRecursively()
                    else f.delete()
                } else f.delete()
                if (ok) "Terhapus: ${fs.display(f)}"
                else throw ToolDenied("Gagal menghapus ${fs.display(f)} (folder tidak kosong? gunakan recursive=true).")
            }
        },
        AgentTool(
            "move_path", "Pindah/ganti nama",
            "Memindahkan atau mengganti nama file/folder.",
            objSchema(mapOf("from" to "Path asal", "to" to "Path tujuan")), "builtin", false,
        ) { args ->
            val src = fs.resolve(args.str("from"))
            val dst = fs.resolve(args.str("to"))
            withContext(Dispatchers.IO) {
                if (!src.exists()) throw ToolDenied(fs.explain(src).ifBlank { "Asal tidak ada: ${fs.display(src)}" })
                if (protectedTarget(fs, src)) throw ToolDenied("Path asal dilindungi: ${src.path}")
                if (dst.exists()) throw ToolDenied("Tujuan sudah ada: ${fs.display(dst)}")
                dst.parentFile?.mkdirs()
                if (!src.renameTo(dst)) {
                    val copied = if (src.isDirectory) src.copyRecursively(dst, false) else runCatching { src.copyTo(dst, false); true }.getOrDefault(false)
                    if (!copied) throw ToolDenied("Gagal memindahkan ke ${fs.display(dst)}")
                    if (src.isDirectory) src.deleteRecursively() else src.delete()
                }
                "Dipindah: ${fs.display(src)} → ${fs.display(dst)}"
            }
        },
        AgentTool(
            "copy_path", "Salin file/folder",
            "Menyalin file atau folder (rekursif).",
            objSchema(mapOf("from" to "Path asal", "to" to "Path tujuan")), "builtin", false,
        ) { args ->
            val src = fs.resolve(args.str("from"))
            val dst = fs.resolve(args.str("to"))
            withContext(Dispatchers.IO) {
                if (!src.exists()) throw ToolDenied(fs.explain(src).ifBlank { "Asal tidak ada: ${fs.display(src)}" })
                if (dst.exists()) throw ToolDenied("Tujuan sudah ada: ${fs.display(dst)}")
                dst.parentFile?.mkdirs()
                val ok = if (src.isDirectory) src.copyRecursively(dst, false)
                else runCatching { src.copyTo(dst, false); true }.getOrDefault(false)
                if (ok) "Disalin: ${fs.display(src)} → ${fs.display(dst)}" else throw ToolDenied("Gagal menyalin ke ${fs.display(dst)}")
            }
        },
        AgentTool(
            "glob", "Cari file",
            "Mencari file berdasarkan pola nama, mis. \"**/*.kt\" atau \"src/**/*.json\". Mengembalikan daftar path.",
            objSchema(
                mapOf("pattern" to "Pola glob", "path" to "Sub-folder awal, opsional"),
                listOf("pattern"),
            ), "builtin", true,
        ) { args ->
            val start = fs.resolve(args.str("path"))
            val pattern = args.str("pattern").ifBlank { "**/*" }
            val regex = ToolRegistry.globToRegex(pattern)
            withContext(Dispatchers.IO) {
                val base = if (start.isDirectory) start else (start.parentFile ?: fs.root)
                fs.requireDir(base)
                val out = mutableListOf<String>()
                var visited = 0
                for (f in walker(base)) {
                    if (++visited > 150_000) break
                    if (!f.isFile) continue
                    val rel = f.relativeTo(base).path.replace(File.separatorChar, '/')
                    if (regex.matches(rel) || regex.matches(f.name)) out += fs.display(f)
                }
                if (out.isEmpty()) "Tidak ada file yang cocok dengan \"$pattern\" di ${fs.display(base)} (dipindai $visited entri)."
                else out.take(400).joinToString("\n") + if (out.size > 400) "\n… dan ${out.size - 400} file lagi" else ""
            }
        },
        AgentTool(
            "grep", "Cari teks",
            "Mencari pola (regex) di isi file. Hasil: path:baris: teks. Melewati file biner dan folder build/node_modules/.git.",
            objSchema(
                mapOf(
                    "pattern" to "Pola regex",
                    "path" to "Sub-folder awal, opsional",
                    "include" to "Filter nama file, mis. \"*.kt\" (opsional)",
                    "ignore_case" to "true untuk abaikan huruf besar/kecil (opsional)",
                    "max_results" to "Maksimum hasil (default 80)",
                ),
                listOf("pattern"),
            ), "builtin", true,
        ) { args ->
            val pattern = args.str("pattern")
            require(pattern.isNotBlank()) { "pattern kosong" }
            val re = try {
                if (args.flag("ignore_case")) Regex(pattern, RegexOption.IGNORE_CASE) else Regex(pattern)
            } catch (e: Exception) {
                throw IllegalArgumentException("Regex tidak valid: ${e.message}")
            }
            val start = fs.resolve(args.str("path"))
            val include = args.str("include")
            val incRe = if (include.isNotBlank()) ToolRegistry.globToRegex(include) else null
            val limit = args.num("max_results", 80).coerceIn(1, 500)
            withContext(Dispatchers.IO) {
                val base = if (start.isDirectory) start else (start.parentFile ?: fs.root)
                fs.requireDir(base)
                val hits = mutableListOf<String>()
                val deadline = System.nanoTime() + 25_000_000_000L
                var scanned = 0
                var timedOut = false
                outer@ for (f in walker(base)) {
                    if (System.nanoTime() > deadline) {
                        timedOut = true
                        break
                    }
                    if (!f.isFile || f.length() > 3_000_000L) continue
                    if (f.extension.lowercase() in binaryExt) continue
                    if (incRe != null && !incRe.matches(f.name)) continue
                    if (looksBinary(f)) continue
                    scanned++
                    val found = runCatching {
                        f.bufferedReader().useLines { seq ->
                            var n = 0
                            for (line in seq) {
                                n++
                                if (re.containsMatchIn(line)) {
                                    hits += "${fs.display(f)}:$n: ${line.trim().take(220)}"
                                    if (hits.size >= limit) break
                                }
                            }
                        }
                    }
                    if (found.isFailure) continue
                    if (hits.size >= limit) break@outer
                }
                val foot = "\n(dipindai $scanned file${if (timedOut) ", berhenti karena batas waktu 25 dtk — persempit path" else ""}${if (hits.size >= limit) ", hasil dibatasi $limit" else ""})"
                if (hits.isEmpty()) "Tidak ada hasil untuk \"$pattern\" (dipindai $scanned file)."
                else hits.joinToString("\n") + foot
            }
        },
    )
}
