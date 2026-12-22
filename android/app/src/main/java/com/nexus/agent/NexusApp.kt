package com.nexus.agent

import android.app.Application
import com.nexus.agent.agent.AgentEngine
import com.nexus.agent.data.Store
import com.nexus.agent.service.AgentService
import com.nexus.agent.voice.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
        // Jalankan foreground service selama agen bekerja dan "Background work" aktif.
        scope.launch {
            combine(
                engine.running,
                store.state.map { it.settings.backgroundWork }.distinctUntilChanged(),
            ) { running, bg -> running.isNotEmpty() && bg }
                .distinctUntilChanged()
                .collect { on ->
                    if (on) AgentService.start(application) else AgentService.stop(application)
                }
        }
    }
}
