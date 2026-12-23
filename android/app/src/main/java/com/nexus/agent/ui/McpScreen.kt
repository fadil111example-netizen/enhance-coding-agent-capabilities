package com.nexus.agent.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexus.agent.agent.ReaToolSets
import com.nexus.agent.data.McpServer
import com.nexus.agent.data.TOOL_MODE_COMPACT
import com.nexus.agent.data.TOOL_MODE_FULL
import com.nexus.agent.net.BridgeDoctor

private const val REA_INSTALL_CMD =
    "curl -fsSL https://raw.githubusercontent.com/fadil111example-netizen/enhance-coding-agent-capabilities/main/rea-bridge/install.sh | bash"

private const val REA_START_CMD = "~/nexus-bridge/nexus-bridge.sh start"

/** Alternatif tanpa bridge Nexus: supergateway dengan CORS, health check, dan sesi aktif. */
private const val REA_BRIDGE_CMD =
    "npx -y supergateway --stdio \"rea mcp\" --outputTransport streamableHttp --host 127.0.0.1 --port 8000 " +
        "--cors --healthEndpoint /healthz --stateful --sessionTimeout 1800000 < /dev/null"

@Composable
fun McpScreen(vm: AppViewModel, pad: PaddingValues) {
    val data by vm.data.collectAsState()
    val tests by vm.mcpTests.collectAsState()
    var editing by remember { mutableStateOf<McpServer?>(null) }
    var creating by remember { mutableStateOf(false) }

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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("MCP Server", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "Hubungkan tool eksternal lewat Model Context Protocol (Streamable HTTP). Tool otomatis tersedia untuk agen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            FilledTonalButton(onClick = { creating = true }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Tambah MCP server")
            }
        }
        val servers = data.mcpServers.filter { !it.isRea }
        if (servers.isEmpty()) {
            item {
                EmptyState(Icons.Rounded.Hub, "Belum ada MCP server", "Tambahkan nama, URL, dan header opsional (mis. Authorization).")
            }
        }
        items(servers, key = { it.id }) { s ->
            McpCard(
                s = s,
                test = tests[s.id],
                onRefresh = { vm.refreshMcp(s.id) },
                onTest = { vm.testMcp(s.id) },
                onToggle = { vm.toggleMcp(s.id, it) },
                onPolicy = { vm.setMcpPolicy(s.id, it) },
                onToggleTool = { name -> vm.toggleMcpTool(s.id, name) },
                onSelectAll = { vm.selectAllMcpTools(s.id) },
                onClearTools = { vm.clearMcpTools(s.id) },
                onEdit = { editing = s },
                onDelete = { vm.deleteMcp(s.id) },
            )
        }
        item { ReaCard(vm) }
    }

    if (creating) McpDialog(null, { creating = false }) { vm.saveMcp(it); creating = false }
    editing?.let { s -> McpDialog(s, { editing = null }) { vm.saveMcp(it); editing = null } }
}

