package com.nexus.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.nexus.agent.agent.PathUtil
import com.nexus.agent.data.ChatSession
import com.nexus.agent.data.FileAccess
import java.io.File

/**
 * Peringatan di atas chat bila folder proyek sesi tidak bisa dibaca — paling sering karena
 * izin "Akses semua file" belum diberikan. Memberi tombol langsung ke pengaturan izin.
 */
@Composable
fun StorageBanner(session: ChatSession) {
    if (session.projectPath.isBlank()) return
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }

    val path = PathUtil.normalize(session.projectPath)
    val problem = remember(path, tick) {
        val f = File(path)
        val allFiles = FileAccess.hasAllFiles(ctx)
        when {
            PathUtil.isTermuxOrLinuxPath(path) ->
                "Folder ini ada di dalam Termux/Debian — tidak bisa dibuka langsung oleh aplikasi. Gunakan tool debian_* dari bridge REA, atau salin proyek ke /sdcard."
            PathUtil.isExternal(path) && !allFiles ->
                "Izin \"Akses semua file\" belum aktif, jadi folder proyek tidak terbaca. Aktifkan agar agen bisa membaca & mengedit proyek Anda."
            !f.isDirectory -> "Folder proyek tidak ditemukan: $path. Periksa path di menu ⋮ → Atur folder proyek."
            f.list() == null -> "Folder proyek ada tetapi ditolak sistem (tidak bisa dibuka): $path"
            else -> ""
        }
    }
    if (problem.isEmpty()) return
    val needsPermission = PathUtil.isExternal(path) && !FileAccess.hasAllFiles(ctx)

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                problem,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (needsPermission) {
                TextButton(onClick = { FileAccess.openSettings(ctx) }) { Text("Izinkan akses file") }
            }
        }
    }
}
