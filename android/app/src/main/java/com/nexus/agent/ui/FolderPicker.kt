package com.nexus.agent.ui

import android.os.Environment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexus.agent.data.hasAllFilesAccess
import java.io.File

/** Folder yang umum dipakai sebagai proyek di perangkat Android. */
fun commonProjectDirs(): List<File> {
    val ext = Environment.getExternalStorageDirectory()
    val candidates = listOf(
        File(ext, "ruangkerja"),
        File(ext, "Documents"),
        File(ext, "Download"),
        File(ext, "Projects"),
        File(ext, "Android"),
        ext,
    )
    return candidates.filter { it.isDirectory }.distinctBy { it.absolutePath }
}

/**
 * Dialog pemilih folder sederhana (tanpa dependensi): menelusuri folder di
 * penyimpanan perangkat, dengan pintasan ke folder umum dan tombol naik satu tingkat.
 */
@Composable
fun FolderPickerDialog(
    initial: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    onRequestAccess: () -> Unit,
) {
    val start = remember(initial) {
        val f = initial.trim().let { if (it.isEmpty()) null else File(it) }
        when {
            f != null && f.isDirectory -> f
            else -> commonProjectDirs().firstOrNull() ?: Environment.getExternalStorageDirectory()
        }
    }
    var current by remember { mutableStateOf(start) }
    val canAccess = hasAllFilesAccess()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih folder", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!canAccess) {
                    Text(
                        "Akses semua file belum aktif. Sebagian folder mungkin tidak terlihat sampai izin diberikan.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = onRequestAccess) { Text("Beri izin akses semua file") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        current.parentFile?.let { current = it }
                    }, enabled = current.parentFile != null) {
                        Icon(Icons.Rounded.ArrowUpward, "Naik")
                    }
                    Text(
                        current.absolutePath,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                val shortcuts = commonProjectDirs()
                if (shortcuts.isNotEmpty()) {
                    FlowChips(shortcuts.map { it.name }.distinct(), onClick = { name ->
                        shortcuts.firstOrNull { it.name == name }?.let { current = it }
                    })
                }
                val dirs = remember(current) {
                    runCatching {
                        current.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
                            ?.sortedBy { it.name.lowercase() } ?: emptyList()
                    }.getOrDefault(emptyList())
                }
                if (dirs.isEmpty()) {
                    Text(
                        "Tidak ada sub-folder (atau folder tidak dapat dibaca).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(dirs, key = { it.absolutePath }) { d ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { current = d }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(d.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(current.absolutePath) }) {
                Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Pilih folder ini")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
