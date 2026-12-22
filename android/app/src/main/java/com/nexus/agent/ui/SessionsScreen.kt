package com.nexus.agent.ui

import android.text.format.DateUtils
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.nexus.agent.data.ChatSession
import com.nexus.agent.data.FileAccess
import com.nexus.agent.data.MODE_BUILD
import com.nexus.agent.data.MODE_PLAN
import com.nexus.agent.data.hasAllFilesAccess
import java.io.File

@Composable
fun SessionsScreen(vm: AppViewModel, pad: PaddingValues, onOpen: (String) -> Unit) {
    val data by vm.data.collectAsState()
    val running by vm.running.collectAsState()
    var query by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<ChatSession?>(null) }
    var creating by remember { mutableStateOf(false) }

    val sessions = data.sessions
        .filter {
            query.isBlank() || it.title.contains(query, true) || it.projectName.contains(query, true) ||
                it.messages.any { m -> m.content.contains(query, true) }
        }
        .sortedWith(compareByDescending<ChatSession> { it.pinned }.thenByDescending { it.updatedAt })

    val active = data.providers.firstOrNull { it.id == data.settings.activeProviderId }
    val mcpTools = data.mcpServers.filter { it.enabled }.sumOf { it.tools.size }
    val skills = data.skills.count { it.enabled }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 12.dp,
                bottom = pad.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                HeroCard(
                    provider = active?.let { "${it.name} · ${it.model.ifBlank { "pilih model" }}" } ?: "Belum ada provider",
                    effort = data.settings.reasoningEffort,
                    mcpTools = mcpTools,
                    skills = skills,
                    autoSwitch = data.settings.autoSwitch,
                )
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Cari sesi atau proyek…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (sessions.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Rounded.ChatBubble,
                        if (query.isBlank()) "Belum ada sesi" else "Tidak ditemukan",
                        if (query.isBlank()) "Mulai sesi baru, pilih folder proyek, lalu minta agen mengerjakan sesuatu." else "Coba kata kunci lain.",
                    )
                }
            }
            items(sessions, key = { it.id }) { s ->
                SessionCard(
                    s = s,
                    isRunning = s.id in running,
                    onClick = { onOpen(s.id) },
                    onPin = { vm.togglePin(s.id) },
                    onRename = { renaming = s },
                    onDelete = { vm.deleteSession(s.id) },
                    onResetPermission = { vm.clearSessionPermissions(s.id) },
                    onAllowAll = { vm.allowAllForSession(s.id) },
                    onToggleMode = { vm.setMode(s.id, if (s.mode == MODE_PLAN) MODE_BUILD else MODE_PLAN) },
                )
            }
        }
        ExtendedFloatingActionButton(
            onClick = { creating = true },
            icon = { Icon(Icons.Rounded.Add, null) },
            text = { Text("Sesi baru", fontWeight = FontWeight.SemiBold) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = pad.calculateBottomPadding() + 16.dp),
        )
    }

    if (creating) {
        NewSessionDialog(
            vm = vm,
            onDismiss = { creating = false },
            onStart = { id ->
                creating = false
                onOpen(id)
            },
        )
    }

    renaming?.let { s ->
        var text by remember(s.id) { mutableStateOf(s.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Ganti nama sesi") },
            text = { NxTextField(text, { text = it }, "Judul") },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameSession(s.id, text)
                    renaming = null
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Batal") } },
        )
    }
}

/**
 * Dialog "Sesi baru": pilih folder proyek, path folder, nama proyek, dan opsi
 * menyalin isi proyek lain. Folder serta nama disimpan per sesi.
 */
