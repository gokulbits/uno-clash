package dev.colorclash.app.feedback

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import dev.colorclash.app.R
import dev.colorclash.app.data.FeedbackSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.EnumMap
import kotlin.random.Random

/**
 * [minGapMillis] is how long this effect refuses to start again — for the reaction clips, their own
 * length, or six phones' worth of them turn into noise. Card sounds have no gap and overlap freely.
 * [ducksMusic] drops the music under a clip that has someone talking in it. [streamed] clips get
 * their own player: SoundPool keeps samples decoded in memory and quietly truncates anything past
 * about a megabyte, which is a few seconds of stereo. [varies] sounds come out a little different each
 * time, so twenty dealt cards don't sound like one sample on repeat.
 */
enum class Sfx(
    val res: Int,
    val minGapMillis: Long = 0,
    val ducksMusic: Boolean = false,
    val streamed: Boolean = false,
    val varies: Boolean = false,
) {
    SHUFFLE(R.raw.sfx_shuffle, varies = true),
    DEAL(R.raw.sfx_deal, varies = true),
    FLIP(R.raw.sfx_flip, varies = true),
    FLIP_DARK(R.raw.sfx_flip_dark),
    FLIP_LIGHT(R.raw.sfx_flip_light),
    LAND(R.raw.sfx_land, varies = true),
    DRAW(R.raw.sfx_draw, varies = true),
    SKIP(R.raw.sfx_skip),
    REVERSE(R.raw.sfx_reverse),
    WILD(R.raw.sfx_wild),
    LAST_CARD(R.raw.sfx_last_card),
    PENALTY(R.raw.sfx_penalty),
    WIN(R.raw.sfx_win),
    LOSE(R.raw.sfx_lose),
    YOUR_TURN(R.raw.sfx_turn),
    POP(R.raw.sfx_pop, 250, varies = true),
    TICK(R.raw.sfx_tick),
    // Not generated: the owner's own clips. Gaps are each clip's length, so one can't overlap itself.
    FAAA(R.raw.sfx_faaa, 2_600, ducksMusic = true),
    SUS(R.raw.sfx_sus, 4_700, ducksMusic = true, streamed = true),
    BRUH(R.raw.sfx_bruh, 900, ducksMusic = true),
    EH_EH_EH(R.raw.sfx_eh_eh_eh, 7_200, ducksMusic = true, streamed = true),
    QUACK(R.raw.sfx_quack, 1_200),
    PUNCH(R.raw.sfx_punch, 1_600),
    RIZZ(R.raw.sfx_rizz, 1_900, ducksMusic = true),
    SHOCKED(R.raw.sfx_shocked, 1_500, ducksMusic = true),
    WOWW(R.raw.sfx_woww, 4_300, ducksMusic = true, streamed = true),
}

/**
 * Short effects and the recorded call-outs through SoundPool, plus the optional music loop. All of it
 * follows the player's settings and stays quiet while the app is out of sight. Players and samples are
 * given back when the app goes to the background or the system asks for room. [pool], [voicePool],
 * [clips] and the music handle are main-thread only.
 */
class SoundEngine(private val context: Context, private val settings: StateFlow<FeedbackSettings>) : ComponentCallbacks2 {
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val speech = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val random = Random.Default

    private var pool: SoundPool? = null
    private var ids: Map<Sfx, Int> = emptyMap()
    private var visible = false
    private val lastPlayed = EnumMap<Sfx, Long>(Sfx::class.java)
    private var duckedUntil = 0L
    private var ducked = false
    /** Streamed clips in flight; main thread only. */
    private val clips = mutableListOf<MediaPlayer>()

    private var music: MusicThread? = null
    private var tense = false

    private var voicePool: SoundPool? = null
    private val voiceIds = HashMap<String, Int>()
    private val voiceReady = HashSet<Int>()
    private var voiceStream = 0
    /** A call-out whose sample is still decoding; it plays the moment it's ready unless another replaced it. */
    private var voiceWaiting: Pair<Int, VoiceLine>? = null

    init {
        loadSamples()
    }

