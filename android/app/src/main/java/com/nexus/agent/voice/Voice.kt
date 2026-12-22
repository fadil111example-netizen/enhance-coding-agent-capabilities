package com.nexus.agent.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class SpeakState { IDLE, SPEAKING, PAUSED }

/**
 * Text-to-speech untuk membacakan jawaban agen.
 * Teks dipecah per kalimat agar tombol jeda / lanjut / berhenti bekerja mulus.
 */
class Speaker(context: Context) {
    private var ready = false
    private var tts: TextToSpeech? = null
    private var pending: String? = null

    private val lock = Any()
    private val chunks = mutableListOf<String>()
    private var index = 0
    private var token = 0
    private var paused = false

    private val _state = MutableStateFlow(SpeakState.IDLE)
    val state: StateFlow<SpeakState> = _state.asStateFlow()

    /** Teks yang sedang dibacakan (untuk pemutar mini di chat). */
    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text.asStateFlow()

    /** Id pemilik suara aktif, mis. id pesan di chat. */
    private val _activeId = MutableStateFlow("")
    val activeId: StateFlow<String> = _activeId.asStateFlow()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                runCatching { tts?.language = Locale.getDefault() }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = handleDone(utteranceId)
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {}
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = handleDone(utteranceId)
                    override fun onError(utteranceId: String?, errorCode: Int) = handleDone(utteranceId)
                })
                pending?.let { t ->
                    pending = null
                    speak(t)
                }
            }
        }
    }

    private fun handleDone(utteranceId: String?) {
        synchronized(lock) {
            if (utteranceId != "nexus-$token-$index") return
            if (paused) return
            index++
            if (index < chunks.size) {
                speakChunkLocked()
            } else {
                resetLocked()
            }
        }
    }

    private fun resetLocked() {
        chunks.clear()
        index = 0
        paused = false
        _state.value = SpeakState.IDLE
        _text.value = ""
        _activeId.value = ""
    }

    private fun speakChunkLocked() {
        val t = tts ?: return
        val chunk = chunks.getOrNull(index) ?: run { resetLocked(); return }
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "nexus-$token-$index")
        }
        runCatching { t.speak(chunk, TextToSpeech.QUEUE_FLUSH, params, "nexus-$token-$index") }
    }

    /** Pecah markdown menjadi potongan kalimat pendek yang enak dibacakan. */
    private fun cleanChunks(markdown: String): List<String> {
        val clean = markdown
            .replace(Regex("(?s)```.*?```"), " (blok kode) ")
            .replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), " (gambar) ")
            .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
            .replace(Regex("[*_`#>|]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(6000)
        if (clean.isEmpty()) return emptyList()
        val sentences = Regex("[^.!?…]+[.!?…]*").findAll(clean).map { it.value.trim() }.filter { it.isNotEmpty() }.toMutableList()
        if (sentences.isEmpty()) return listOf(clean.take(600))
        // Gabungkan kalimat yang terlalu pendek agar tidak terlalu banyak jeda.
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        for (s in sentences) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(s)
            if (sb.length >= 160) {
                out += sb.toString()
                sb.clear()
            }
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out.flatMap { if (it.length > 600) it.chunked(600) else listOf(it) }
    }

    /** Bacakan teks. [ownerId] dipakai UI untuk menandai pesan yang sedang dibacakan. */
    fun speak(markdown: String, ownerId: String = "") {
        val parts = cleanChunks(markdown)
        if (parts.isEmpty()) return
        if (!ready) {
            pending = markdown
            _activeId.value = ownerId
            _text.value = markdown.take(300)
            _state.value = SpeakState.SPEAKING
            return
        }
        synchronized(lock) {
            token++
            chunks.clear()
            chunks.addAll(parts)
            index = 0
            paused = false
            _activeId.value = ownerId
            _text.value = markdown.take(300)
            _state.value = SpeakState.SPEAKING
            speakChunkLocked()
        }
    }

    /** Jeda pembacaan; posisi kalimat dipertahankan. */
    fun pause() {
        synchronized(lock) {
            if (_state.value != SpeakState.SPEAKING) return
            paused = true
            _state.value = SpeakState.PAUSED
            runCatching { tts?.stop() }
        }
    }

    /** Lanjutkan dari kalimat tempat jeda. */
    fun resume() {
        if (!ready) return
        synchronized(lock) {
            if (!paused || chunks.isEmpty()) return
            paused = false
            _state.value = SpeakState.SPEAKING
            speakChunkLocked()
        }
    }

    /** Tombol putar/jeda: mulai, jeda, atau lanjutkan. */
    fun toggle(ownerId: String, markdown: String) {
        val st = _state.value
        when {
            st == SpeakState.IDLE || _activeId.value != ownerId -> speak(markdown, ownerId)
            st == SpeakState.SPEAKING -> pause()
            st == SpeakState.PAUSED -> resume()
        }
    }

    fun stop() {
        synchronized(lock) {
            token++
            resetLocked()
        }
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }
}

class VoiceController(val listening: State<Boolean>, val toggle: () -> Unit)

/** Input suara (speech-to-text). [onResult] menerima teks parsial dan final. */
@Composable
fun rememberVoice(onResult: (text: String, final: Boolean) -> Unit): VoiceController {
    val ctx = LocalContext.current
    val listening = remember { mutableStateOf(false) }
    val latest = rememberUpdatedState(onResult)
    val recognizer = remember {
        if (SpeechRecognizer.isRecognitionAvailable(ctx)) SpeechRecognizer.createSpeechRecognizer(ctx) else null
    }

    DisposableEffect(recognizer) {
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) {
                listening.value = false
            }

            override fun onResults(results: Bundle?) {
                listening.value = false
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isNotBlank()) latest.value(t, true)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isNotBlank()) latest.value(t, false)
            }
        })
        onDispose { recognizer?.destroy() }
    }

    fun begin() {
        if (recognizer == null) {
            Toast.makeText(ctx, "Pengenalan suara tidak tersedia di perangkat ini", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        }
        recognizer.startListening(intent)
        listening.value = true
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else Toast.makeText(ctx, "Izin mikrofon ditolak", Toast.LENGTH_SHORT).show()
    }

    return remember(recognizer) {
        VoiceController(listening) {
            if (listening.value) {
                recognizer?.stopListening()
                listening.value = false
            } else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                begin()
            } else {
                launcher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}
