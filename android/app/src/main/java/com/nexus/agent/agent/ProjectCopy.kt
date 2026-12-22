package com.nexus.agent.agent

import java.io.File

/** Menyalin isi folder proyek lama ke folder proyek baru ("Salin dari proyek lain"). */
object ProjectCopy {
    private val skip = setOf(
        ".git", "build", ".gradle", ".idea", "node_modules", ".dart_tool", "dist", "out",
        "__pycache__", ".venv", "venv", ".next", "Pods", "target",
    )

    private const val MAX_FILES = 3000
    private const val MAX_BYTES = 300L * 1024 * 1024
    private const val MAX_FILE = 20L * 1024 * 1024

    data class Result(val copied: Int, val skipped: Int, val bytes: Long, val message: String)

    fun copy(from: File, to: File): Result {
        val src = runCatching { from.canonicalFile }.getOrNull() ?: from.absoluteFile
        val dst = runCatching { to.canonicalFile }.getOrNull() ?: to.absoluteFile
        if (!src.isDirectory) return Result(0, 0, 0, "Folder sumber tidak ditemukan: ${src.absolutePath}")
        if (src == dst) return Result(0, 0, 0, "Folder sumber dan tujuan sama.")
        if (dst.absolutePath.startsWith(src.absolutePath + File.separator)) {
            return Result(0, 0, 0, "Folder tujuan tidak boleh berada di dalam folder sumber.")
        }
        dst.mkdirs()
        var copied = 0
        var skipped = 0
        var bytes = 0L
        var limitHit = false
        val stack = ArrayDeque<Pair<File, File>>()
        stack.addLast(src to dst)
        while (stack.isNotEmpty()) {
            val (s, d) = stack.removeLast()
            val children = s.listFiles() ?: continue
            for (c in children) {
                if (c.isDirectory) {
                    if (c.name in skip) { skipped++; continue }
                    val target = File(d, c.name)
                    target.mkdirs()
                    stack.addLast(c to target)
                } else if (c.isFile) {
                    if (copied >= MAX_FILES || bytes >= MAX_BYTES || c.length() > MAX_FILE) {
                        skipped++
                        limitHit = true
                        continue
                    }
                    val target = File(d, c.name)
                    val ok = runCatching {
                        target.parentFile?.mkdirs()
                        c.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                    }.isSuccess
                    if (ok) {
                        copied++
                        bytes += c.length()
                    } else {
                        skipped++
                    }
                }
            }
        }
        val size = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
        }
        val msg = buildString {
            append("Disalin $copied file ($size) ke folder proyek baru.")
            if (skipped > 0) append(" $skipped item dilewati (folder build/.git atau batas ukuran).")
            if (limitHit) append(" Batas salin tercapai; salin sisanya secara manual bila perlu.")
        }
        return Result(copied, skipped, bytes, msg)
    }
}
