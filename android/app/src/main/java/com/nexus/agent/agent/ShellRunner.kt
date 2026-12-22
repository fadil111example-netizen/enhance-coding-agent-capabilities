package com.nexus.agent.agent

import java.io.File
import java.util.concurrent.TimeUnit

/** Hasil eksekusi shell. */
data class ShellResult(val code: Int, val output: String, val timedOut: Boolean)

/**
 * Menjalankan perintah shell di folder proyek. Semua keluaran digabung dan
 * dipotong agar tidak membanjiri konteks model.
 */
object ShellRunner {

    /** Potongan perintah yang jelas merusak perangkat. */
    private val blocked = listOf(
        "mkfs", "dd if=/dev/zero", "dd of=/dev/block", ":(){", "reboot", "shutdown", "su -c",
        "pm uninstall", "settings put secure", "wipe data", "fastboot",
    )

    /** `rm` yang menyasar akar/penyimpanan utama secara utuh (bukan sub-folder proyek). */
    private val dangerousRm = Regex(
        "(?:^|[;&|\\s])rm\\s+(?:-\\S+\\s+)*(?:/|/\\*|~/?|[$]HOME/?|/sdcard/?|/sdcard/\\*|/storage/emulated/0/?|/storage/emulated/0/\\*|/storage|/system|/data|/vendor)(?:\\s|\\z|;|&|\\|)",
        RegexOption.IGNORE_CASE,
    )

    fun run(command: String, dir: File, timeoutSec: Long = 90, maxChars: Int = 12_000): ShellResult {
        val cmd = command.trim()
        require(cmd.isNotEmpty()) { "Perintah kosong" }
        val low = cmd.lowercase()
        blocked.firstOrNull { low.contains(it) }?.let {
            throw ToolDenied("Perintah diblokir demi keamanan: \"$it\"")
        }
        if (dangerousRm.containsMatchIn(low)) {
            throw ToolDenied("Perintah rm yang menyasar akar/penyimpanan utama diblokir demi keamanan. Hapus sub-folder tertentu saja.")
        }
        if (!dir.isDirectory) dir.mkdirs()

        val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        val shell = if (File("/system/bin/sh").exists()) "/system/bin/sh" else "sh"
        val pb = if (isWindows) {
            ProcessBuilder("cmd.exe", "/c", cmd)
        } else {
            // Fallback ke sh biasa bila /system/bin/sh tidak ada (mis. emulator Linux).
            ProcessBuilder(shell, "-c", cmd)
        }
        pb.directory(dir)
        pb.redirectErrorStream(true)
        pb.environment()["TERM"] = "dumb"
        pb.environment()["PWD"] = dir.absolutePath
        pb.environment()["HOME"] = dir.absolutePath
        pb.environment()["LANG"] = "C.UTF-8"
        val basePath = pb.environment()["PATH"].orEmpty()
        val extra = listOf("/system/bin", "/system/xbin", "/vendor/bin", "/apex/com.android.runtime/bin")
            .filter { it !in basePath.split(':') }
        if (extra.isNotEmpty()) pb.environment()["PATH"] = (if (basePath.isBlank()) "" else "$basePath:") + extra.joinToString(":")

        val proc = pb.start()
        proc.outputStream.close()
        val text = StringBuilder()
        var truncated = false
        val reader = proc.inputStream.bufferedReader()
        val finished = try {
            // Baca dengan batas waktu total.
            val deadline = System.currentTimeMillis() + timeoutSec * 1000
            val buf = CharArray(4096)
            while (true) {
                if (System.currentTimeMillis() > deadline) break
                if (reader.ready()) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    if (text.length < maxChars) {
                        text.append(buf, 0, minOf(n, maxChars - text.length))
                    } else {
                        truncated = true
                    }
                } else {
                    if (!proc.isAlive) break
                    Thread.sleep(25)
                }
            }
            !proc.isAlive
        } finally {
            if (proc.isAlive) {
                proc.destroy()
                if (!proc.waitFor(2, TimeUnit.SECONDS)) proc.destroyForcibly()
            }
            runCatching { reader.close() }
        }
        val code = runCatching { proc.exitValue() }.getOrDefault(-1)
        val out = buildString {
            append(text.toString().trimEnd())
            if (truncated) append("\n… (keluaran dipotong)")
            if (!finished) append("\n… (perintah dihentikan karena melebihi ${timeoutSec}s)")
        }.ifBlank { "(tanpa keluaran)" }
        return ShellResult(code, out, !finished)
    }
}
