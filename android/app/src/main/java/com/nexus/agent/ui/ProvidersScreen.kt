package com.nexus.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexus.agent.data.Provider
import com.nexus.agent.data.newId
import com.nexus.agent.net.OpenAiClient
import kotlinx.coroutines.launch

private data class Preset(val name: String, val url: String)

private val Presets = listOf(
    Preset("OpenAI", "https://api.openai.com/v1"),
    Preset("OpenRouter", "https://openrouter.ai/api/v1"),
    Preset("Groq", "https://api.groq.com/openai/v1"),
    Preset("DeepSeek", "https://api.deepseek.com/v1"),
    Preset("Together", "https://api.together.xyz/v1"),
    Preset("Mistral", "https://api.mistral.ai/v1"),
    Preset("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai"),
    Preset("xAI", "https://api.x.ai/v1"),
    Preset("Ollama", "http://127.0.0.1:11434/v1"),
    Preset("LM Studio", "http://127.0.0.1:1234/v1"),
)

@Composable
fun ProvidersScreen(vm: AppViewModel, pad: PaddingValues) {
    val data by vm.data.collectAsState()
    var editing by remember { mutableStateOf<Provider?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Provider?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = pad.calculateTopPadding() + 16.dp,
                bottom = pad.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Provider", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                    Text(
                        "Custom endpoint dengan API style OpenAI-compatible (/v1/chat/completions). " +
                            "Aktifkan Auto-switch di Pengaturan agar agen pindah otomatis saat limit tercapai.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (data.providers.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Rounded.Cloud, "Belum ada provider",
                        "Tambahkan endpoint (nama, URL, model, API key) lalu ambil daftar model secara otomatis.",
                    )
                }
            }
            items(data.providers, key = { it.id }) { p ->
                val isActive = p.id == data.settings.activeProviderId
                NxCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.Rounded.Cloud)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (isActive) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "AKTIF",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(MaterialTheme.colorScheme.primary)
                                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Text(
                                    OpenAiClient.normalizeBase(p.baseUrl),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(checked = p.enabled, onCheckedChange = { vm.toggleProvider(p.id, it) })
                        }
                        Text(
                            "Model: ${p.model.ifBlank { "belum dipilih" }}  ·  ${p.models.size} tersedia  ·  Key: ${if (p.apiKey.isBlank()) "kosong" else "••••" + p.apiKey.takeLast(4)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            (if (p.supportsVision) "Vision: aktif" else "Vision: nonaktif") +
                                "  ·  Tool calling: " + (if (p.supportsTools) "aktif" else "nonaktif"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!isActive) {
                                FilledTonalButton(onClick = { vm.setActiveProvider(p.id) }, enabled = p.enabled) {
                                    Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Gunakan")
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { editing = p }) { Icon(Icons.Rounded.Edit, "Edit") }
                            IconButton(onClick = { deleting = p }) { Icon(Icons.Rounded.Delete, "Hapus", tint = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { creating = true },
            icon = { Icon(Icons.Rounded.Add, null) },
            text = { Text("Tambah provider", fontWeight = FontWeight.SemiBold) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = pad.calculateBottomPadding() + 16.dp),
        )
    }

    if (creating) {
        ProviderSheet(initial = null, onDismiss = { creating = false }, onSave = { vm.saveProvider(it); creating = false })
    }
    editing?.let { p ->
        ProviderSheet(initial = p, onDismiss = { editing = null }, onSave = { vm.saveProvider(it); editing = null })
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Hapus provider?") },
            text = { Text("\"${p.name}\" akan dihapus dari perangkat ini.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteProvider(p.id); deleting = null }) {
                    Text("Hapus", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Batal") } },
        )
    }
}

@Composable
private fun ProviderSheet(initial: Provider?, onDismiss: () -> Unit, onSave: (Provider) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.baseUrl ?: "") }
    var key by remember { mutableStateOf(initial?.apiKey ?: "") }
    var model by remember { mutableStateOf(initial?.model ?: "") }
    var models by remember { mutableStateOf(initial?.models ?: emptyList()) }
    var tools by remember { mutableStateOf(initial?.supportsTools ?: true) }
    var vision by remember { mutableStateOf(initial?.supportsVision ?: true) }
    var filter by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun draft() = Provider(
        id = initial?.id ?: newId(),
        name = name.trim(),
        baseUrl = url.trim(),
        apiKey = key.trim(),
        model = model.trim(),
        models = models,
        enabled = initial?.enabled ?: true,
        supportsTools = tools,
        supportsVision = vision,
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (initial == null) "Tambah provider" else "Edit provider",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
            )

            if (initial == null) {
                Text("Preset cepat", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowChips(Presets.map { it.name }, onClick = { n ->
                    val pr = Presets.first { it.name == n }
                    name = pr.name
                    url = pr.url
                    if (n == "Ollama" || n == "LM Studio") key = ""
                })
            }

            NxTextField(name, { name = it }, "Nama", placeholder = "mis. OpenRouter")
            NxTextField(url, { url = it }, "Base URL / endpoint", placeholder = "https://api.openai.com/v1", keyboardType = KeyboardType.Uri)
            if (url.isNotBlank()) {
                Text(
                    "→ ${OpenAiClient.normalizeBase(url)}/chat/completions",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text("API style", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChipRow(listOf("openai" to "OpenAI Compatible (v1)"), "openai") { }
            NxTextField(key, { key = it }, "API key", secret = true, placeholder = "sk-… (kosongkan untuk server lokal)")

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Dukungan tool calling", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Matikan bila model/server menolak parameter tools.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = tools, onCheckedChange = { tools = it })
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Dukungan gambar (vision)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Kirim lampiran gambar sebagai input vision. Matikan bila model menolak gambar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = vision, onCheckedChange = { vision = it })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = url.isNotBlank() && !loading,
                    onClick = {
                        scope.launch {
                            loading = true
                            message = null
                            try {
                                val list = OpenAiClient.fetchModels(draft())
                                models = list
                                if (model.isBlank() && list.isNotEmpty()) model = list.first()
                                message = true to "${list.size} model ditemukan"
                            } catch (e: Exception) {
                                message = false to (e.message ?: e.toString())
                            } finally {
                                loading = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Ambil model")
                }
                OutlinedButton(
                    enabled = url.isNotBlank() && model.isNotBlank() && !testing,
                    onClick = {
                        scope.launch {
                            testing = true
                            message = null
                            try {
                                val reply = OpenAiClient.test(draft())
                                message = true to "Koneksi OK — balasan: $reply"
                            } catch (e: Exception) {
                                message = false to (e.message ?: e.toString())
                            } finally {
                                testing = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    if (testing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.Science, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Tes koneksi")
                }
            }

            message?.let { (ok, text) ->
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }

            if (models.isNotEmpty()) {
                NxTextField(filter, { filter = it }, "Cari model (${models.size})")
                FlowChips(
                    models.filter { filter.isBlank() || it.contains(filter, true) }.take(40),
                    onClick = { model = it },
                    selected = model,
                )
            }
            NxTextField(model, { model = it }, "Model", placeholder = "mis. gpt-4o-mini", mono = true)

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { onSave(draft()) },
                enabled = name.isNotBlank() && url.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(18.dp),
            ) { Text("Simpan provider", fontWeight = FontWeight.Bold) }
        }
    }
}