    /** [pan] runs from -1 (left) to 1 (right); [pitch] 1 is as recorded. */
    fun play(sfx: Sfx, volume: Float = 1f, pan: Float = 0f, pitch: Float = 1f) {
        // Friends' reactions keep arriving while the app is in a pocket, and shouldn't shout from it.
        if (!visible || !settings.value.sound) return
        val now = SystemClock.uptimeMillis()
        if (!canPlayAgain(lastPlayed[sfx], now, sfx.minGapMillis)) return
        lastPlayed[sfx] = now
        val level = volume * if (sfx.varies) jitterVolume(random) else 1f
        val (left, right) = stereo(level, pan)
        if (sfx.streamed) {
            stream(sfx, left, right)
        } else {
            val rate = (pitch * if (sfx.varies) jitterRate(random) else 1f).coerceIn(0.5f, 2f)
            val active = pool ?: loadSamples()
            ids[sfx]?.let { active.play(it, left, right, 1, 0, rate) }
        }
        if (sfx.ducksMusic) duckUnder(sfx.minGapMillis)
    }

    /** SoundPool decodes on its own worker, so this doesn't block; the first play after a reload can be silent. */
    private fun loadSamples(): SoundPool {
        val fresh = SoundPool.Builder().setMaxStreams(MAX_STREAMS).setAudioAttributes(attributes).build()
        ids = Sfx.entries.filterNot { it.streamed }.associateWith { fresh.load(context, it.res, 1) }
        pool = fresh
        return fresh
    }

    /**
     * Plays the recorded call-out for [spoken]. Returns false when there's no recording, so the caller
     * can fall back to text-to-speech. A newer call-out cuts the one still talking, like the old flush.
     */
    fun speak(spoken: String): Boolean {
        val line = VOICE_LINES[voiceKey(spoken)] ?: return false
        if (!visible) return true
        val active = voicePool ?: loadVoices()
        val id = voiceIds.getOrPut(voiceKey(spoken)) { active.load(context, line.res, 1) }
        if (voiceStream != 0) active.stop(voiceStream)
        voiceStream = 0
        if (id in voiceReady) startVoice(active, id, line) else voiceWaiting = id to line
        return true
    }

    /**
     * The everyday call-outs decode up front, a few hundred KB; the rarer stack totals load the first
     * time they come up, which costs a frame or two of delay once.
     */
    private fun loadVoices(): SoundPool {
        val fresh = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(speech).build()
        voiceIds.clear()
        voiceReady.clear()
        fresh.setOnLoadCompleteListener { p, id, status ->
            if (status != 0) return@setOnLoadCompleteListener
            voiceReady += id
            val waiting = voiceWaiting
            if (waiting != null && waiting.first == id) {
                voiceWaiting = null
                startVoice(p, id, waiting.second)
            }
        }
        VOICE_LINES.filterKeys(::preloadVoice).forEach { (key, line) -> voiceIds[key] = fresh.load(context, line.res, 1) }
        voicePool = fresh
        return fresh
    }

    private fun startVoice(pool: SoundPool, id: Int, line: VoiceLine) {
        voiceStream = pool.play(id, 1f, 1f, 2, 0, 1f)
        duckUnder(line.millis + 150L)
    }

    /**
     * A clip too long for the pool, on its own player. Prepared off the main thread: the old
     * MediaPlayer.create() ran the resource open and prepare inline and dropped frames mid-game.
     */
    private fun stream(sfx: Sfx, left: Float, right: Float) {
        io.launch {
            val player = runCatching { prepared(sfx.res) { setVolume(left, right) } }.getOrNull() ?: return@launch
            withContext(Dispatchers.Main) {
                if (!settings.value.sound) return@withContext runCatching { player.release() }.let { }
                player.setOnCompletionListener { finished(it) }
                // Without this a clip that fails would sit in `clips` forever, holding a codec.
                player.setOnErrorListener { failed, _, _ -> finished(failed); true }
                clips += player
                player.start()
            }
        }
    }

    private fun prepared(res: Int, setUp: MediaPlayer.() -> Unit): MediaPlayer = MediaPlayer().apply {
        setAudioAttributes(attributes)
        context.resources.openRawResourceFd(res).use { fd ->
            setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            prepare()
        }
        setUp()
    }

    /** Main thread only, like [clips]. */
    private fun finished(player: MediaPlayer) {
        clips -= player
        runCatching { player.release() }
    }

    /** Hold the music down until the clip is done; a later clip extends the dip, never cuts it short. */
    private fun duckUnder(millis: Long) {
        val until = SystemClock.uptimeMillis() + millis
        duckedUntil = maxOf(duckedUntil, until)
        duckMusic(true)
        main.postDelayed({ if (SystemClock.uptimeMillis() >= duckedUntil) duckMusic(false) }, millis + 50)
    }

