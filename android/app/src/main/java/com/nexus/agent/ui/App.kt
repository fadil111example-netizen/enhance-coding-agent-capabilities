package com.nexus.agent.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nexus.agent.agent.ApprovalResult

private data class TabItem(val label: String, val icon: ImageVector)

private val Tabs = listOf(
    TabItem("Sesi", Icons.Rounded.ChatBubble),
    TabItem("Provider", Icons.Rounded.Cloud),
    TabItem("MCP", Icons.Rounded.Hub),
    TabItem("Skill", Icons.Rounded.AutoAwesome),
    TabItem("Atur", Icons.Rounded.Settings),
)

@Composable
fun NexusRoot(vm: AppViewModel) {
    val data by vm.data.collectAsState()
    NexusTheme(data.settings.palette, data.settings.darkMode) {
        val nav = rememberNavController()
        val snackbar = remember { SnackbarHostState() }
        LaunchedEffect(Unit) { vm.events.collect { snackbar.showSnackbar(it) } }

        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            NavHost(
                navController = nav,
                startDestination = "main",
                enterTransition = { slideInHorizontally(tween(280)) { it / 10 } + fadeIn(tween(280)) },
                exitTransition = { fadeOut(tween(160)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { slideOutHorizontally(tween(240)) { it / 10 } + fadeOut(tween(200)) },
            ) {
                composable("main") {
                    MainTabs(vm, onOpenChat = { nav.navigate("chat/$it") })
                }
                composable(
                    "chat/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType }),
                ) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    ChatScreen(vm, id, onBack = { nav.popBackStack() })
                }
            }
            SnackbarHost(
                snackbar,
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 84.dp),
            )
            ApprovalDialog(vm)
        }
    }
}

@Composable
private fun MainTabs(vm: AppViewModel, onOpenChat: (String) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
                Tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { pad ->
        AnimatedContent(
            targetState = tab,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
            label = "tabs",
        ) { t ->
            when (t) {
                0 -> SessionsScreen(vm, pad, onOpenChat)
                1 -> ProvidersScreen(vm, pad)
                2 -> McpScreen(vm, pad)
                3 -> SkillsScreen(vm, pad)
                else -> SettingsScreen(vm, pad)
            }
        }
    }
}

@Composable
private fun ApprovalDialog(vm: AppViewModel) {
    val req by vm.approval.collectAsState()
    val r = req ?: return
    val cs = MaterialTheme.colorScheme
    val outside = r.outsideFolder
    AlertDialog(
        onDismissRequest = { vm.resolveApproval(ApprovalResult.DENY) },
        icon = { Icon(Icons.Rounded.Shield, null, tint = if (outside) cs.tertiary else cs.primary) },
        title = {
            Text(
                if (outside) "Izinkan akses di luar folder proyek?" else "Izinkan tool ini?",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (outside) {
                    Text(
                        "Agen ingin menyentuh path di luar folder proyek sesi ini:",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        r.target.ifBlank { "?" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = cs.tertiary,
                    )
                } else {
                    Text("Agen ingin menjalankan:", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        r.tool.key,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                        color = cs.primary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Sumber: ${r.tool.source}",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            when (r.tool.category) {
                                "shell" -> "menjalankan perintah"
                                "tulis" -> "mengubah file"
                                "jaringan" -> "akses jaringan"
                                "mcp" -> "tool MCP"
                                else -> "membaca"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onPrimaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(cs.primaryContainer)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                if (r.reason.isNotBlank()) {
                    Text(
                        r.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (r.tool.description.isNotBlank() && !outside) {
                    Text(r.tool.description.take(200), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Text("Argumen:", style = MaterialTheme.typography.labelMedium)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .background(cs.surfaceVariant, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        r.args.ifBlank { "{}" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
                Text(
                    "Tips: aktifkan \"Auto izinkan semua\" di Pengaturan bila tidak ingin ditanya terus.",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.outline,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { vm.resolveApproval(ApprovalResult.ALWAYS) }) {
                    Text(if (outside) "Izinkan folder ini untuk sesi ini" else "Izinkan untuk sesi ini")
                }
                Button(onClick = { vm.resolveApproval(ApprovalResult.ALLOW_ONCE) }) { Text("Izinkan sekali") }
            }
        },
        dismissButton = {
            TextButton(onClick = { vm.resolveApproval(ApprovalResult.DENY) }) { Text("Tolak") }
        },
    )
}
