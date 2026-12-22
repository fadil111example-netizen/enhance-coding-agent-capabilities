package com.nexus.agent.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexus.agent.data.Skill
import com.nexus.agent.data.SkillCatalog

@Composable
fun SkillsScreen(vm: AppViewModel, pad: PaddingValues) {
    val data by vm.data.collectAsState()
    var editing by remember { mutableStateOf<Skill?>(null) }
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = pad.calculateTopPadding() + 16.dp,
            bottom = pad.calculateBottomPadding() + 32.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Skill", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                Text(
                    "Instruksi khusus yang otomatis ditambahkan ke system prompt agen saat skill aktif.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = { creating = true },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Tambah skill")
                }
                OutlinedButton(
                    onClick = { importing = true },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Impor URL")
                }
            }
        }
        if (data.skills.isEmpty()) {
            item { EmptyState(Icons.Rounded.AutoAwesome, "Belum ada skill", "Tambahkan sendiri, impor SKILL.md dari URL, atau pilih dari katalog di bawah.") }
        }
        items(data.skills, key = { it.id }) { s ->
            NxCard(Modifier.animateContentSize()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Rounded.AutoAwesome)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (s.description.isNotBlank()) {
                                Text(s.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Switch(checked = s.enabled, onCheckedChange = { vm.toggleSkill(s.id, it) })
                    }
                    Text(
                        s.instructions,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row {
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { editing = s }) { Icon(Icons.Rounded.Edit, "Edit") }
                        IconButton(onClick = { vm.deleteSkill(s.id) }) { Icon(Icons.Rounded.Delete, "Hapus", tint = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        item {
            SectionTitle("Katalog skill", Icons.Rounded.AutoAwesome)
        }
        items(SkillCatalog, key = { it.name }) { t ->
            val added = data.skills.any { it.name == t.name }
            NxCard {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(t.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    AssistChip(
                        onClick = {
                            if (!added) vm.saveSkill(Skill(name = t.name, description = t.description, instructions = t.instructions, source = "katalog"))
                        },
                        label = { Text(if (added) "Ditambahkan" else "Tambah") },
                        enabled = !added,
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            }
        }
    }

    if (creating) SkillDialog(null, { creating = false }) { vm.saveSkill(it); creating = false }
    editing?.let { s -> SkillDialog(s, { editing = null }) { vm.saveSkill(it); editing = null } }
    if (importing) {
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { importing = false },
            title = { Text("Impor skill dari URL", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NxTextField(url, { url = it }, "URL SKILL.md / teks", placeholder = "https://github.com/…/SKILL.md", keyboardType = KeyboardType.Uri)
                    Text(
                        "Mendukung front-matter (name, description). Tautan GitHub /blob/ otomatis diubah ke raw.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = url.startsWith("http"), onClick = { vm.importSkill(url); importing = false }) { Text("Impor") }
            },
            dismissButton = { TextButton(onClick = { importing = false }) { Text("Batal") } },
        )
    }
}

@Composable
private fun SkillDialog(initial: Skill?, onDismiss: () -> Unit, onSave: (Skill) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var desc by remember { mutableStateOf(initial?.description ?: "") }
    var body by remember { mutableStateOf(initial?.instructions ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Tambah skill" else "Edit skill", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NxTextField(name, { name = it }, "Nama")
                NxTextField(desc, { desc = it }, "Deskripsi singkat")
                NxTextField(body, { body = it }, "Instruksi", singleLine = false, minLines = 5, placeholder = "Kapan dan bagaimana agen harus bertindak…")
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && body.isNotBlank(),
                onClick = {
                    onSave(
                        (initial ?: Skill(name = "", instructions = "")).copy(
                            name = name.trim(), description = desc.trim(), instructions = body.trim(),
                        ),
                    )
                },
            ) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
