package com.nexus.agent

import android.app.Application
import com.nexus.agent.agent.AgentEngine
import com.nexus.agent.data.Store
import com.nexus.agent.net.McpClient
import com.nexus.agent.service.AgentService
import com.nexus.agent.voice.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.io.File

class NexusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Graph.init(this)
    }
}

/** Service-locator sederhana untuk komponen yang hidup sepanjang proses aplikasi. */
object Graph {
    lateinit var app: Application
        private set
    lateinit var store: Store
        private set
    lateinit var engine: AgentEngine
        private set
    lateinit var speaker: Speaker
        private set

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun init(application: Application) {
        app = application
        store = Store(File(application.filesDir, "nexus_data.json"), scope)
        speaker = Speaker(application)
        engine = AgentEngine(store, application, scope)
        engine.onReply = { text ->
            if (store.state.value.settings.voiceReply) speaker.speak(text)
        }

        // Batas waktu tool MCP (>= 5 menit) selalu sinkron dengan Pengaturan.
        McpClient.configure(store.state.value.settings.mcpTimeoutSec)
        scope.launch {
            store.state.map { it.settings.mcpTimeoutSec }.distinctUntilChanged().collect { McpClient.configure(it) }
        }

        // Foreground service (WakeLock + WifiLock) menyala saat agen bekerja DAN salah satu benar:
        //  - "Background work" aktif, atau
        //  - sebuah tool sedang berjalan & "Tahan CPU/Wi-Fi saat tool berjalan" aktif (default).
        // Service dipertahankan 15 dtk setelah tool terakhir selesai agar tidak hidup-mati di antara tool.
        scope.launch {
            combine(
                engine.running,
                engine.toolActive,
                store.state.map { Pair(it.settings.backgroundWork, it.settings.keepAwakeOnTools) }.distinctUntilChanged(),
            ) { running, tools, flags ->
                running.isNotEmpty() && (flags.first || (flags.second && tools > 0))
            }
                .distinctUntilChanged()
                .transformLatest { on ->
                    if (on) {
                        emit(true)
                    } else {
                        delay(15_000)
                        emit(false)
                    }
                }
                .distinctUntilChanged()
                .collect { on ->
                    if (on) AgentService.start(application) else AgentService.stop(application)
                }
        }
    }
}
