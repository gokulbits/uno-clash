package dev.colorclash.app.feedback

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import dev.colorclash.app.data.FeedbackSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Calls out card effects. Recorded clips come first ([clips] says whether it had one); the phone's
 * text-to-speech only covers what wasn't recorded, like a stack past sixty. The engine is a whole
 * separate process, so it isn't bound until the first time it's needed, and that first line is lost.
 * [onSpeaking] hears when speech starts and stops, so the music can make room for it.
 */
class Announcer(
    context: Context,
    private val settings: StateFlow<FeedbackSettings>,
    private val io: CoroutineScope,
    private val clips: (String) -> Boolean,
    private val onSpeaking: (Boolean) -> Unit = {},
) {
    private val appContext = context.applicationContext
    @Volatile private var ready = false
    @Volatile private var tts: TextToSpeech? = null

    private fun bind() {
        if (tts != null) return
        // The init callback lands on the main thread, and picking a language is blocking IPC to the engine.
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) io.launch { runCatching { start() } }
        }
    }

    private fun start() {
        val engine = tts ?: return
        val locale = Locale.getDefault().takeIf { engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE } ?: Locale.US
        engine.setLanguage(locale)
        runCatching { engine.voices }.getOrNull()?.let { bestVoice(it, locale) }?.let { engine.voice = it }
        engine.setSpeechRate(1.1f)
        engine.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        // Counted, because a flushed call-out can report stopping after the next one has started.
        val speaking = AtomicInteger()
        fun ended() = onSpeaking(speaking.updateAndGet { (it - 1).coerceAtLeast(0) } > 0)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = onSpeaking(speaking.incrementAndGet() > 0)
            override fun onDone(utteranceId: String?) = ended()
            override fun onStop(utteranceId: String?, interrupted: Boolean) = ended()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = ended()
        })
        ready = true
    }

    fun say(text: String) {
        if (!settings.value.voice) return
        if (clips(text)) {
            // A recording took over; don't let an older spoken line talk over it.
            if (ready) tts?.stop()
            return
        }
        bind()
        if (!ready) return
        // Flush: if the table moves fast, the latest call-out is the one worth hearing.
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, LOUD, UTTERANCE_ID)
    }

    /** Lets go of the bound engine process. There is no app-level teardown hook, so this is for tests. */
    fun shutdown() {
        ready = false
        tts?.let { runCatching { it.shutdown() } }
        tts = null
    }

    private companion object {
        const val UTTERANCE_ID = "announce"
        val LOUD = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f) }
    }
}

/**
 * The engine's default is often its plainest voice. Prefer one that's installed and offline, in the
 * phone's own accent, at the highest quality and then the lowest latency.
 */
private fun bestVoice(voices: Set<Voice>, locale: Locale): Voice? = voices
    .filter { it.locale.language == locale.language && !it.isNetworkConnectionRequired }
    .filterNot { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty() }
    .maxWithOrNull(compareBy<Voice>({ it.locale.country == locale.country }, { it.quality }, { -it.latency }))
