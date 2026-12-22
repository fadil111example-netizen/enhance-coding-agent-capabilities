package com.nexus.agent.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.agent.agent.AgentPhase
import com.nexus.agent.data.Attachment
import com.nexus.agent.data.ChatMessage
import com.nexus.agent.data.McpTool
import com.nexus.agent.data.ToolCall
import com.nexus.agent.voice.SpeakState
import java.io.File

/** Label pendek penyebab error untuk ditampilkan di dekat pesan. */
fun errorLabel(code: String): String = when (code) {
    "timeout" -> "Batas waktu"
    "connect" -> "Tidak tersambung"
    "dns" -> "Alamat tidak ditemukan"
    "tls" -> "TLS gagal"
    "socket" -> "Koneksi terputus"
    "io" -> "Jaringan"
    "auth" -> "API key"
    "notfound" -> "URL/model salah"
    "toolarge" -> "Terlalu besar"
    "vision" -> "Butuh model vision"
    "limit" -> "Limit kuota"
    "server" -> "Server provider"
    "noprovider" -> "Belum ada provider"
    "" -> "Gagal"
    else -> code
}

fun humanSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
}

@Composable
fun AttachmentThumb(a: Attachment, size: Int = 64) {
    val bitmap = remember(a.path) {
        runCatching { BitmapFactory.decodeFile(a.path)?.asImageBitmap() }.getOrNull()
    }
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap, a.name, Modifier.size(size.dp), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Rounded.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Pratinjau lampiran yang menunggu dikirim; tiap item bisa dihapus. */
@Composable
fun PendingAttachments(list: List<Attachment>, onRemove: (Attachment) -> Unit) {
    AnimatedVisibility(visible = list.isNotEmpty()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            list.take(6).forEach { a ->
                Box {
                    if (a.kind == "image") {
                        AttachmentThumb(a)
                    } else {
                        Column(
                            Modifier
                                .widthIn(max = 150.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.height(4.dp))
                            Text(a.name, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(humanSize(a.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                            .clickable { onRemove(a) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, "Hapus lampiran", tint = MaterialTheme.colorScheme.onError, modifier = Modifier.size(14.dp))
                    }
                }
            }
            if (list.size > 6) {
                Text("+${list.size - 6} lagi", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Lampiran yang sudah terkirim di dalam bubble pengguna. */
@Composable
fun MessageAttachments(list: List<Attachment>) {
    if (list.isEmpty()) return
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        list.take(4).forEach { a ->
            if (a.kind == "image") {
                AttachmentThumb(a, 52)
            } else {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.2f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        a.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        maxLines = 1,
                        modifier = Modifier.widthIn(max = 120.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun UserBubble(m: ChatMessage) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Box(
            Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp))
                .background(brandBrush())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column {
                if (m.content.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            m.content,
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                        )
                    }
                }
                MessageAttachments(m.attachments)
            }
        }
    }
}

/**
 * Indikator fase agen: orb berdenyut + label fase + langkah.
 * Dipakai saat agen sedang berpikir/menjalankan tool agar terlihat hidup.
 */
@Composable
fun AgentProgress(phase: AgentPhase?, step: Int = 0) {
    val cs = MaterialTheme.colorScheme
    val t = rememberInfiniteTransition(label = "phase")
    val spin = t.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "spin",
    ).value
    val pulse = t.animateFloat(
        0.55f, 1f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse",
    ).value
    val sweep = t.animateFloat(
        -0.3f, 1.3f,
        infiniteRepeatable(tween(1700, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    ).value

    val label = phase?.label ?: "Agen sedang berpikir…"
    val detail = phase?.detail.orEmpty()
    val kind = phase?.kind ?: "think"

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(44.dp)
                        .rotate(spin)
                        .clip(CircleShape)
                        .background(
                            Brush.sweepGradient(
                                listOf(cs.primary.copy(alpha = 0.05f), cs.primary, cs.secondary, cs.primary.copy(alpha = 0.05f)),
                            ),
                        ),
                )
                Box(
                    Modifier
                        .size((30 * pulse).dp)
                        .clip(CircleShape)
                        .background(cs.surfaceContainer),
                )
                Icon(
                    when (kind) {
                        "tool" -> Icons.Rounded.Build
                        "write" -> Icons.Rounded.AutoAwesome
                        "review" -> Icons.Rounded.Visibility
                        "connect" -> Icons.Rounded.VolumeUp
                        else -> Icons.Rounded.Psychology
                    },
                    null,
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (detail.isNotBlank()) {
                    Text(
                        detail,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // Garis progres bergerak (indeterminate) dengan gradasi merek.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(cs.surfaceVariant),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(0.42f)
                            .height(3.dp)
                            .padding(start = (sweep * 120).dp.coerceAtLeast(0.dp))
                            .clip(RoundedCornerShape(50))
                            .background(brandBrush()),
                    )
                }
                if (step > 0) {
                    Text(
                        "Langkah $step",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.outline,
                    )
                }
            }
        }
    }
}

/** Panel pemutar suara: putar/jeda/berhenti untuk jawaban agen. */
@Composable
fun VoicePlayerBar(
    state: SpeakState,
    ownerId: String,
    activeId: String,
    text: String,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
) {
    if (state == SpeakState.IDLE) return
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.primaryContainer.copy(alpha = 0.7f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.VolumeUp, null, tint = cs.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (state == SpeakState.PAUSED) "Suara dijeda" else "Membacakan jawaban",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (activeId == ownerId && text.isNotBlank()) {
                        Text(
                            text.replace("\n", " "),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state == SpeakState.PAUSED) {
                    IconButton(onClick = onResume, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.PlayArrow, "Lanjutkan", tint = cs.primary)
                    }
                } else {
                    IconButton(onClick = onPause, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Pause, "Jeda", tint = cs.primary)
                    }
                }
                IconButton(onClick = onStop, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Stop, "Berhenti", tint = cs.error)
                }
            }
        }
    }
}

@Composable
fun AssistantBubble(
    m: ChatMessage,
    canRegenerate: Boolean,
    voiceOn: Boolean,
    speakingState: SpeakState,
    onRegenerate: () -> Unit,
    onSpeak: () -> Unit,
    onPauseSpeak: () -> Unit = {},
    onResumeSpeak: () -> Unit = {},
    onStopSpeak: () -> Unit = {},
    onRetry: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(brandBrush()),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.AutoAwesome, null, tint = cs.onPrimary, modifier = Modifier.size(14.dp)) }
            Spacer(Modifier.width(8.dp))
            Text(
                m.providerName ?: "Nexus",
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (m.isError && m.errorCode.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    errorLabel(m.errorCode),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onErrorContainer,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(cs.errorContainer)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp),
            color = if (m.isError) cs.errorContainer else cs.surfaceContainer,
            border = BorderStroke(1.dp, if (m.isError) cs.error.copy(alpha = 0.4f) else cs.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (m.reasoning.isNotBlank()) ReasoningBlock(m.reasoning, m.streaming && m.content.isBlank())
                if (m.content.isNotBlank()) {
                    SelectionContainer {
                        MarkdownText(m.content, color = if (m.isError) cs.onErrorContainer else cs.onSurface)
                    }
                } else if (m.streaming && m.reasoning.isBlank()) {
                    TypingDots()
                }
                m.toolCalls.forEach { ToolCallChip(it) }
                if (m.isError && m.id.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRetry, shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Coba lagi")
                        }
                        TextButton(onClick = { copyToClipboard(ctx, m.content) }) { Text("Salin pesan") }
                    }
                }
            }
        }
        if (!m.streaming && m.content.isNotBlank() && !m.isError) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallAction(Icons.Rounded.ContentCopy, "Salin") { copyToClipboard(ctx, m.content) }
                if (voiceOn) {
                    if (speakingState != SpeakState.IDLE) {
                        if (speakingState == SpeakState.PAUSED) {
                            SmallAction(Icons.Rounded.PlayArrow, "Lanjutkan bacaan", onResumeSpeak)
                        } else {
                            SmallAction(Icons.Rounded.Pause, "Jeda bacaan", onPauseSpeak)
                        }
                        SmallAction(Icons.Rounded.Stop, "Berhenti", onStopSpeak)
                    } else {
                        SmallAction(Icons.Rounded.VolumeUp, "Bacakan", onSpeak)
                    }
                }
                if (canRegenerate) SmallAction(Icons.Rounded.Refresh, "Ulangi", onRegenerate)
            }
        }
    }
}