@Composable
private fun McpCard(
    s: McpServer,
    test: McpTestResult?,
    onRefresh: () -> Unit,
    onTest: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onPolicy: (String) -> Unit,
    onToggleTool: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearTools: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember(s.id) { mutableStateOf(false) }
    var pickerOpen by remember(s.id) { mutableStateOf(s.toolPolicy == "selected") }
    NxCard(Modifier.animateContentSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(s.status)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Switch(checked = s.enabled, onCheckedChange = onToggle)
            }
            val statusText = when (s.status) {
                "ok" -> "Tersambung · ${s.tools.size} tool" + if (s.lastLatency > 0) " · ${s.lastLatency} ms" else ""
                "checking" -> "Memeriksa…"
                "error" -> "Gagal: ${s.error}"
                else -> "Belum diperiksa"
            }
            Text(
                statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (s.status == "error") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Hasil tes koneksi terakhir (jika ada).
            test?.let { t ->
                Text(
                    if (t.ok) "Tes OK · ${t.message}" else "Tes gagal · ${t.message}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (t.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            // Kebijakan tool MCP non-REA.
            if (s.tools.isNotEmpty()) {
                Text("Tool yang dikirim ke agen", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "" to "Otomatis (relevan)",
                        "all" to "Semua tool",
                        "selected" to "Pilih sendiri",
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = s.toolPolicy == value,
                            onClick = {
                                onPolicy(value)
                                pickerOpen = value == "selected"
                            },
                            label = { Text(label) },
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                }
                if (s.toolPolicy == "selected") {
                    val chosen = s.selectedTools.count { name -> s.tools.any { it.name == name } }
                    Text(
                        "$chosen dari ${s.tools.size} tool dipilih",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onSelectAll) { Text("Pilih semua") }
                        TextButton(onClick = onClearTools) { Text("Kosongkan") }
                    }
                    if (pickerOpen) {
                        s.tools.forEach { t ->
                            ToolPickerRow(
                                tool = t,
                                selected = t.name in s.selectedTools,
                                onToggle = { onToggleTool(t.name) },
                            )
                        }
                    }
                }
            }
            if (s.tools.isNotEmpty()) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { open = !open }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (open) "Sembunyikan tool" else "Lihat tool", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.primary)
                }
                if (open) {
                    s.tools.forEach { t ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                .padding(10.dp),
                        ) {
                            Text(t.name, style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace))
                            if (t.description.isNotBlank()) {
                                Text(
                                    t.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Muat ulang")
                }
                TextButton(onClick = onTest) {
                    Icon(Icons.Rounded.Science, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tes koneksi")
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, "Edit") }
                IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Hapus", tint = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun McpDialog(initial: McpServer?, onDismiss: () -> Unit, onSave: (McpServer) -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: "") }
    var headers by remember { mutableStateOf(initial?.headers ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Tambah MCP server" else "Edit MCP server", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NxTextField(name, { name = it }, "Nama", placeholder = "mis. github")
                NxTextField(url, { url = it }, "URL", placeholder = "https://host/mcp", keyboardType = KeyboardType.Uri)
                NxTextField(
                    headers, { headers = it }, "Header (opsional)",
                    placeholder = "Authorization: Bearer …",
                    singleLine = false, minLines = 2, mono = true,
                )
                Text(
                    "Satu header per baris (Nama: nilai). Baris tanpa ':' dianggap token Bearer.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && (url.startsWith("http://") || url.startsWith("https://")),
                onClick = {
                    onSave(
                        (initial ?: McpServer()).copy(name = name.trim(), url = url.trim(), headers = headers.trim()),
                    )
                },
            ) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

// ---------------------------------------------------------------------- REA

@Composable
private fun ReaCard(vm: AppViewModel) {
    val data by vm.data.collectAsState()
    val steps by vm.reaSteps.collectAsState()
    val busy by vm.reaBusy.collectAsState()
    val uri = LocalUriHandler.current
    val cs = MaterialTheme.colorScheme
    val rea = data.mcpServers.firstOrNull { it.isRea }
    val ready = rea != null && rea.status == "ok" && rea.tools.isNotEmpty()
    var endpoint by remember(data.reaEndpoint) { mutableStateOf(data.reaEndpoint) }
    var headers by remember(data.reaHeaders) { mutableStateOf(data.reaHeaders) }
    var guideOpen by remember { mutableStateOf(!ready) }
    LaunchedEffect(rea?.id) { if (rea != null) vm.checkDoctor() }

    NxCard(Modifier.animateContentSize()) {
        Column {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(brandBrush())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Terminal, null, tint = cs.onPrimary)
                    Spacer(Modifier.width(10.dp))
                    Text("REA — Reverse Engineer Anything", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold, color = cs.onPrimary)
                }
                Text(
                    "Analisis software lokal (binary, Android, Electron, web, firmware) dan dapatkan bukti: fungsi, modul, request jaringan — lewat MCP.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onPrimary.copy(alpha = 0.9f),
                )
                val label = when {
                    ready -> "● Siap — ${rea?.tools?.size} tool"
                    rea?.status == "error" -> "● Error koneksi"
                    rea != null -> "● Terdaftar, belum diperiksa"
                    else -> "○ Belum dipasang"
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.2f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }

            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { guideOpen = !guideOpen },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Panduan pemasangan", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Icon(if (guideOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                }
                if (guideOpen) {
                    GuideStep(1, "Pasang Nexus Bridge + Ghidra di Debian (disarankan)", "Installer memasang Node 22, JDK, REA, Ghidra (compile decompiler native ARM64), dan Nexus Bridge. Pertama kali bisa 10–30 menit. Bridge menjalankan REA asli + tool debian_* dan mengirim ping tiap 15 dtk agar analisis lama tidak timeout.")
                    CopyableCommand("Di dalam Debian (sekali saja)", REA_INSTALL_CMD)
                    GuideStep(2, "Jalankan bridge", "Di Debian proot. Gunakan 'termux-wake-lock' di Termux agar tidak dimatikan Android. Agar /sdcard terlihat dari Debian: login dengan proot-distro login debian --bind /sdcard:/sdcard")
                    CopyableCommand("Start bridge", REA_START_CMD)
                    GuideStep(3, "Hubungkan aplikasi", "Endpoint: http://127.0.0.1:8000/mcp (Termux di HP yang sama) atau http://IP-PC:8000/mcp. Tekan Install & siapkan REA. Cek cepat: minta agen memanggil debian_info dan debian_storage_check.")
                    GuideStep(4, "Alternatif: supergateway", "Bila tetap memakai supergateway, pakai perintah ini (CORS, health check, sesi aktif). Tool debian_* hanya ada di Nexus Bridge.")
                    CopyableCommand("Supergateway", REA_BRIDGE_CMD)
                }

                NxTextField(endpoint, { endpoint = it }, "Endpoint REA MCP", placeholder = "http://127.0.0.1:8000/mcp", keyboardType = KeyboardType.Uri, mono = true)
                NxTextField(headers, { headers = it }, "Header (opsional)", placeholder = "Authorization: Bearer …", mono = true)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.installRea(endpoint, headers) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = cs.onPrimary)
                        else Icon(Icons.Rounded.Science, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (rea == null) "Install & siapkan REA" else "Cek kesiapan")
                    }
                    if (rea != null) {
                        OutlinedButton(
                            onClick = { vm.removeRea() },
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) { Icon(Icons.Rounded.Delete, "Hapus REA", tint = cs.error) }
                    }
                }

                if (steps.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        steps.forEach { st ->
                            Row(verticalAlignment = Alignment.Top) {
                                when (st.status) {
                                    "ok" -> Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF22C55E), modifier = Modifier.size(20.dp))
                                    "error" -> Icon(Icons.Rounded.Error, null, tint = cs.error, modifier = Modifier.size(20.dp))
                                    "running" -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    else -> Icon(Icons.Rounded.RadioButtonUnchecked, null, tint = cs.outline, modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(st.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    if (st.detail.isNotBlank()) {
                                        Text(
                                            st.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (st.status == "error") cs.error else cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                ReaHealthPanel(vm, endpoint, headers)

                if (ready && rea != null) {
                    ReaToolModePanel(
                        mode = data.settings.reaToolMode,
                        total = rea.tools.size,
                        essential = rea.tools.count { ReaToolSets.isEssential(it.name) },
                        onMode = { vm.setReaToolMode(it) },
                    )
                    Text("Tool REA tersedia", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    FlowChips(rea.tools.map { it.name }.take(30), onClick = {})
                    SwitchRowCompact("Aktifkan REA untuk agen", rea.enabled) { vm.toggleMcp(rea.id, it) }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { uri.openUri("https://rea.tools/get-started/") }) {
                        Text("rea.tools"); Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.OpenInNew, null, Modifier.size(14.dp))
                    }
                    TextButton(onClick = { uri.openUri("https://github.com/morluto/rea") }) {
                        Text("GitHub"); Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.OpenInNew, null, Modifier.size(14.dp))
                    }
                }
                Text(
                    "REA hanya untuk riset yang sah: software milik sendiri atau yang Anda berwenang menganalisisnya.",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GuideStep(n: Int, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Text("$n", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer) }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRowCompact(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}


// ---------------------------------------------------------------------- status sistem & mode tool

private val OkGreen = Color(0xFF22C55E)
private val WarnAmber = Color(0xFFF59E0B)

@Composable
private fun statusColor(status: String?): Color = when (status) {
    "ok" -> OkGreen
    "warn" -> WarnAmber
    "error" -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.outline
}

/** Status terburuk dari beberapa pemeriksaan: error > warn > ok. null bila tidak ada data. */
private fun worst(d: BridgeDoctor?, vararg ids: String): String? {
    val list = ids.mapNotNull { d?.check(it)?.status }
    return when {
        list.isEmpty() -> null
        list.any { it == "error" } -> "error"
        list.any { it == "warn" } -> "warn"
        else -> "ok"
    }
}

@Composable
private fun HealthPill(label: String, status: String?, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(statusColor(status)))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Indikator hijau/kuning/merah untuk Bridge, REA, dan Ghidra (+ Java & decompiler native) dari `/doctor`. */
@Composable
private fun ReaHealthPanel(vm: AppViewModel, endpoint: String, headers: String) {
    val st by vm.doctor.collectAsState()
    val cs = MaterialTheme.colorScheme
    val d = st.doctor
    val bridge = if (d != null) "ok" else if (st.error.isNotBlank()) "error" else null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Status sistem", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (st.loading) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = { vm.checkDoctor(endpoint, headers) }) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Periksa")
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HealthPill("Bridge", bridge, Modifier.weight(1f))
            HealthPill("REA", worst(d, "node", "rea", "jadx"), Modifier.weight(1f))
            HealthPill("Ghidra", worst(d, "java", "ghidra", "decompiler"), Modifier.weight(1f))
        }
        if (st.error.isNotBlank()) {
            Text(
                "Bridge tidak terjangkau: ${st.error}",
                style = MaterialTheme.typography.bodySmall,
                color = cs.error,
            )
        }
        if (d != null) {
            d.checks.filter { it.id != "bridge" }.forEach { c ->
                Row(verticalAlignment = Alignment.Top) {
                    Box(Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(statusColor(c.status)))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(c.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        if (c.detail.isNotBlank()) {
                            Text(
                                c.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (c.status == "error") cs.error else cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (d.fix.isNotEmpty() && worst(d, "node", "rea", "java", "ghidra", "decompiler") != "ok") {
                Text("Cara memperbaiki", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                d.fix.take(6).forEach { f ->
                    Text(
                        "→ $f",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Pilihan Tool Mode: Compact (tool RE esensial) vs Full (semua tool REA/Ghidra). */
@Composable
private fun ReaToolModePanel(mode: String, total: Int, essential: Int, onMode: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Mode tool untuk agen", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        ChipRow(
            listOf(TOOL_MODE_COMPACT to "Compact · RE esensial", TOOL_MODE_FULL to "Full · semua tool"),
            if (mode == TOOL_MODE_FULL) TOOL_MODE_FULL else TOOL_MODE_COMPACT,
        ) { onMode(it) }
        Text(
            if (mode == TOOL_MODE_FULL) {
                "Semua $total tool dikirim ke model. Lengkap, tetapi memakan banyak token dan bisa membingungkan model."
            } else {
                "Hanya $essential dari $total tool dikirim: buka binary/APK, daftar fungsi & simbol, dekompilasi Ghidra, disassembly, " +
                    "string & xref, manifest/DEX. Lebih cepat, akurat, dan hemat token."
            },
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
        )
    }
}
