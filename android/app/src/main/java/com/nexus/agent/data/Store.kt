package com.nexus.agent.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** Penyimpanan tunggal (JSON di filesDir) dengan StateFlow reaktif dan penulisan debounce. */
class Store(private val file: File, scope: CoroutineScope) {
    private val saveTrigger = Channel<Unit>(Channel.CONFLATED)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppData> = _state.asStateFlow()
    private val writeLock = Any()

    init {
        scope.launch(Dispatchers.IO) {
            for (ignored in saveTrigger) {
                delay(900)
                flush()
            }
        }
    }

    fun update(block: (AppData) -> AppData) {
        _state.update(block)
        saveTrigger.trySend(Unit)
    }

    fun flush() {
        synchronized(writeLock) {
            runCatching {
                val json = AppJson.encodeToString(AppData.serializer(), _state.value)
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(file)) {
                    file.writeText(json)
                    tmp.delete()
                }
            }
        }
    }

    private fun load(): AppData {
        val fresh = AppData(rules = defaultRules(), commands = defaultCommands())
        return try {
            if (!file.exists()) {
                fresh
            } else {
                val raw = file.readText()
                val d = AppJson.decodeFromString(AppData.serializer(), raw)
                val withCommands = if (raw.contains("\"commands\"")) d else d.copy(commands = defaultCommands())
                withCommands.copy(
                    sessions = withCommands.sessions.map { s ->
                        s.copy(messages = s.messages.map { m -> if (m.streaming) m.copy(streaming = false) else m })
                    },
                )
            }
        } catch (e: Exception) {
            // Simpan salinan file rusak agar data lama tidak hilang tertimpa saat flush berikutnya.
            runCatching {
                file.renameTo(File(file.parentFile, file.name + ".corrupt-" + System.currentTimeMillis()))
            }
            fresh
        }
    }
}
