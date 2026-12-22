package com.nexus.agent.agent

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.nexus.agent.Graph
import com.nexus.agent.data.FileAccess
import java.io.File

/** Kesalahan yang pesannya aman ditampilkan ke pengguna & model. */
open class ToolDenied(message: String) : Exception(message)

/** Tool mencoba menyentuh path di luar folder proyek tanpa izin sesi. */
class OutsideAccess(val target: String) : ToolDenied(
    "Path \"$target\" berada di luar folder proyek. Butuh izin pengguna.",
)

/** Normalisasi path penyimpanan Android (alias /sdcard, /storage/emulated/0, dll). */
object PathUtil {
    private val aliases = listOf(
        "/storage/emulated/0",
        "/storage/self/primary",
        "/storage/emulated/legacy",
        "/mnt/sdcard",
        "/mnt/shell/emulated/0",
        "/mnt/runtime/default/emulated/0",
        "/mnt/runtime/write/emulated/0",
        "/mnt/runtime/read/emulated/0",
        "/mnt/user/0/primary",
        "/sdcard",
        "/data/media/0",
    )

    /** Akar penyimpanan utama perangkat, biasanya /storage/emulated/0. */
    fun primary(): String {
        val p = runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrNull()
        return if (p.isNullOrBlank()) "/storage/emulated/0" else p
    }

    /**
     * Bersihkan path dari pengguna/model: buang tanda kutip & `file://`, samakan semua alias
     * penyimpanan internal ke satu bentuk, dan buang garis miring di ujung.
     */
    fun normalize(raw: String): String {
        var p = raw.trim().trim('"', '\'', '`').trim()
        if (p.isEmpty()) return ""
        if (p.startsWith("file://")) p = Uri.decode(p.removePrefix("file://"))
        if (p.startsWith("storage/emulated/") || p.startsWith("storage/self/") || p == "sdcard" ||
            p.startsWith("sdcard/") || p.startsWith("mnt/sdcard")
        ) {
            p = "/$p"
        }
        for (a in aliases) {
            if (p == a) {
                p = primary()
                break
            }
            if (p.startsWith("$a/")) {
                p = primary() + p.substring(a.length)
                break
            }
        }
        while (p.length > 1 && p.endsWith("/")) p = p.dropLast(1)
        return p
    }

    fun isExternal(path: String): Boolean = path.startsWith(primary()) || path.startsWith("/storage/")

    /** Path yang hidup di dalam Termux / distro proot Debian (tidak terlihat oleh aplikasi lain). */
    fun isTermuxOrLinuxPath(path: String): Boolean =
        path.startsWith("/data/data/com.termux") || path.startsWith("/data/user/0/com.termux") ||
            path == "/home" || path.startsWith("/home/") || path == "/root" || path.startsWith("/root/") ||
            path.startsWith("/opt/")
}

/**
 * Semua akses file agen melewati kelas ini. Folder proyek sesi menjadi akar;
 * path di luar akar hanya boleh bila pengguna mengizinkannya untuk sesi itu.
 *
 * Penting: kelas ini TIDAK PERNAH diam-diam berpindah ke folder lain. Bila folder tidak bisa dibaca,
 * penyebab sebenarnya (izin belum diberikan, path salah, dll.) dilaporkan lewat [explain].
 */
