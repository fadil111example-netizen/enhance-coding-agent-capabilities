package com.nexus.agent.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.nexus.agent.Graph
import com.nexus.agent.data.Attachment
import com.nexus.agent.data.ChatSession
import com.nexus.agent.data.MODE_BUILD
import com.nexus.agent.data.MODE_PLAN
import com.nexus.agent.voice.SpeakState
import com.nexus.agent.voice.rememberVoice
import java.io.File

private val Suggestions = listOf(
    "Analisis folder proyek ini dan jelaskan strukturnya",
    "Cari bug di proyek ini lalu tunjukkan perbaikannya",
    "Jalankan diagnosis proyek dan laporkan temuannya",
    "Buat file README.md berisi cara menjalankan proyek",
)

@Composable
fun ChatScreen(vm: AppViewModel, sessionId: String, onBack: () -> Unit) {
    val data by vm.data.collectAsState()
    val running by vm.running.collectAsState()
    val phase by vm.phase.collectAsState()
    val session = data.sessions.firstOrNull { it.id == sessionId }
    if (session == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val ctx = LocalContext.current
    val isRunning = sessionId in running
    val myPhase = phase?.takeIf { it.sessionId == sessionId || it.sessionId.isBlank() }

    var input by rememberSaveable { mutableStateOf("") }
    var voiceBase by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf(false) }
    var editingProject by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    var modeMenu by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<List<Attachment>>(emptyList()) }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    val listState = rememberLazyListState()

    val voice = rememberVoice { text, _ -> input = (voiceBase + " " + text).trim() }

    val speaker = Graph.speaker
    val speakState by speaker.state.collectAsState()
    val speakOwner by speaker.activeId.collectAsState()
    val speakText by speaker.text.collectAsState()

    // ---------------------------------------------------------- attachment pickers
    fun add(list: List<Attachment>) {
        if (list.isEmpty()) return
        pending = (pending + list).distinctBy { it.id }
    }

    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(6),
    ) { uris: List<Uri> -> vm.importAttachments(uris) { add(it) } }

    val pickFiles = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> -> vm.importAttachments(uris) { add(it) } }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraFile
        cameraFile = null
        if (ok && f != null) vm.importCameraImage(f) { a -> if (a != null) add(listOf(a)) }
        else f?.let { runCatching { it.delete() } }
    }

    fun launchCamera() {
        val dir = File(ctx.cacheDir, "kamera").also { runCatching { it.mkdirs() } }
        val f = File(dir, "foto_${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        }.getOrNull()
        if (uri == null) {
            vm.toast("Kamera tidak bisa dibuka: FileProvider belum siap")
            return
        }
        cameraFile = f
        runCatching { takePicture.launch(uri) }.onFailure {
            vm.toast("Kamera tidak tersedia di perangkat ini")
            cameraFile = null
        }
    }

    val msgs = session.messages
    val lastLen = msgs.lastOrNull()?.let { it.content.length + it.reasoning.length } ?: 0
    LaunchedEffect(msgs.size, isRunning) {
        if (msgs.isNotEmpty() || isRunning) runCatching { listState.animateScrollToItem(0) }
    }
    LaunchedEffect(lastLen) {
        if (msgs.isNotEmpty() && listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0)
    }

    val provider = data.providers.firstOrNull { it.id == data.settings.activeProviderId }
    val lastAssistantId = msgs.lastOrNull { it.role == "assistant" && !it.isError }?.id
    val hasImagePending = pending.any { it.kind == "image" }
    val visionOk = provider?.supportsVision ?: true
    val commandMatches = remember(input, data.commands) { vm.matchCommands(input) }

    fun doSend() {
        val text = vm.expandCommand(input).trim()
        if (text.isEmpty() && pending.isEmpty()) return
        if (hasImagePending && !visionOk) {
            vm.toast("Model ${provider?.model ?: "ini"} ditandai tidak mendukung gambar. Aktifkan vision di tab Provider atau ganti model.")
            return
        }
        if (isRunning) return
        vm.send(sessionId, text, pending)
        input = ""
        pending = emptyList()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        // ---------------------------------------------------------- top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali") }
            Column(Modifier.weight(1f)) {
                Text(session.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (session.projectPath.isNotBlank()) {
                        Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            session.projectName.ifBlank { File(session.projectPath).name },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 130.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        if (isRunning) (myPhase?.label ?: "Agen sedang bekerja…")
                        else "${msgs.count { it.role == "user" || it.role == "assistant" }} pesan",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Menu") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Ganti nama") }, onClick = { menu = false; renaming = true })
                    DropdownMenuItem(text = { Text("Atur folder proyek") }, onClick = { menu = false; editingProject = true })
                    DropdownMenuItem(
                        text = { Text(if (session.mode == MODE_PLAN) "Ubah ke mode Build" else "Ubah ke mode Plan") },
                        onClick = { menu = false; vm.setMode(sessionId, if (session.mode == MODE_PLAN) MODE_BUILD else MODE_PLAN) },
                    )
                    DropdownMenuItem(
                        text = { Text("Izinkan semua tool sesi ini") },
                        onClick = { menu = false; vm.allowAllForSession(sessionId) },
                    )
                    DropdownMenuItem(
                        text = { Text("Reset izin sesi") },
                        onClick = { menu = false; vm.clearSessionPermissions(sessionId) },
                    )
                    DropdownMenuItem(text = { Text("Salin percakapan") }, onClick = {
                        menu = false
                        val txt = msgs.filter { it.role == "user" || it.role == "assistant" }
                            .joinToString("\n\n") { (if (it.role == "user") "Anda: " else "Agen: ") + it.content }
                        copyToClipboard(ctx, txt)
                        vm.toast("Percakapan disalin")
                    })
                    DropdownMenuItem(text = { Text("Bersihkan pesan") }, onClick = { menu = false; vm.clearSession(sessionId) })
                    DropdownMenuItem(
                        text = { Text("Hapus sesi", color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; vm.deleteSession(sessionId); onBack() },
                    )
                }
            }
        }

        StorageBanner(session)

        // ---------------------------------------------------------- controls strip
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            var pMenu by remember { mutableStateOf(false) }
            Box {
                AssistChip(
                    onClick = { pMenu = true },
                    label = { Text(provider?.name ?: "Pilih provider", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Rounded.Cloud, null, Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(14.dp),
                )
                DropdownMenu(expanded = pMenu, onDismissRequest = { pMenu = false }) {
                    if (data.providers.isEmpty()) DropdownMenuItem(text = { Text("Belum ada provider") }, onClick = { pMenu = false })
                    data.providers.filter { it.enabled }.forEach { p ->
                        DropdownMenuItem(
                            text = { Text(p.name + if (p.id == provider?.id) "  ✓" else "") },
                            onClick = { pMenu = false; vm.setActiveProvider(p.id) },
                        )
                    }
                }
            }
            var mMenu by remember { mutableStateOf(false) }
            Box {
                AssistChip(
                    onClick = { mMenu = true },
                    label = { Text(provider?.model?.ifBlank { "Pilih model" } ?: "Model", maxLines = 1, modifier = Modifier.widthIn(max = 160.dp)) },
                    leadingIcon = { Icon(Icons.Rounded.Memory, null, Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(14.dp),
                )
                DropdownMenu(expanded = mMenu, onDismissRequest = { mMenu = false }) {
                    val models = provider?.models.orEmpty().ifEmpty { listOfNotNull(provider?.model?.ifBlank { null }) }
                    if (models.isEmpty()) DropdownMenuItem(text = { Text("Ambil model di tab Provider") }, onClick = { mMenu = false })
                    models.take(60).forEach { m ->
                        DropdownMenuItem(
                            text = { Text(m + if (m == provider?.model) "  ✓" else "", maxLines = 1) },
                            onClick = { mMenu = false; provider?.let { vm.setProviderModel(it.id, m) } },
                        )
                    }
                }
            }
            Box {
                AssistChip(
                    onClick = { modeMenu = true },
                    label = { Text(if (session.mode == MODE_PLAN) "Mode: Plan" else "Mode: Build") },
                    leadingIcon = { Icon(Icons.Rounded.Bolt, null, Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(14.dp),
                )
                DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Build · akses penuh" + if (session.mode != MODE_PLAN) "  ✓" else "") },
                        onClick = { modeMenu = false; vm.setMode(sessionId, MODE_BUILD) },
                    )
                    DropdownMenuItem(
                        text = { Text("Plan · hanya baca" + if (session.mode == MODE_PLAN) "  ✓" else "") },
                        onClick = { modeMenu = false; vm.setMode(sessionId, MODE_PLAN) },
                    )
                }
            }
            var eMenu by remember { mutableStateOf(false) }
            Box {
                AssistChip(
                    onClick = { eMenu = true },
                    label = { Text("Reasoning: ${data.settings.reasoningEffort}") },
                    leadingIcon = { Icon(Icons.Rounded.Psychology, null, Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(14.dp),
                )
                DropdownMenu(expanded = eMenu, onDismissRequest = { eMenu = false }) {
                    listOf("auto", "low", "medium", "high").forEach { e ->
                        DropdownMenuItem(
                            text = { Text(e.replaceFirstChar { it.uppercase() } + if (e == data.settings.reasoningEffort) "  ✓" else "") },
                            onClick = { eMenu = false; vm.settings { it.copy(reasoningEffort = e) } },
                        )
                    }
                }
            }
        }

        // ---------------------------------------------------------- messages
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (msgs.isEmpty() && !isRunning) {
                EmptyChat(session, provider != null) { text ->
                    vm.send(sessionId, text)
                }
            } else {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (isRunning) {
                        item(key = "progress") {
                            val last = msgs.lastOrNull()
                            val streamingWithContent = last != null && last.role == "assistant" && last.streaming &&
                                (last.content.isNotBlank() || last.reasoning.isNotBlank())
                            if (!streamingWithContent) {
                                AgentProgress(myPhase, 1)
                            }
                        }
                    }
                    if (msgs.isEmpty() && isRunning) {
                        item(key = "typing") {
                            Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                TypingDots()
                                Spacer(Modifier.width(10.dp))
                                Text("Agen berpikir…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    items(msgs.asReversed(), key = { it.id }) { m ->
                        when (m.role) {
                            "user" -> UserBubble(m)
                            "assistant" -> AssistantBubble(
                                m = m,
                                canRegenerate = m.id == lastAssistantId && !isRunning,
                                voiceOn = true,
                                speakingState = if (speakOwner == m.id) speakState else SpeakState.IDLE,
                                onRegenerate = { vm.regenerate(sessionId) },
                                onSpeak = { speaker.speak(m.content, m.id) },
                                onPauseSpeak = { speaker.pause() },
                                onResumeSpeak = { speaker.resume() },
                                onStopSpeak = { speaker.stop() },
                                onRetry = { vm.retry(sessionId) },
                            )
                            "tool" -> ToolResultCard(m)
                            else -> NoticePill(m.content)
                        }
                    }
                }
            }
        }

        // ---------------------------------------------------------- input
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier
                    .imePadding()
                    .navigationBarsPadding(),
            ) {
                // Pratinjau lampiran
                PendingAttachments(pending) { a ->
                    pending = pending.filterNot { it.id == a.id }
                    vm.deleteAttachmentFile(a)
                }
                if (hasImagePending && !visionOk) {
                    Text(
                        "Model ${provider?.model ?: "aktif"} ditandai tidak mendukung gambar. Ganti model atau aktifkan dukungan vision di tab Provider.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                // Saran custom command saat mengetik "/"
                AnimatedVisibility(visible = commandMatches.isNotEmpty() && input.startsWith("/")) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        commandMatches.forEach { c ->
                            AssistChip(
                                onClick = { input = c.name + " " },
                                label = { Text(c.name + " · " + c.description, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                shape = RoundedCornerShape(12.dp),
                            )
                        }
                    }
                }

                // Pemutar suara (putar / jeda / berhenti)
                Box(Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                    VoicePlayerBar(
                        state = speakState,
                        ownerId = speakOwner,
                        activeId = speakOwner,
                        text = speakText,
                        onPause = { speaker.pause() },
                        onResume = { speaker.resume() },
                        onStop = { speaker.stop() },
                    )
                }

                Row(
                    Modifier
                        .padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box {
                        IconButton(
                            onClick = { attachMenu = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Rounded.Add, "Lampiran", tint = MaterialTheme.colorScheme.primary)
                        }
                        DropdownMenu(expanded = attachMenu, onDismissRequest = { attachMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Gambar dari galeri") },
                                leadingIcon = { Icon(Icons.Rounded.Image, null) },
                                onClick = {
                                    attachMenu = false
                                    pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Ambil foto") },
                                leadingIcon = { Icon(Icons.Rounded.CameraAlt, null) },
                                onClick = { attachMenu = false; launchCamera() },
                            )
                            DropdownMenuItem(
                                text = { Text("Pilih file apa saja") },
                                leadingIcon = { Icon(Icons.Rounded.Description, null) },
                                onClick = { attachMenu = false; pickFiles.launch(arrayOf("*/*")) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(if (voice.listening.value) "Mendengarkan…" else "Tanya agen, atau ketik / untuk command…") },
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 6,
                    )
                    if (data.settings.voiceEnabled) {
                        FilledIconButton(
                            onClick = {
                                if (!voice.listening.value) voiceBase = input
                                voice.toggle()
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = if (voice.listening.value) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = if (voice.listening.value) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            modifier = Modifier.size(48.dp),
                        ) { Icon(Icons.Rounded.Mic, "Suara") }
                    }
                    FilledIconButton(
                        onClick = {
                            if (isRunning) vm.stop(sessionId) else doSend()
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        if (isRunning) Icon(Icons.Rounded.Stop, "Berhenti") else Icon(Icons.AutoMirrored.Rounded.Send, "Kirim")
                    }
                }
            }
        }
    }

    if (renaming) {
        var text by remember { mutableStateOf(session.title) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Ganti nama sesi") },
            text = { NxTextField(text, { text = it }, "Judul") },
            confirmButton = {
                TextButton(onClick = {
                    vm.renameSession(sessionId, text)
                    renaming = false
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Batal") } },
        )
    }

    if (editingProject) {
        ProjectDialog(session, vm) { editingProject = false }
    }
}

/** Dialog untuk mengubah folder & nama proyek sesi yang sudah ada. */
@Composable
private fun ProjectDialog(session: ChatSession, vm: AppViewModel, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var path by remember(session.id) { mutableStateOf(session.projectPath) }
    var name by remember(session.id) { mutableStateOf(session.projectName) }
    var picking by remember { mutableStateOf(false) }

    if (picking) {
        FolderPickerDialog(
            initial = path,
            onDismiss = { picking = false },
            onPick = { p ->
                path = p
                if (name.isBlank()) name = File(p).name
                picking = false
            },
            onRequestAccess = { com.nexus.agent.data.FileAccess.openSettings(ctx) },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Folder proyek", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Semua tool file/shell berjalan di folder ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { picking = true }, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Telusuri")
                    }
                    if (path.isNotBlank()) {
                        TextButton(onClick = {
                            vm.allowAllForSession(session.id)
                        }) { Text("Izinkan akses luar folder") }
                    }
                }
                NxTextField(path, { path = it }, "Path folder", mono = true)
                NxTextField(name, { name = it }, "Nama proyek")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.updateSessionProject(session.id, path, name)
                onDismiss()
            }) { Text("Simpan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}

@Composable
private fun EmptyChat(session: ChatSession, hasProvider: Boolean, onSuggestion: (String) -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(80.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(brandBrush()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            if (session.projectName.isNotBlank()) "Mulai di ${session.projectName}" else "Apa yang ingin Anda kerjakan?",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        if (session.projectPath.isNotBlank()) {
            Text(
                session.projectPath,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
        }
        Text(
            when {
                !hasProvider -> "Belum ada provider. Buka tab Provider untuk menambahkan endpoint OpenAI-compatible."
                session.mode == MODE_PLAN -> "Mode Plan: agen hanya membaca dan menyusun rencana."
                else -> "Mode Build: agen bisa membaca, menulis, dan menjalankan shell di folder proyek."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (hasProvider) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        if (hasProvider) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Suggestions.forEach { s ->
                    Surface(
                        onClick = { onSuggestion(s) },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(s, Modifier.padding(horizontal = 14.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}