    /** Call when the app comes to the front and leaves it. Nothing plays while it's out of sight. */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        refreshMusic()
    }

    fun refreshMusic() {
        if (visible && settings.value.music) startMusic() else stopMusic()
    }

    /** Someone is down to one card: the music quickens a touch and comes up a little. */
    fun setTension(tense: Boolean) {
        main.post {
            this.tense = tense
            applyMusicLevel()
        }
    }

    private fun startMusic() {
        if (music?.isAlive == true && music?.stopping == false) return
        // A thread still fading out is left to finish; the new one fades in over it.
        music = MusicThread(context, R.raw.music_loop, attributes).also {
            it.start()
        }
        applyMusicLevel()
    }

    private fun stopMusic() {
        music?.stopping = true
        music = null
    }

    private fun applyMusicLevel() {
        val m = music ?: return
        m.gain = musicGain(ducked, tense)
        m.speed = if (tense) TENSE_SPEED else 1f
    }

    /** Turns the music right down while a card effect is being called out, then back up. Any thread. */
    fun duckMusic(ducked: Boolean) {
        main.post {
            this.ducked = ducked
            applyMusicLevel()
        }
    }

    /** Hands everything back. There is no reliable app-level teardown on Android, so this is for tests. */
    fun release() {
        main.post {
            stopMusic()
            clips.toList().forEach { finished(it) }
            pool?.release()
            pool = null
            ids = emptyMap()
            releaseVoices()
        }
    }

    private fun releaseVoices() {
        voicePool?.release()
        voicePool = null
        voiceIds.clear()
        voiceReady.clear()
        voiceWaiting = null
        voiceStream = 0
    }

    /**
     * Only UI_HIDDEN and BACKGROUND still arrive on current Android; the finer levels are
     * deprecated and no longer delivered. Out of sight means the music thread and the streamed
     * players go; the pooled samples stay, because the host keeps playing with the screen off.
     */
    override fun onTrimMemory(level: Int) {
        if (level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return
        main.post {
            stopMusic()
            clips.toList().forEach { finished(it) }
        }
    }

    /** Last call before the process is killed: the decoded samples go too, and reload on next play. */
    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        main.post {
            stopMusic()
            clips.toList().forEach { finished(it) }
            pool?.release()
            pool = null
            ids = emptyMap()
            releaseVoices()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    private companion object {
        // Dealing overlaps a lot of short sounds.
        const val MAX_STREAMS = 8
        const val TENSE_SPEED = 1.06f
    }
}

/**
 * The music loop on a plain AudioTrack fed by [LoopMixer]: loops with no gap (MediaPlayer's own
 * looping leaves a hitch on plenty of phones), fades in and out instead of cutting, and glides between
 * volumes. It writes 40 ms at a time and sleeps in between, so it costs next to nothing. Setting
 * [stopping] fades it out, and the thread then lets go of everything by itself.
 */
private class MusicThread(private val context: Context, private val res: Int, private val attributes: AudioAttributes) : Thread("music") {
    @Volatile var gain = 0f
    @Volatile var speed = 1f
    @Volatile var stopping = false

    override fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val pcm = runCatching { context.resources.openRawResource(res).use { readWav(it.readBytes()) } }.getOrNull() ?: return
        if (stopping) return
        val minimum = AudioTrack.getMinBufferSize(pcm.sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(pcm.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                // About 120 ms queued: enough to ride out a busy frame, short enough that a dip is heard at once.
                .setBufferSizeInBytes(maxOf(minimum, pcm.sampleRate * 2 * 12 / 100))
                .build()
        }.getOrNull() ?: return
        val mixer = LoopMixer(pcm.samples, pcm.sampleRate)
        val chunk = ShortArray(pcm.sampleRate / 25)
        try {
            track.play()
            while (true) {
                mixer.gainTarget = if (stopping) 0f else gain
                mixer.speedTarget = speed
                mixer.fill(chunk)
                if (track.write(chunk, 0, chunk.size) < 0) break
                if (stopping && mixer.gain < SILENT) break
            }
        } finally {
            runCatching { track.pause() }
            runCatching { track.flush() }
            track.release()
        }
    }

    private companion object {
        const val SILENT = 0.002f
    }
}

/** How loud the music should sit. */
fun musicGain(ducked: Boolean, tense: Boolean): Float = when {
    ducked -> 0.05f
    tense -> 0.24f
    else -> 0.2f
}