class ProjectFs(
    private val ctx: Context,
    val root: File,
    private val allowOutsideInitial: Boolean,
    private val sessionId: String = "",
) {
    companion object {
        fun sandbox(ctx: Context): File = File(ctx.filesDir, "workspace").also { it.mkdirs() }

        /** Folder proyek berdasarkan path yang dipilih pengguna; kosong = sandbox aplikasi. */
        fun rootFor(ctx: Context, rawPath: String): File {
            val p = PathUtil.normalize(rawPath)
            return if (p.isEmpty()) sandbox(ctx) else File(p)
        }

        fun canon(f: File): File = runCatching { f.canonicalFile }.getOrDefault(f.absoluteFile)

        fun isOutside(root: File, other: File): Boolean {
            val r = canon(root).path.trimEnd('/')
            val o = canon(other).path.trimEnd('/')
            return o != r && !o.startsWith("$r/")
        }
    }

    private val canonRoot: String by lazy { canon(root).path }

    /** true bila sesi belum punya folder proyek (memakai sandbox internal aplikasi). */
    val isSandbox: Boolean by lazy { canonRoot == canon(sandbox(ctx)).path }

    /** Izin keluar-folder dibaca ulang dari penyimpanan, supaya persetujuan di tengah langkah langsung berlaku. */
    private fun outsideAllowed(): Boolean {
        if (allowOutsideInitial) return true
        if (sessionId.isBlank()) return false
        return runCatching {
            Graph.store.state.value.sessions.firstOrNull { it.id == sessionId }?.allowOutside == true
        }.getOrDefault(false)
    }

    /**
     * Ubah path relatif/absolut menjadi File. Bila di luar folder proyek dan
     * izin belum ada, lempar [OutsideAccess] agar agen meminta izin.
     */
    fun resolve(path: String): File {
        val p = PathUtil.normalize(path)
        val f = when {
            p.isEmpty() -> root
            p.startsWith("/") -> File(p)
            else -> File(root, p)
        }
        val out = canon(f)
        if (isOutside(root, out) && !outsideAllowed()) throw OutsideAccess(out.path)
        return out
    }

    fun display(f: File): String {
        val a = canon(f).path
        val r = canonRoot.trimEnd('/')
        return when {
            a == r || a == canonRoot -> "."
            a.startsWith("$r/") -> a.substring(r.length + 1)
            else -> a
        }
    }

    /** Folder proyek harus ada & terbaca; bila tidak, lempar penjelasan yang akurat. */
    fun ensureRoot(): File {
        if (root.isDirectory) return root
        if (isSandbox) {
            root.mkdirs()
            return root
        }
        throw ToolDenied(
            "Folder proyek tidak dapat diakses: ${root.path}. " +
                explain(root).ifBlank { "Periksa path folder proyek di sesi ini." },
        )
    }

    /** Untuk tool analisis: butuh folder proyek sungguhan, bukan sandbox kosong. */
    fun requireProject(): File {
        val r = ensureRoot()
        if (isSandbox) {
            throw ToolDenied(
                "Sesi ini belum punya folder proyek. Minta pengguna memilih folder (ikon folder di chat), " +
                    "atau panggil tool set_project dengan path absolut, mis. /storage/emulated/0/ruangkerja.",
            )
        }
        return r
    }

    fun listDir(dir: File): List<File> {
        val arr = dir.listFiles()
        if (arr == null) {
            throw ToolDenied(
                explain(dir).ifBlank { "Folder tidak bisa dibaca (OS menolak membuka ${dir.path})." },
            )
        }
        return arr.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    fun requireDir(dir: File): File {
        if (dir.isDirectory) return dir
        throw ToolDenied(
            explain(dir).ifBlank {
                if (dir.isFile) "Ini file, bukan folder: ${display(dir)}. Gunakan read_file."
                else "Folder tidak ditemukan: ${display(dir)}"
            },
        )
    }

    fun requireFile(f: File): File {
        if (f.isFile) return f
        throw ToolDenied(
            explain(f).ifBlank {
                if (f.isDirectory) "Ini folder, bukan file: ${display(f)}. Gunakan list_dir."
                else "File tidak ditemukan: ${display(f)}"
            },
        )
    }

    /**
     * Jelaskan MENGAPA [target] tidak bisa diakses. Mengembalikan "" bila tidak ada masalah yang dikenali.
     * Pesan ini ditujukan ke model agar ia tidak menyimpulkan "folder kosong" secara keliru.
     */
    fun explain(target: File): String {
        val path = target.path
        if (PathUtil.isTermuxOrLinuxPath(path)) {
            return "Path \"$path\" berada di dalam Termux / Debian proot. Aplikasi Android tidak bisa membukanya langsung " +
                "(penyimpanan Termux bersifat privat). Untuk file di Debian gunakan tool dari server REA/bridge (MCP, mis. debian_*), " +
                "atau salin proyek ke /sdcard lalu pilih folder itu."
        }
        if (PathUtil.isExternal(path) && !FileAccess.hasAllFiles(ctx)) {
            return "IZIN BELUM DIBERIKAN: Android memblokir akses penyimpanan karena \"Akses semua file\" belum aktif untuk Nexus Agent, " +
                "sehingga folder tampak kosong/tidak ada padahal sebenarnya ada. Ini BUKAN berarti proyek kosong. " +
                "Minta pengguna membuka Pengaturan Nexus → Akses file → Izinkan, atau Pengaturan HP → Aplikasi → Nexus Agent → " +
                "Izin → File dan media → \"Izinkan mengelola semua file\", lalu ulangi."
        }
        if (path.contains("/Android/data") || path.contains("/Android/obb")) {
            return "Android 11+ memblokir folder /Android/data dan /Android/obb milik aplikasi lain, " +
                "bahkan dengan Akses semua file. Salin file ke folder biasa (mis. /sdcard/ruangkerja) lalu coba lagi."
        }
        if (!target.exists()) {
            val sb = StringBuilder("Path tidak ada: $path.")
            var anc: File? = target.parentFile
            while (anc != null && !anc.exists()) anc = anc.parentFile
            if (anc != null) {
                val names = anc.list()?.sorted()?.take(40)
                sb.append(" Folder terdekat yang ada: ").append(anc.path)
                if (names != null) {
                    sb.append(" berisi: ").append(if (names.isEmpty()) "(kosong)" else names.joinToString(", "))
                    sb.append(". Periksa huruf besar/kecil & ejaan nama.")
                }
            }
            return sb.toString()
        }
        if (!target.canRead()) {
            return "Path ada tetapi tidak bisa dibaca (ditolak sistem operasi): $path."
        }
        return ""
    }

    /** Ringkasan kondisi akses untuk tool storage_status & dialog UI. */
    fun statusReport(): String {
        val sb = StringBuilder()
        val all = FileAccess.hasAllFiles(ctx)
        sb.append("Izin Akses semua file: ").append(if (all) "AKTIF ✅" else "TIDAK AKTIF ❌ (folder di /sdcard akan tampak kosong/tidak ada)").append('\n')
        val prim = File(PathUtil.primary())
        sb.append("Penyimpanan utama: ").append(prim.path)
            .append(" · ada=").append(prim.exists()).append(" · bisa dibaca=").append(prim.canRead())
            .append(" · entri=").append(prim.list()?.size ?: "tidak bisa dibuka").append('\n')
        sb.append("Alias dianggap sama: /sdcard, /storage/emulated/0, /storage/self/primary\n")
        if (isSandbox) {
            sb.append("Folder proyek sesi: (belum dipilih; memakai sandbox internal aplikasi)\n")
        } else {
            sb.append("Folder proyek sesi: ").append(root.path)
                .append(" · ada=").append(root.exists()).append(" · folder=").append(root.isDirectory)
                .append(" · bisa dibaca=").append(root.canRead())
                .append(" · entri=").append(root.list()?.size ?: "tidak bisa dibuka").append('\n')
            val why = explain(root)
            if (why.isNotBlank()) sb.append("Masalah: ").append(why).append('\n')
        }
        val common = listOf("ruangkerja", "Download", "Documents", "Projects", "DCIM")
        val found = common.mapNotNull { n ->
            val f = File(prim, n)
            if (f.isDirectory) "$n (${f.list()?.size ?: "?"} entri)" else null
        }
        if (found.isNotEmpty()) sb.append("Folder umum di penyimpanan: ").append(found.joinToString(", ")).append('\n')
        return sb.toString().trimEnd()
    }
}
