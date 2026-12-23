package com.nexus.agent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.nexus.agent.agent.ToolRegistry
import com.nexus.agent.data.CustomCommand
import com.nexus.agent.data.DEFAULT_MCP_TIMEOUT_SEC
import com.nexus.agent.data.MIN_MCP_TIMEOUT_SEC
import com.nexus.agent.data.TOOL_MODE_COMPACT
import com.nexus.agent.data.TOOL_MODE_FULL
import com.nexus.agent.data.FileAccess
import com.nexus.agent.data.MODE_BUILD
import com.nexus.agent.data.MODE_PLAN
import com.nexus.agent.data.hasAllFilesAccess

@Composable
fun SettingsScreen(vm: AppViewModel, pad: PaddingValues) {
    val data by vm.data.collectAsState()
    val s = data.settings
    val ctx = LocalContext.current
    var addRule by remember { mutableStateOf(false) }
    var editPrompt by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var editCommand by remember { mutableStateOf<CustomCommand?>(null) }
    var newCommand by remember { mutableStateOf(false) }
    var accessOk by remember { mutableStateOf(hasAllFilesAccess()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { accessOk = hasAllFilesAccess() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = pad.calculateTopPadding() + 16.dp,
            bottom = pad.calculateBottomPadding() + 32.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text("Pengaturan", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
        }

        // ------------------------------------------------ agen
        item { SectionTitle("Agen", Icons.Rounded.Psychology) }
        item {
            NxCard {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Rounded.Psychology)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Reasoning effort", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Auto = tidak mengirim parameter. Low/Medium/High dikirim sebagai reasoning_effort.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        ChipRow(
                            listOf("auto" to "Auto", "low" to "Low", "medium" to "Medium", "high" to "High"),
                            s.reasoningEffort,
                        ) { v -> vm.settings { it.copy(reasoningEffort = v) } }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchRow(
                        "Auto switch saat limit",
                        "Jika provider kena limit/kuota/server error, otomatis pindah ke provider aktif berikutnya.",
                        s.autoSwitch, Icons.Rounded.SwapHoriz,
                    ) { v -> vm.settings { it.copy(autoSwitch = v) } }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Rounded.Tune)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Maksimum langkah agen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Batas putaran tool-calling per permintaan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        ChipRow(
                            listOf("10" to "10", "25" to "25", "40" to "40", "80" to "80", "150" to "150"),
                            s.maxSteps.toString(),
                        ) { v -> vm.settings { it.copy(maxSteps = v.toInt()) } }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { editPrompt = true }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconBadge(Icons.Rounded.Edit)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("System prompt", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                s.systemPrompt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Rounded.Tune)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Mode sesi baru", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Build = akses penuh (baca, tulis, shell). Plan = hanya membaca, tanpa mengubah file.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        ChipRow(
                            listOf(MODE_BUILD to "Build", MODE_PLAN to "Plan"),
                            s.defaultMode,
                        ) { v -> vm.settings { it.copy(defaultMode = v) } }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Rounded.Tune)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Tool MCP relevan", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Jumlah maksimum tool MCP non-REA yang dikirim ke model per langkah (mode otomatis). Tool bawaan dan seluruh tool server REA selalu dikirim.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        ChipRow(
                            listOf("8" to "8", "16" to "16", "24" to "24", "48" to "48", "100" to "100"),
                            s.mcpRelevance.toString(),
                        ) { v -> vm.settings { it.copy(mcpRelevance = v.toIntOrNull() ?: 24) } }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Rounded.Tune)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Batas waktu tool MCP", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Connect/read/write untuk satu panggilan tool REA/Ghidra. Dekompilasi APK & .so bisa 1–4 menit, " +
                                        "jadi minimal 5 menit. Bridge mengirim ping tiap 15 dtk selama tool berjalan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        ChipRow(
                            listOf("300" to "5 mnt", "600" to "10 mnt", "900" to "15 mnt", "1800" to "30 mnt", "3600" to "60 mnt"),
                            s.mcpTimeoutSec.toString(),
                        ) { v -> vm.settings { it.copy(mcpTimeoutSec = (v.toIntOrNull() ?: DEFAULT_MCP_TIMEOUT_SEC).coerceAtLeast(MIN_MCP_TIMEOUT_SEC)) } }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Rounded.Tune)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Mode tool REA / Ghidra", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Compact = hanya tool Reverse Engineering esensial (hemat token, lebih akurat). " +
                                        "Full = seluruh 280+ tool REA.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        ChipRow(
                            listOf(TOOL_MODE_COMPACT to "Compact", TOOL_MODE_FULL to "Full"),
                            if (s.reaToolMode == TOOL_MODE_FULL) TOOL_MODE_FULL else TOOL_MODE_COMPACT,
                        ) { v -> vm.setReaToolMode(v) }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchRow(
                        "Panduan Reverse Engineering bawaan",
                        "Sisipkan alur kerja APK → .so → Ghidra → close_binary ke system prompt saat tool REA tersedia.",
                        s.reBuiltinSkill, Icons.Rounded.Psychology,
                    ) { v -> vm.settings { it.copy(reBuiltinSkill = v) } }
                }
            }
        }

        // ------------------------------------------------ izin
        item { SectionTitle("Izin & keamanan", Icons.Rounded.Security) }
        item {
            NxCard {
                Column(Modifier.padding(vertical = 4.dp)) {
                    SwitchRow(
                        "Auto izinkan semua",
                        "Aktif = semua tool diizinkan tanpa konfirmasi. Mati = selalu tanya sebelum menulis, menghapus, atau menjalankan shell.",
                        s.autoAllowAll, Icons.Rounded.Bolt,
                    ) { v -> vm.settings { it.copy(autoAllowAll = v) } }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Rounded.Folder)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Akses semua file", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (accessOk) "Diizinkan — tool bisa membaca/menulis folder proyek di mana saja."
                                    else "Belum diizinkan — tool hanya bisa menyentuh folder privat aplikasi. Beri izin agar bisa membuka folder proyek di penyimpanan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                FileAccess.openSettings(ctx)
                                accessOk = hasAllFilesAccess()
                            },
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(if (accessOk) "Buka pengaturan izin" else "Izinkan akses semua file")
                        }
                    }
                }
            }
        }
        item {
            NxCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Rounded.Shield)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Permission rules", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Cocokkan nama tool (boleh wildcard *). Prioritas: deny > ask > allow.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (data.rules.isEmpty()) {
                        Text("Belum ada rule.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    data.rules.forEach { r ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(start = 12.dp, top = 8.dp, bottom = 4.dp, end = 4.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    r.pattern,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Switch(checked = r.enabled, onCheckedChange = { vm.updateRule(r.copy(enabled = it)) })
                                IconButton(onClick = { vm.deleteRule(r.id) }) {
                                    Icon(Icons.Rounded.Delete, "Hapus", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                                listOf("allow" to "Allow", "ask" to "Ask", "deny" to "Deny").forEach { (v, label) ->
                                    FilterChip(
                                        selected = r.action == v,
                                        onClick = { vm.updateRule(r.copy(action = v)) },
                                        label = { Text(label) },
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                }
                            }
                        }
                    }
                    FilledTonalButton(onClick = { addRule = true }, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Tambah rule")
                    }
                }
            }
        }

        // ------------------------------------------------ custom commands
        item { SectionTitle("Custom command", Icons.Rounded.Terminal) }
        item {
            NxCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Rounded.Terminal)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Perintah cepat", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Ketik /nama di kolom chat untuk menjalankan prompt siap pakai. Sisa teks setelah nama ditambahkan sebagai permintaan tambahan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (data.commands.isEmpty()) {
                        Text("Belum ada command.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    data.commands.forEach { c ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    c.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (c.description.isNotBlank()) {
                                    Text(
                                        c.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Switch(checked = c.enabled, onCheckedChange = { vm.toggleCommand(c.id, it) })
                            IconButton(onClick = { editCommand = c }) { Icon(Icons.Rounded.Edit, "Edit command") }
                            IconButton(onClick = { vm.deleteCommand(c.id) }) {
                                Icon(Icons.Rounded.Delete, "Hapus command", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { newCommand = true }, shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Tambah command")
                        }
                        OutlinedButton(onClick = { vm.resetCommands() }, shape = RoundedCornerShape(14.dp)) {
                            Text("Reset ke bawaan")
                        }
                    }
                }
            }
        }

        // ------------------------------------------------ background & voice
        item { SectionTitle("Latar belakang & suara", Icons.Rounded.Mic) }
        item {
            NxCard {
                Column(Modifier.padding(vertical = 4.dp)) {
                    SwitchRow(
                        "Background work",
                        "Agen tetap bekerja saat aplikasi ditutup/di latar belakang (foreground service + notifikasi).",
                        s.backgroundWork, Icons.Rounded.Sync,
                    ) { v -> vm.settings { it.copy(backgroundWork = v) } }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchRow(
                        "Tahan CPU & Wi-Fi saat tool berjalan",
                        "WakeLock + WifiLock ringan selama tool (mis. dekompilasi Ghidra) berjalan agar koneksi localhost ke Termux tidak diputus Android.",
                        s.keepAwakeOnTools, Icons.Rounded.Sync,
                    ) { v -> vm.settings { it.copy(keepAwakeOnTools = v) } }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchRow(
                        "Voice input",
                        "Tampilkan tombol mikrofon untuk mendikte pesan (speech-to-text).",
                        s.voiceEnabled, Icons.Rounded.Mic,
                    ) { v -> vm.settings { it.copy(voiceEnabled = v) } }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchRow(
                        "Bacakan jawaban",
                        "Jawaban agen dibacakan otomatis (text-to-speech).",
                        s.voiceReply, Icons.Rounded.VolumeUp,
                    ) { v -> vm.settings { it.copy(voiceReply = v) } }
                }
            }
        }

        // ------------------------------------------------ tema
        item { SectionTitle("Tema", Icons.Rounded.Palette) }
        item {
            NxCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Warna aksen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Palettes.forEach { p ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                val selected = p.id == s.palette
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(listOf(p.light, p.accent)))
                                        .then(
                                            if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                            else Modifier,
                                        )
                                        .clickable { vm.settings { it.copy(palette = p.id) } },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) Icon(Icons.Rounded.Check, null, tint = androidx.compose.ui.graphics.Color.White)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(p.name, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Text("Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    ChipRow(
                        listOf("system" to "Sistem", "light" to "Terang", "dark" to "Gelap", "amoled" to "AMOLED"),
                        s.darkMode,
                    ) { v -> vm.settings { it.copy(darkMode = v) } }
                }
            }
        }

        // ------------------------------------------------ data
        item { SectionTitle("Data", Icons.Rounded.Lock) }
        item {
            NxCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${data.sessions.size} sesi · ${data.providers.size} provider · ${data.mcpServers.size} MCP · ${data.skills.size} skill. " +
                            "Semua data (termasuk API key) disimpan lokal di penyimpanan privat aplikasi.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = { confirmClear = true }, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(8.dp))
                        Text("Hapus semua sesi", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        item {
            Text(
                "Nexus Agent 1.0 · Kotlin + Jetpack Compose",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 8.dp, start = 4.dp),
            )
        }
    }

    if (addRule) {
        var pattern by remember { mutableStateOf("") }
        var action by remember { mutableStateOf("ask") }
        val toolKeys = remember(data.mcpServers) { ToolRegistry.build(data, ctx, session = null, query = "").map { it.key } }
        AlertDialog(
            onDismissRequest = { addRule = false },
            title = { Text("Tambah permission rule", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NxTextField(pattern, { pattern = it }, "Pola nama tool", placeholder = "mis. workspace_* atau REA__*", mono = true)
                    ChipRow(listOf("allow" to "Allow", "ask" to "Ask", "deny" to "Deny"), action) { action = it }
                    Text("Tool tersedia (ketuk untuk memakai):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowChips(toolKeys.take(40), onClick = { pattern = it })
                }
            },
            confirmButton = {
                TextButton(enabled = pattern.isNotBlank(), onClick = { vm.addRule(pattern, action); addRule = false }) { Text("Tambah") }
            },
            dismissButton = { TextButton(onClick = { addRule = false }) { Text("Batal") } },
        )
    }

    if (editPrompt) {
        var text by remember { mutableStateOf(s.systemPrompt) }
        AlertDialog(
            onDismissRequest = { editPrompt = false },
            title = { Text("System prompt", fontWeight = FontWeight.Bold) },
            text = { NxTextField(text, { text = it }, "Instruksi dasar agen", singleLine = false, minLines = 6) },
            confirmButton = {
                TextButton(onClick = { vm.settings { it.copy(systemPrompt = text) }; editPrompt = false }) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { text = com.nexus.agent.data.DEFAULT_SYSTEM_PROMPT }) { Text("Reset") }
            },
        )
    }

    if (newCommand) {
        CommandDialog(initial = null, onDismiss = { newCommand = false }) { c ->
            vm.saveCommand(c)
            newCommand = false
        }
    }
    editCommand?.let { c ->
        CommandDialog(initial = c, onDismiss = { editCommand = null }) { updated ->
            vm.saveCommand(updated)
            editCommand = null
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Hapus semua sesi?") },
            text = { Text("Seluruh riwayat percakapan akan dihapus permanen.") },
            confirmButton = {
                TextButton(onClick = { vm.clearAllSessions(); confirmClear = false }) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Batal") } },
        )
    }
}

@Composable
private fun CommandDialog(initial: CustomCommand?, onDismiss: () -> Unit, onSave: (CustomCommand) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var description by remember { mutableStateOf(initial?.description ?: "") }
    var prompt by remember { mutableStateOf(initial?.prompt ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Tambah command" else "Edit command", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NxTextField(name, { name = it }, "Nama command", placeholder = "/contoh", mono = true)
                NxTextField(description, { description = it }, "Deskripsi singkat", placeholder = "Muncul di saran saat mengetik /")
                NxTextField(
                    prompt, { prompt = it }, "Prompt",
                    placeholder = "Instruksi yang dikirim ke agen",
                    singleLine = false, minLines = 4,
                )
                Text(
                    "Nama otomatis diawali '/' dan ditulis huruf kecil tanpa spasi.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && prompt.isNotBlank(),
                onClick = {
                    onSave(
                        (initial ?: CustomCommand()).copy(
                            name = name.trim(),
                            description = description.trim(),
                            prompt = prompt.trim(),
                        ),
                    )
                },
            ) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
