package com.nexus.agent.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File

/** Menyalin lampiran yang dipilih pengguna ke penyimpanan privat aplikasi. */
object AttachmentStore {
    private const val MAX_BYTES = 25L * 1024 * 1024

    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")

    fun dir(ctx: Context): File = File(ctx.filesDir, "attachments").also { runCatching { it.mkdirs() } }

    private fun safeName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "lampiran" }

    private fun extOf(name: String): String = name.substringAfterLast('.', "").lowercase()

    private fun mimeFor(name: String, fallback: String): String {
        if (fallback.isNotBlank() && fallback != "application/octet-stream") return fallback
        val ext = extOf(name)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: fallback.ifBlank { "application/octet-stream" }
    }

    private fun queryName(ctx: Context, uri: Uri): String? {
        return runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    /**
     * Impor satu lampiran dari [uri] menjadi [Attachment] dengan file lokal di
     * `filesDir/attachments/`. Mengembalikan null bila gagal.
     */
    fun import(ctx: Context, uri: Uri, fallbackName: String = ""): Attachment? {
        return runCatching {
            val resolver = ctx.contentResolver
            var name = queryName(ctx, uri)?.takeIf { it.isNotBlank() } ?: fallbackName.ifBlank { "lampiran" }
            if (!name.contains('.')) {
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolver.getType(uri).orEmpty())
                if (!ext.isNullOrBlank()) name = "$name.$ext"
            }
            val mime = mimeFor(name, resolver.getType(uri).orEmpty())
            val ext = extOf(name)
            val kind = if (mime.startsWith("image/") || ext in imageExt) "image" else "file"
            val id = newId()
            val target = File(dir(ctx), "$id-${safeName(name)}")
            val input = resolver.openInputStream(uri) ?: return null
            var size = 0L
            var tooBig = false
            input.use { ins ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        size += n
                        if (size > MAX_BYTES) {
                            tooBig = true
                            break
                        }
                        out.write(buf, 0, n)
                    }
                }
            }
            if (tooBig) {
                target.delete()
                return null
            }
            Attachment(
                id = id,
                name = name.take(120),
                mime = mime,
                kind = kind,
                size = size,
                path = target.absolutePath,
                uri = uri.toString(),
            )
        }.getOrNull()
    }

    /** Buat lampiran dari file lokal (mis. hasil kamera). */
    fun fromFile(ctx: Context, file: File, mime: String, kind: String = "image"): Attachment? {
        if (!file.isFile) return null
        val id = newId()
        val ext = file.extension.ifBlank { if (kind == "image") "jpg" else "bin" }
        val target = File(dir(ctx), "$id.${safeName(ext)}")
        return runCatching {
            file.inputStream().use { i -> target.outputStream().use { o -> i.copyTo(o) } }
            Attachment(
                id = id,
                name = "kamera_${id.take(6)}.$ext",
                mime = mime,
                kind = kind,
                size = target.length(),
                path = target.absolutePath,
            )
        }.getOrNull()
    }

    fun delete(a: Attachment) {
        runCatching { File(a.path).takeIf { it.isFile }?.delete() }
    }
}