@Composable
fun SmallAction(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(34.dp)) {
        Icon(icon, desc, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun ReasoningBlock(text: String, thinking: Boolean) {
    var open by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cs.surfaceVariant.copy(alpha = 0.7f))
            .clickable { open = !open }
            .padding(10.dp)
            .animateContentSize(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Psychology, null, tint = cs.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (thinking) "Sedang berpikir…" else "Proses berpikir", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = cs.onSurfaceVariant)
        }
        AnimatedVisibility(open || thinking) {
            Text(
                text.trim(),
                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                color = cs.onSurfaceVariant,
                maxLines = if (open) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
fun ToolCallChip(call: ToolCall) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(cs.primaryContainer.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Build, null, tint = cs.primary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(call.name, style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace), color = cs.onPrimaryContainer)
            Text(
                call.arguments,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = cs.onPrimaryContainer.copy(alpha = 0.7f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ToolResultCard(m: ChatMessage) {
    var open by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, if (m.isError) cs.error.copy(alpha = 0.5f) else cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(),
    ) {
        Column(
            Modifier
                .clickable { open = !open }
                .padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (m.isError) Icons.Rounded.Error else Icons.Rounded.CheckCircle,
                    null,
                    tint = if (m.isError) cs.error else Color(0xFF22C55E),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${m.toolName ?: "tool"} · ${if (m.isError) "gagal" else "selesai"}",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.weight(1f),
                )
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = cs.onSurfaceVariant)
            }
            Text(
                m.content,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = cs.onSurfaceVariant,
                maxLines = if (open) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
fun NoticePill(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

/** Saran isi folder proyek yang bisa dipakai sebagai folder sesi. */
@Composable
fun ProjectBadge(name: String, path: String, mode: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainerHigh,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Build,
                null,
                tint = cs.primary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Column {
                Text(
                    name.ifBlank { "Folder belum dipilih" },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        path.isBlank() -> "Ketuk untuk memilih folder"
                        mode == "plan" -> "Plan · $path"
                        else -> "Build · $path"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun ToolPickerRow(tool: McpTool, selected: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(tool.name, style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tool.description.isNotBlank()) {
                Text(
                    tool.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun AssistLabel(text: String) {
    AssistChip(onClick = {}, label = { Text(text) }, shape = RoundedCornerShape(12.dp))
}
