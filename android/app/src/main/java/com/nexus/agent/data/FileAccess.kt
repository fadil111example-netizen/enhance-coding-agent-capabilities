package com.nexus.agent.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings

/** Helper izin "Akses semua file" (MANAGE_EXTERNAL_STORAGE). */
object FileAccess {

    fun hasAllFiles(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            // Android 8-10: izin runtime penyimpanan biasa.
            ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    /** Intent ke layar pengaturan izin akses semua file untuk aplikasi ini. */
    fun settingsIntent(ctx: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${ctx.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${ctx.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    /** Buka pengaturan; bila layar khusus tidak tersedia, jatuh ke daftar akses semua file. */
    fun openSettings(ctx: Context) {
        val first = settingsIntent(ctx)
        val ok = runCatching { ctx.startActivity(first) }.isSuccess
        if (!ok && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
}

fun hasAllFilesAccess(): Boolean = FileAccess.hasAllFiles(com.nexus.agent.Graph.app)