@Composable
private fun NewSessionDialog(vm: AppViewModel, onDismiss: () -> Unit, onStart: (String) -> Unit) {
    val data by vm.data.collectAsState()
    val ctx = LocalContext.current
    var path by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(data.settings.defaultMode.ifBlank { MODE_BUILD }) }
    var copyFrom by remember { mutableStateOf<ChatSession?>(null) }
    var copyMenu by remember { mutableStateOf(false) }
    var pickingFolder by remember { mutableStateOf(false) }
    var manualPath by remember { mutableStateOf(false) }
    var accessOk by remember { mutableStateOf(hasAllFilesAccess()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { accessOk = hasAllFilesAccess() }

    val existingFolder = remember(path) { path.isNotBlank() && File(path.trim()).isDirectory }
    val sources = data.sessions.filter { it.projectPath.isNotBlank() && File(it.projectPath).isDirectory }

    if (pickingFolder) {
        FolderPickerDialog(
            initial = path,
            onDismiss = { pickingFolder = false },
            onPick = { picked ->
                path = picked
                if (name.isBlank()) name = File(picked).name
                pickingFolder = false
            },
            onRequestAccess = {
                FileAccess.openSettings(ctx)
                accessOk = hasAllFilesAccess()
            },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Sesi baru", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Pilih folder proyek", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Semua tool file dan shell agen berjalan di folder ini. Path di luarnya akan meminta izin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!accessOk) {
                    Text(
                        "Izin \"Akses semua file\" belum aktif — folder di penyimpanan bersama mungkin tidak terbaca.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(
                        onClick = {
                            FileAccess.openSettings(ctx)
                            accessOk = hasAllFilesAccess()
                        },
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Beri izin akses semua file") }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { pickingFolder = true }, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Telusuri folder")
                    }
                    TextButton(onClick = { manualPath = !manualPath }) {
                        Text(if (manualPath) "Sembunyikan path" else "Ketik path manual")
                    }
                }

                if (manualPath || path.isNotBlank()) {
                    NxTextField(
                        path,
                        {
                            path = it
                            if (name.isBlank()) runCatching { File(it.trim()).name }.getOrNull()?.let { n -> if (n.isNotBlank()) name = n }
                        },
                        "Path folder",
                        placeholder = "/storage/emulated/0/ruangkerja/proyek",
                        mono = true,
                    )
                }
                if (path.isNotBlank()) {
                    Text(
                        if (existingFolder) "Folder ditemukan." else "Folder belum ada — akan dibuat saat agen menulis file.",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (existingFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                NxTextField(name, { name = it }, "Nama proyek", placeholder = "mis. Nexus Agent Android")

                Text("Mode agen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == MODE_BUILD,
                        onClick = { mode = MODE_BUILD },
                        label = { Text("Build · akses penuh") },
                        shape = RoundedCornerShape(12.dp),
                    )
                    FilterChip(
                        selected = mode == MODE_PLAN,
                        onClick = { mode = MODE_PLAN },
                        label = { Text("Plan · hanya baca") },
                        shape = RoundedCornerShape(12.dp),
                    )
                }

                Text("Salin dari proyek lain (opsional)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Box {
                    OutlinedButton(
                        onClick = { copyMenu = true },
                        shape = RoundedCornerShape(14.dp),
                        enabled = sources.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            copyFrom?.let { it.projectName.ifBlank { File(it.projectPath).name } } ?: if (sources.isEmpty()) "Belum ada proyek lain" else "Tidak menyalin",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(16.dp))
                    }
                    DropdownMenu(expanded = copyMenu, onDismissRequest = { copyMenu = false }) {
                        DropdownMenuItem(text = { Text("Tidak menyalin") }, onClick = { copyMenu = false; copyFrom = null })
                        sources.forEach { s ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(s.projectName.ifBlank { File(s.projectPath).name }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            s.projectPath,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                                onClick = { copyMenu = false; copyFrom = s },
                            )
                        }
                    }
                }
                if (copyFrom != null) {
                    Text(
                        "Isi folder proyek sumber disalin ke folder proyek baru (kecuali build, .git, node_modules).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val id = vm.newSession(
                        projectPath = path,
                        projectName = name,
                        mode = mode,
                        copyFromSessionId = copyFrom?.id,
                    )
                    onStart(id)
                },
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Mulai")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@Composable
private fun HeroCard(provider: String, effort: String, mcpTools: Int, skills: Int, autoSwitch: Boolean) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(brandBrush())
            .padding(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    "Nexus Agent",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
            Text(
                "Agen AI multi-provider dengan folder proyek, MCP, skill, dan izin yang bisa Anda kendalikan.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroPill(provider, Modifier.weight(1f, fill = false))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroPill("Reasoning: $effort")
                HeroPill("$mcpTools MCP tool")
                HeroPill("$skills skill")
            }
            if (autoSwitch) HeroPill("⚡ Auto-switch aktif")
        }
    }
}

@Composable
private fun HeroPill(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.18f))
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SessionCard(
    s: ChatSession,
    isRunning: Boolean,
    onClick: () -> Unit,
    onPin: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onResetPermission: () -> Unit,
    onAllowAll: () -> Unit,
    onToggleMode: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val last = s.messages.lastOrNull { it.role == "assistant" || it.role == "user" }
    val cs = MaterialTheme.colorScheme
    NxCard(Modifier.animateContentSize()) {
        Row(
            Modifier
                .clickable(onClick = onClick)
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(if (s.pinned) Icons.Rounded.PushPin else Icons.Rounded.ChatBubble)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.projectPath.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (s.mode == MODE_PLAN) "PLAN" else "BUILD",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (s.mode == MODE_PLAN) cs.tertiary else cs.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(cs.surfaceContainerHighest)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            s.projectPath,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    last?.content?.replace("\n", " ")?.ifBlank { if (last?.attachments?.isNotEmpty() == true) "(lampiran)" else "…" } ?: "Belum ada pesan",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    DateUtils.getRelativeTimeSpanString(s.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() +
                        " · ${s.messages.count { it.role == "user" || it.role == "assistant" }} pesan" +
                        if (s.allowedTools.isNotEmpty()) " · ${s.allowedTools.size} tool diizinkan" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.outline,
                )
            }
            if (isRunning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Menu") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(if (s.pinned) "Lepas sematan" else "Sematkan") }, onClick = { menu = false; onPin() })
                    DropdownMenuItem(
                        text = { Text(if (s.mode == MODE_PLAN) "Ubah ke mode Build" else "Ubah ke mode Plan") },
                        onClick = { menu = false; onToggleMode() },
                    )
                    DropdownMenuItem(text = { Text("Ganti nama") }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(
                        text = { Text("Izinkan semua tool sesi ini") },
                        onClick = { menu = false; onAllowAll() },
                    )
                    DropdownMenuItem(
                        text = { Text("Reset izin sesi") },
                        onClick = { menu = false; onResetPermission() },
                    )
                    DropdownMenuItem(
                        text = { Text("Hapus", color = cs.error) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}