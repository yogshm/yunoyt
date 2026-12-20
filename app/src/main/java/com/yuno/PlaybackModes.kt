package com.yuno

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Playback speed (Derek, 2026-10-13): 0.5–3× in 0.05 steps, from the speed panel under the
 * video. Normally a speed belongs to one video and the next one starts at 1×. With "Remember
 * for every video" it is saved and every video starts at it, until it is set back to 1×,
 * which ends remembering. Applied in the service (`SpeedKeeper`), so a queue advancing in
 * the background follows it too. Pitch is never changed.
 */
object PlaybackSpeed {
    const val MIN = 0.25f
    const val MAX = 4.0f
    const val STEP = 0.05f
    /** Holding a finger on the video's right side plays at this, until it lifts. */
    const val HOLD = 2f
    val PRESETS = listOf(1f, 1.25f, 1.5f, 2f, 3f, 4f)
    /** Steps from [MIN] to [MAX]. */
    val LAST_STEP = ((MAX - MIN) / STEP).roundToInt()

    private const val KEY_REMEMBER = "speed_remember"
    private const val KEY_SPEED = "speed_saved"
    private const val KEY_MUSIC = "speed_music_normal"
    private var prefs: SharedPreferences? = null

    var remember by mutableStateOf(false)
        private set
    /** The remembered speed (meaningful while [remember]). */
    var saved by mutableFloatStateOf(1f)
        private set
    /**
     * Music plays at 1× even while a speed is remembered (#35), and the next video that isn't
     * music is back at the remembered speed. On unless turned off in Settings › Playback.
     */
    var musicAtNormal by mutableStateOf(true)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        remember = prefs?.getBoolean(KEY_REMEMBER, false) == true
        saved = snap(prefs?.getFloat(KEY_SPEED, 1f) ?: 1f)
        musicAtNormal = prefs?.getBoolean(KEY_MUSIC, true) != false
    }

    /** What a video that has just become current starts at; [music] from [YouTube.isMusic]. */
    fun forNewVideo(music: Boolean): Float = if (remember && !(music && musicAtNormal)) saved else 1f

    fun chooseMusicAtNormal(on: Boolean) {
        musicAtNormal = on
        prefs?.edit()?.putBoolean(KEY_MUSIC, on)?.apply()
    }

    fun setRemember(on: Boolean, current: Float) {
        remember = on
        saved = snap(current)
        persist()
    }

    fun save(speed: Float) {
        saved = snap(speed)
        persist()
    }

    private fun persist() {
        prefs?.edit()?.putBoolean(KEY_REMEMBER, remember)?.putFloat(KEY_SPEED, saved)?.apply()
    }

    fun step(speed: Float) = ((speed - MIN) / STEP).roundToInt().coerceIn(0, LAST_STEP)
    /** Exact hundredths (1.4, not 1.4000001), so speeds compare and store cleanly. */
    fun atStep(step: Int) = ((MIN + step * STEP) * 100f).roundToInt() / 100f
    fun snap(speed: Float) = atStep(step(speed))
    fun isNormal(speed: Float) = abs(speed - 1f) < STEP / 2

    /** "1", "1.5", "1.75" (the × is drawn separately where it's styled). */
    fun label(speed: Float): String =
        String.format(Locale.US, "%.2f", snap(speed)).trimEnd('0').trimEnd('.')
}

/**
 * Where the open portrait player's controls live (Derek, 2026-10-31; a choice in the account sheet):
 * in the playback pill the tab bar turns into (PlayerBar.kt, the default since 0.5.34), or on the
 * video itself (VideoContent's overlay, its bottom edge a playback head with a knob to scrub). On the
 * video, the tab bar steps down out of the open player's way. Fullscreen has its overlay either way.
 */
object PlayerControls {
    private const val KEY = "controls_in_bar"
    private var prefs: SharedPreferences? = null

    /** True: the playback pill; false: on the video. */
    var inBar by mutableStateOf(true)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        inBar = prefs?.getBoolean(KEY, true) != false
    }

    fun set(bar: Boolean) {
        inBar = bar
        prefs?.edit()?.putBoolean(KEY, bar)?.apply()
    }
}

/**
 * How far a double tap on the video and the −/+ buttons jump (#36): 5 to 30 seconds in steps of 5, picked in
 * Settings › Playback. Every −/+ button draws it (`seekIcon`). The media session's own back / forward
 * (headphones, the notification) takes it when the service starts.
 */
object SeekStep {
    val choices = listOf(5, 10, 15, 20, 25, 30)
    private const val KEY = "seek_step"
    private var prefs: SharedPreferences? = null

    var seconds by mutableIntStateOf(10)
        private set
    val ms: Long get() = seconds * 1000L

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        seconds = prefs?.getInt(KEY, 10)?.takeIf { it in choices } ?: 10
    }

    fun set(value: Int) {
        if (value !in choices) return
        seconds = value
        prefs?.edit()?.putInt(KEY, value)?.apply()
    }
}

/**
 * Picking a chapter leaves the chapter list open (#46), so you can go through them one after another;
 * it closes on a tap outside it, ✕ or Back. Off (YouTube's way): the list folds once a chapter is picked.
 */
object ChaptersStayOpen {
    private const val KEY = "chapters_stay_open"
    private var prefs: SharedPreferences? = null

    var on by mutableStateOf(false)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        on = prefs?.getBoolean(KEY, false) == true
    }

    fun set(value: Boolean) {
        on = value
        prefs?.edit()?.putBoolean(KEY, value)?.apply()
    }
}

/**
 * Picture-in-picture by itself (#42): leaving the app (Home, Recents, another app) while a video plays
 * turns it into the floating window. Off by default (Derek): leaving the app keeps playing in the background.
 */
object AutoPip {
    private const val KEY = "auto_pip"
    private var prefs: SharedPreferences? = null

    var on by mutableStateOf(true)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        on = prefs?.getBoolean(KEY, true) != false
    }

    fun set(value: Boolean) {
        on = value
        prefs?.edit()?.putBoolean(KEY, value)?.apply()
    }
}

/**
 * Zoom to fill in fullscreen (2026-11-02, Derek; asked for by many users), as YouTube's app does it:
 * pinch out on the fullscreen video and it fills the screen (the edges past the screen are cropped),
 * pinch in and the whole picture is back with black bars. A pinch only changes that video
 * ([PlayerState.zoomedToFill]); this setting (Settings › Playback) is where every video starts.
 */
object FullscreenZoom {
    private const val KEY = "zoom_fill"
    private var prefs: SharedPreferences? = null

    /** True: every video fills the screen in fullscreen until pinched back. */
    var fill by mutableStateOf(false)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        fill = prefs?.getBoolean(KEY, false) == true
    }

    fun set(on: Boolean) {
        fill = on
        prefs?.edit()?.putBoolean(KEY, on)?.apply()
    }
}

/**
 * Preferred width of the floating mini player as a fraction of screen width (0.55..0.85),
 * adjusted by two-finger pinch-to-resize and persisted in `"playback"` SharedPreferences.
 */
object MiniPlayerSize {
    private const val KEY = "mini_width_fraction"
    const val MIN_FRACTION = 0.55f
    const val MAX_FRACTION = 0.85f
    const val DEFAULT_FRACTION = 0.58f
    private var prefs: SharedPreferences? = null

    var widthFraction by mutableFloatStateOf(DEFAULT_FRACTION)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        val saved = prefs?.getFloat(KEY, DEFAULT_FRACTION) ?: DEFAULT_FRACTION
        widthFraction = saved.coerceIn(MIN_FRACTION, MAX_FRACTION)
    }

    fun set(fraction: Float) {
        val clamped = fraction.coerceIn(MIN_FRACTION, MAX_FRACTION)
        widthFraction = clamped
        prefs?.edit()?.putFloat(KEY, clamped)?.apply()
    }
}

/**
 * Prefers the highest-bitrate adaptive Opus/AAC audio stream when enabled in Playback settings.
 */
object HighQualityAudio {
    private const val KEY = "high_quality_audio"
    private var prefs: SharedPreferences? = null

    var on by mutableStateOf(true)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        on = prefs?.getBoolean(KEY, true) != false
    }

    fun set(enabled: Boolean) {
        on = enabled
        prefs?.edit()?.putBoolean(KEY, enabled)?.apply()
    }
}

/**
 * Locks default audio selection to the creator's original track rather than AI auto-dubbed tracks.
 */
object OriginalAudioLock {
    private const val KEY = "original_audio_lock"
    private var prefs: SharedPreferences? = null

    var on by mutableStateOf(true)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        on = prefs?.getBoolean(KEY, true) != false
    }

    fun set(enabled: Boolean) {
        on = enabled
        prefs?.edit()?.putBoolean(KEY, enabled)?.apply()
    }
}

/** Active per-video audio track override chosen from the player menu. */
object AudioTrackPreference {
    var selectedTrackKey by mutableStateOf<String?>(null)
        private set

    fun select(key: String?) {
        selectedTrackKey = key
    }

    fun reset() {
        selectedTrackKey = null
    }
}

/**
 * Coordinates fullscreen Ultra Volume boost (101%–200%) with PlaybackService's LoudnessEnhancer.
 */
object PlayerAudioEngine {
    private var _ultraBoostMb by mutableIntStateOf(0)
    val ultraBoostMb: Int get() = _ultraBoostMb

    private var _isMusicMode by mutableStateOf(false)
    val isMusicMode: Boolean get() = _isMusicMode
    var onBoostChanged: (() -> Unit)? = null
    var onMusicAudioConfigChanged: (() -> Unit)? = null
    var onMusicModeChanged: ((Boolean) -> Unit)? = null
    var onMusicCrossfadeTo: ((QueueItem) -> Boolean)? = null
    var onMusicCancelCrossfade: (() -> Unit)? = null
    var onMusicSkipNext: (() -> Boolean)? = null
    var onMusicSkipPrevious: ((fromSwipe: Boolean) -> Boolean)? = null
    var onMusicJumpToIndex: ((Int) -> Boolean)? = null

    fun setMusicMode(music: Boolean) {
        if (_isMusicMode == music) return
        _isMusicMode = music
        onMusicModeChanged?.invoke(music)
    }

    fun setUltraBoostMb(mb: Int) {
        val clamped = mb.coerceIn(0, 1500)
        if (clamped == _ultraBoostMb) return
        _ultraBoostMb = clamped
        onBoostChanged?.invoke()
    }
}

enum class MusicQualityTier(val label: String, val maxBitrateKbps: Int) {
    HIGH("High / Auto", Int.MAX_VALUE),
    MEDIUM("Medium (~128k)", 145),
    DATA_SAVER("Data Saver (~64k)", 72),
}

enum class MusicArtworkStyle(val label: String) {
    SQUARE("Default Square (Apple Music)"),
    FULL_BLEED("Full-Bleed Artwork Backdrop"),
}

/**
 * Music-Mode-only audio & BitChord visual preferences stored in `"playback"` SharedPreferences.
 */
object MusicAudioSettings {
    private const val KEY_CROSSFADE = "music_crossfade_sec"
    private const val KEY_SKIP_SILENCE = "music_skip_silence"
    private const val KEY_NORMALIZE_VOLUME = "music_normalize_volume"
    private const val KEY_WIFI_QUALITY = "music_wifi_quality"
    private const val KEY_MOBILE_QUALITY = "music_mobile_quality"
    private const val KEY_ARTWORK_STYLE = "music_artwork_style"
    private const val KEY_ANIMATED_AMBIENT = "music_animated_ambient"
    private const val KEY_SHOW_LYRICS_PREVIEW = "music_show_lyrics_preview"
    private const val KEY_SHOW_TOTAL_DURATION = "music_show_total_duration"
    private const val KEY_RECENT_QUERIES = "music_recent_queries"
    private const val MAX_RECENT_QUERIES = 15

    val CROSSFADE_PRESETS = listOf(0, 2, 4, 6, 8, 12)

    private var prefs: SharedPreferences? = null

    private var _crossfadeSeconds by mutableIntStateOf(4)
    val crossfadeSeconds: Int get() = _crossfadeSeconds

    private var _skipSilence by mutableStateOf(false)
    val skipSilence: Boolean get() = _skipSilence

    private var _normalizeVolume by mutableStateOf(true)
    val normalizeVolume: Boolean get() = _normalizeVolume

    private var _wifiQuality by mutableStateOf(MusicQualityTier.HIGH)
    val wifiQuality: MusicQualityTier get() = _wifiQuality

    private var _mobileQuality by mutableStateOf(MusicQualityTier.MEDIUM)
    val mobileQuality: MusicQualityTier get() = _mobileQuality

    private var _artworkStyle by mutableStateOf(MusicArtworkStyle.SQUARE)
    val artworkStyle: MusicArtworkStyle get() = _artworkStyle

    private var _animatedAmbientBackground by mutableStateOf(true)
    val animatedAmbientBackground: Boolean get() = _animatedAmbientBackground

    private var _showLyricsPreview by mutableStateOf(true)
    val showLyricsPreview: Boolean get() = _showLyricsPreview

    private var _showTotalDuration by mutableStateOf(false)
    val showTotalDuration: Boolean get() = _showTotalDuration

    private var _recentQueries by mutableStateOf<List<String>>(emptyList())
    val recentQueries: List<String> get() = _recentQueries

    fun init(context: Context) {
        val sp = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        prefs = sp
        _crossfadeSeconds = sp.getInt(KEY_CROSSFADE, 4).coerceIn(0, 12)
        _skipSilence = sp.getBoolean(KEY_SKIP_SILENCE, false)
        _normalizeVolume = sp.getBoolean(KEY_NORMALIZE_VOLUME, true)
        _wifiQuality = parseTier(sp.getString(KEY_WIFI_QUALITY, null), MusicQualityTier.HIGH)
        _mobileQuality = parseTier(sp.getString(KEY_MOBILE_QUALITY, null), MusicQualityTier.MEDIUM)
        val rawStyle = sp.getString(KEY_ARTWORK_STYLE, null)
        _artworkStyle = MusicArtworkStyle.entries.firstOrNull { it.name == rawStyle } ?: MusicArtworkStyle.SQUARE
        _animatedAmbientBackground = sp.getBoolean(KEY_ANIMATED_AMBIENT, true)
        _showLyricsPreview = sp.getBoolean(KEY_SHOW_LYRICS_PREVIEW, true)
        _showTotalDuration = sp.getBoolean(KEY_SHOW_TOTAL_DURATION, false)
        _recentQueries = decodeRecentQueries(sp.getString(KEY_RECENT_QUERIES, null))
    }

    fun addRecentQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        val next = listOf(clean) + _recentQueries.filterNot { it.equals(clean, ignoreCase = true) }
        val capped = next.take(MAX_RECENT_QUERIES)
        _recentQueries = capped
        prefs?.edit()?.putString(KEY_RECENT_QUERIES, encodeRecentQueries(capped))?.apply()
    }

    fun removeRecentQuery(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        val next = _recentQueries.filterNot { it.equals(clean, ignoreCase = true) }
        if (next.size == _recentQueries.size) return
        _recentQueries = next
        prefs?.edit()?.putString(KEY_RECENT_QUERIES, encodeRecentQueries(next))?.apply()
    }

    private fun decodeRecentQueries(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList<String> {
                for (i in 0 until arr.length()) {
                    val q = arr.optString(i).trim()
                    if (q.isNotEmpty() && none { it.equals(q, ignoreCase = true) }) {
                        add(q)
                    }
                }
            }.take(MAX_RECENT_QUERIES)
        }.getOrDefault(emptyList())
    }

    private fun encodeRecentQueries(items: List<String>): String {
        val arr = org.json.JSONArray()
        items.forEach { arr.put(it) }
        return arr.toString()
    }

    fun setArtworkStyle(style: MusicArtworkStyle) {
        _artworkStyle = style
        prefs?.edit()?.putString(KEY_ARTWORK_STYLE, style.name)?.apply()
    }

    fun setAnimatedAmbientBackground(enabled: Boolean) {
        _animatedAmbientBackground = enabled
        prefs?.edit()?.putBoolean(KEY_ANIMATED_AMBIENT, enabled)?.apply()
    }

    fun setShowLyricsPreview(enabled: Boolean) {
        _showLyricsPreview = enabled
        prefs?.edit()?.putBoolean(KEY_SHOW_LYRICS_PREVIEW, enabled)?.apply()
    }

    fun setShowTotalDuration(enabled: Boolean) {
        _showTotalDuration = enabled
        prefs?.edit()?.putBoolean(KEY_SHOW_TOTAL_DURATION, enabled)?.apply()
    }

    fun toggleShowTotalDuration(): Boolean {
        val next = !_showTotalDuration
        setShowTotalDuration(next)
        return next
    }

    fun setCrossfade(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        _crossfadeSeconds = clamped
        prefs?.edit()?.putInt(KEY_CROSSFADE, clamped)?.apply()
        PlayerAudioEngine.onMusicAudioConfigChanged?.invoke()
    }

    fun setSkipSilence(enabled: Boolean) {
        _skipSilence = enabled
        prefs?.edit()?.putBoolean(KEY_SKIP_SILENCE, enabled)?.apply()
        PlayerAudioEngine.onMusicAudioConfigChanged?.invoke()
    }

    fun setNormalizeVolume(enabled: Boolean) {
        _normalizeVolume = enabled
        prefs?.edit()?.putBoolean(KEY_NORMALIZE_VOLUME, enabled)?.apply()
        PlayerAudioEngine.onMusicAudioConfigChanged?.invoke()
    }

    fun setWifiQuality(tier: MusicQualityTier) {
        _wifiQuality = tier
        prefs?.edit()?.putString(KEY_WIFI_QUALITY, tier.name)?.apply()
        PlayerAudioEngine.onMusicAudioConfigChanged?.invoke()
    }

    fun setMobileQuality(tier: MusicQualityTier) {
        _mobileQuality = tier
        prefs?.edit()?.putString(KEY_MOBILE_QUALITY, tier.name)?.apply()
        PlayerAudioEngine.onMusicAudioConfigChanged?.invoke()
    }

    fun activeTier(context: Context): MusicQualityTier {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val onWifiOrEthernet = caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true ||
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) == true
        return if (onWifiOrEthernet) _wifiQuality else _mobileQuality
    }

    private fun parseTier(raw: String?, fallback: MusicQualityTier): MusicQualityTier =
        MusicQualityTier.entries.firstOrNull { it.name == raw } ?: fallback
}

/**
 * Evens out loud and quiet dialogue via Android's LoudnessEnhancer attached to ExoPlayer's audio session.
 */
object StableVolume {
    private const val KEY = "stable_volume"
    private var prefs: SharedPreferences? = null

    var on by mutableStateOf(false)
        private set

    var onChanged: ((Boolean) -> Unit)? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        on = prefs?.getBoolean(KEY, false) == true
    }

    fun set(enabled: Boolean) {
        on = enabled
        prefs?.edit()?.putBoolean(KEY, enabled)?.apply()
        onChanged?.invoke(enabled)
    }
}

/**
 * Portrait Ambient Mode: samples the current video thumbnail via [ArtworkPalette] for a subtle
 * radial glow behind the 16:9 player into the title & action bar.
 */
object AmbientMode {
    private const val KEY = "ambient_mode"
    private var prefs: SharedPreferences? = null

    var on by mutableStateOf(true)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        on = prefs?.getBoolean(KEY, true) != false
    }

    fun set(enabled: Boolean) {
        on = enabled
        prefs?.edit()?.putBoolean(KEY, enabled)?.apply()
    }
}

/**
 * Displays community dislike counts fetched silently via [ReturnDislikeApi].
 */
object ShowDislikeCounts {
    private const val KEY = "show_dislike_counts"
    private var prefs: SharedPreferences? = null

    var on by mutableStateOf(true)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        on = prefs?.getBoolean(KEY, true) != false
    }

    fun set(enabled: Boolean) {
        on = enabled
        prefs?.edit()?.putBoolean(KEY, enabled)?.apply()
    }
}

/**
 * Auto-enables captions whenever the user mutes video playback and restores the prior caption state on unmute.
 */
object AutoCaptionsOnMute {
    private const val KEY = "captions_on_mute"
    private var prefs: SharedPreferences? = null

    var on by mutableStateOf(true)
        private set

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        on = prefs?.getBoolean(KEY, true) != false
    }

    fun set(enabled: Boolean) {
        on = enabled
        prefs?.edit()?.putBoolean(KEY, enabled)?.apply()
    }
}

/**
 * Background-safe sleep timer enforced inside PlaybackService with a 2-second volume fade-out.
 */
object SleepTimer {
    enum class Mode { Off, Timed, EndOfVideo }

    val PRESET_MINUTES = listOf(10, 15, 30, 45, 60)

    var mode by mutableStateOf(Mode.Off)
        private set
    var endsAtElapsedMs by mutableStateOf(0L)
        private set
    var remainingMs by mutableStateOf(0L)
        private set

    val active: Boolean get() = mode != Mode.Off
    var onChanged: (() -> Unit)? = null

    fun selectMinutes(minutes: Int) {
        val ms = minutes.coerceAtLeast(1) * 60_000L
        val now = android.os.SystemClock.elapsedRealtime()
        endsAtElapsedMs = now + ms
        remainingMs = ms
        mode = Mode.Timed
        onChanged?.invoke()
    }

    fun selectEndOfVideo() {
        endsAtElapsedMs = 0L
        remainingMs = 0L
        mode = Mode.EndOfVideo
        onChanged?.invoke()
    }

    fun updateRemaining(nowElapsedMs: Long): Long {
        if (mode != Mode.Timed) return 0L
        val rem = (endsAtElapsedMs - nowElapsedMs).coerceAtLeast(0L)
        remainingMs = rem
        return rem
    }

    fun cancel() {
        mode = Mode.Off
        endsAtElapsedMs = 0L
        remainingMs = 0L
        onChanged?.invoke()
    }

    fun statusLabel(): String = when (mode) {
        Mode.Off -> "Off"
        Mode.EndOfVideo -> "End of video"
        Mode.Timed -> {
            val totalSec = ((remainingMs + 999L) / 1000L).coerceAtLeast(1L)
            val m = totalSec / 60
            val s = totalSec % 60
            if (m > 0) "${m}m ${s.toString().padStart(2, '0')}s" else "${s}s"
        }
    }
}

/**
 * Persists YouTube-style Autoplay preference ("playback" SharedPreferences, default `true`),
 * observable via Compose state and [flow] so toggles update every UI & background service instantly.
 */
object AutoplayEnabled {
    private const val KEY = "autoplay_enabled"
    private var prefs: SharedPreferences? = null

    var on by mutableStateOf(true)
        private set

    private val _flow = MutableStateFlow(true)
    val flow: StateFlow<Boolean> = _flow.asStateFlow()

    var onChanged: ((Boolean) -> Unit)? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        val initial = prefs?.getBoolean(KEY, true) != false
        on = initial
        _flow.value = initial
    }

    fun set(enabled: Boolean) {
        if (on == enabled && _flow.value == enabled) return
        on = enabled
        _flow.value = enabled
        prefs?.edit()?.putBoolean(KEY, enabled)?.apply()
        onChanged?.invoke(enabled)
    }

    fun toggle(): Boolean {
        val next = !on
        set(next)
        return next
    }
}

/** Persistent "Pause watch history" setting stored in `"playback"` SharedPreferences. */
object WatchHistorySettings {
    private const val KEY_PAUSED = "watch_history_paused"
    private var prefs: SharedPreferences? = null

    private var _paused by mutableStateOf(false)
    val paused: Boolean get() = _paused

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        _paused = prefs?.getBoolean(KEY_PAUSED, false) == true
    }

    fun setPaused(value: Boolean) {
        _paused = value
        prefs?.edit()?.putBoolean(KEY_PAUSED, value)?.apply()
    }

    fun togglePaused(): Boolean {
        val next = !_paused
        setPaused(next)
        return next
    }
}

/**
 * Coordinates server-computed Autoplay recommendations, anti-loop protection across session +
 * recent watch history, foreground vs background/mini-player behavior, and Sleep Timer safety.
 */
object AutoplayEngine {
    private val sessionPlayed = Collections.synchronizedSet(LinkedHashSet<String>())
    private val recommendations = ConcurrentHashMap<String, List<VideoItem>>()
    private val sleepStoppedLock = Any()
    @Volatile
    private var sleepStoppedForId: String? = null

    /** Current app/sheet visibility flags synced by MainActivity & PlayerState. */
    @Volatile
    var activeVideoId: String? = null
        private set
    @Volatile
    var hasPreviousItem: Boolean = false
    @Volatile
    var skipPreviousCallback: (() -> Unit)? = null
    @Volatile
    var isAppInForeground: Boolean = true
    @Volatile
    var isPlayerExpanded: Boolean = false

    val isForegroundExpandedPlayer: Boolean
        get() = isAppInForeground && isPlayerExpanded

    /** Observable `(sourceVideoId -> pickedNextVideo)` for UI & PlayerState. */
    var upNextForCurrent by mutableStateOf<Pair<String, VideoItem>?>(null)
        private set

    val sessionPlayedSnapshot: Set<String>
        get() = synchronized(sessionPlayed) { LinkedHashSet(sessionPlayed) }

    fun onVideoStarted(videoId: String?) {
        val id = videoId?.takeIf { it.isNotBlank() }
        activeVideoId = id
        if (id == null) {
            upNextForCurrent = null
            return
        }
        recordPlayed(id)
        if (upNextForCurrent?.first != id) {
            upNextForCurrent = null
            refreshUpNext(id)
        }
    }

    fun recordPlayed(videoId: String?) {
        val id = videoId?.takeIf { it.isNotBlank() } ?: return
        sessionPlayed.add(id)
    }

    fun markSleepTimerEnded(videoId: String?) {
        synchronized(sleepStoppedLock) {
            sleepStoppedForId = videoId
        }
    }

    fun wasStoppedBySleepTimer(videoId: String?): Boolean {
        if (SleepTimer.mode == SleepTimer.Mode.EndOfVideo) return true
        return synchronized(sleepStoppedLock) {
            videoId != null && sleepStoppedForId == videoId
        }
    }

    fun clearSleepTimerEnded() {
        synchronized(sleepStoppedLock) {
            sleepStoppedForId = null
        }
    }

    fun putRecommendations(videoId: String, items: List<VideoItem>) {
        if (videoId.isBlank() || items.isEmpty()) return
        recommendations[videoId] = items
        if (recommendations.size > 30) {
            recommendations.keys.firstOrNull()?.takeIf { it != videoId }?.let { recommendations.remove(it) }
        }
        val picked = pickBestNext(videoId, items)
        val active = activeVideoId
        if (picked != null && (active == null || active == videoId || upNextForCurrent == null || upNextForCurrent?.first == videoId)) {
            upNextForCurrent = videoId to picked
        }
    }

    fun refreshUpNext(currentId: String) {
        if (currentId.isBlank()) {
            upNextForCurrent = null
            return
        }
        val list = recommendations[currentId]
        val picked = if (!list.isNullOrEmpty()) pickBestNext(currentId, list) else YouTube.cachedRelatedVideos(currentId).let { pickBestNext(currentId, it) }
        upNextForCurrent = picked?.let { currentId to it }
    }

    fun upNextFor(currentId: String): VideoItem? {
        if (currentId.isBlank()) return null
        val cachedPair = upNextForCurrent
        if (cachedPair != null && cachedPair.first == currentId && cachedPair.second.id != currentId) {
            return cachedPair.second
        }
        val list = recommendations[currentId]
        if (!list.isNullOrEmpty()) {
            val picked = pickBestNext(currentId, list)
            if (picked != null) {
                upNextForCurrent = currentId to picked
                return picked
            }
        }
        val fallback = YouTube.cachedRelatedVideos(currentId)
        if (fallback.isNotEmpty()) {
            val picked = pickBestNext(currentId, fallback)
            if (picked != null) {
                upNextForCurrent = currentId to picked
                return picked
            }
        }
        return null
    }

    /** Blocking resolution for background service threads (InnerTube `/next` first, StreamCache fallback). */
    fun resolveNextBlocking(currentId: String): VideoItem? {
        if (currentId.isBlank()) return null
        upNextFor(currentId)?.let { return it }
        val innerTubeItems = runCatching { InnerTube.fetchWatchNextSync(currentId) }.getOrDefault(emptyList())
        if (innerTubeItems.isNotEmpty()) {
            putRecommendations(currentId, innerTubeItems)
            pickBestNext(currentId, innerTubeItems)?.let {
                upNextForCurrent = currentId to it
                return it
            }
        }
        val streamItems = runCatching {
            val info = BotCheck.withoutWaiting(currentId) { StreamCache.getOrLoad(currentId) }
            YouTube.extractRelatedVideos(info)
        }.getOrDefault(emptyList())
        if (streamItems.isNotEmpty()) {
            putRecommendations(currentId, streamItems)
            pickBestNext(currentId, streamItems)?.let {
                upNextForCurrent = currentId to it
                return it
            }
        }
        return null
    }

    /**
     * Anti-loop filter: never replay the current video or recently played session videos;
     * prefers videos not in recent [WatchHistory] either.
     */
    fun pickBestNext(currentId: String, candidates: List<VideoItem>): VideoItem? {
        val valid = candidates.filter { it.id.isNotBlank() && it.id != currentId && !it.live }
        if (valid.isEmpty()) return null
        val session = sessionPlayedSnapshot
        val history = WatchHistory.recentIds(15)
        return valid.firstOrNull { it.id !in session && it.id !in history }
            ?: valid.firstOrNull { it.id !in session }
            ?: valid.firstOrNull()
    }
}

enum class PreferredVideoCodec(val label: String, val subtitle: String) {
    AUTO("Auto (Best Hardware)", "Prefers hardware AV1, then VP9, then H.264"),
    AV1("AV1", "Up to ~30% smaller streams (falls back cleanly if unavailable)"),
    VP9("VP9", "Wide compatibility up to 4K HDR"),
    H264("H.264 / AVC", "Lowest decode latency on older devices"),
}

/**
 * Hardware decoder probe (`MediaCodecList(REGULAR_CODECS)`) + preferred video codec setting
 * stored in `"playback"` SharedPreferences (`preferred_video_codec`).
 */
object VideoCodecPreference {
    private const val PREF_KEY = "preferred_video_codec"
    private const val MIME_AV1 = "video/av01"
    private const val MIME_VP9 = "video/x-vnd.on2.vp9"
    private const val MIME_AVC = "video/avc"

    private var prefs: SharedPreferences? = null

    var mode by mutableStateOf(PreferredVideoCodec.AUTO)
        private set

    var hasHardwareAv1 by mutableStateOf(false)
        private set
    var hasHardwareAv1_4k by mutableStateOf(false)
        private set
    var hasHardwareVp9 by mutableStateOf(false)
        private set
    var hasHardwareVp9_4k by mutableStateOf(false)
        private set
    var hasHardwareAvc by mutableStateOf(true)
        private set

    var onChanged: (() -> Unit)? = null

    fun init(context: Context) {
        val sp = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        prefs = sp
        val raw = sp.getString(PREF_KEY, PreferredVideoCodec.AUTO.name)
        mode = PreferredVideoCodec.entries.firstOrNull { it.name == raw } ?: PreferredVideoCodec.AUTO
        detectHardwareCodecs()
    }

    fun set(next: PreferredVideoCodec) {
        if (mode == next) return
        mode = next
        prefs?.edit()?.putString(PREF_KEY, next.name)?.apply()
        onChanged?.invoke()
    }

    /** Strictly blocks software AV1 at >= 1080p unless hardware 4K AV1 decoding is verified. */
    fun allowsAv1ForHeight(height: Int): Boolean = when {
        height >= 1080 -> hasHardwareAv1_4k
        else -> hasHardwareAv1
    }

    fun hardwareSummary(): String = when {
        hasHardwareAv1_4k -> "Hardware 4K AV1, VP9 & H.264 detected"
        hasHardwareVp9_4k -> "Hardware 4K VP9 & H.264 (no HW 4K AV1)"
        hasHardwareVp9 -> "Hardware VP9 & H.264 detected (no HW AV1)"
        else -> "Hardware H.264 detected"
    }

    fun resolvedMimePreferences(): Array<String> = when (mode) {
        PreferredVideoCodec.AUTO -> when {
            hasHardwareAv1_4k -> arrayOf(MIME_AV1, MIME_VP9, MIME_AVC)
            hasHardwareVp9 -> arrayOf(MIME_VP9, MIME_AVC)
            else -> arrayOf(MIME_AVC, MIME_VP9)
        }
        PreferredVideoCodec.AV1 -> when {
            hasHardwareAv1_4k -> arrayOf(MIME_AV1, MIME_VP9, MIME_AVC)
            hasHardwareAv1 -> arrayOf(MIME_VP9, MIME_AV1, MIME_AVC)
            else -> arrayOf(MIME_VP9, MIME_AVC)
        }
        PreferredVideoCodec.VP9 -> if (hasHardwareAv1_4k) arrayOf(MIME_VP9, MIME_AVC, MIME_AV1) else arrayOf(MIME_VP9, MIME_AVC)
        PreferredVideoCodec.H264 -> arrayOf(MIME_AVC, MIME_VP9)
    }

    private fun detectHardwareCodecs() {
        var av1 = false
        var av1_4k = false
        var vp9 = false
        var vp9_4k = false
        var avc = false
        runCatching {
            val list = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
            for (info in list.codecInfos) {
                if (info.isEncoder) continue
                val name = info.name.lowercase(Locale.ROOT)
                val isHardware = if (android.os.Build.VERSION.SDK_INT >= 29) {
                    info.isHardwareAccelerated && !info.isSoftwareOnly
                } else {
                    !(name.startsWith("omx.google.") || name.startsWith("c2.android.") || name.contains(".sw.") || name.contains("dav1d"))
                }
                if (!isHardware) continue
                for (type in info.supportedTypes) {
                    val lower = type.lowercase(Locale.ROOT)
                    val supports4k = runCatching {
                        info.getCapabilitiesForType(type)?.videoCapabilities?.isSizeSupported(3840, 2160) == true
                    }.getOrDefault(false)
                    when (lower) {
                        MIME_AV1 -> {
                            av1 = true
                            if (supports4k) av1_4k = true
                        }
                        MIME_VP9 -> {
                            vp9 = true
                            if (supports4k) vp9_4k = true
                        }
                        MIME_AVC -> avc = true
                    }
                }
            }
        }
        hasHardwareAv1 = av1
        hasHardwareAv1_4k = av1_4k
        hasHardwareVp9 = vp9
        hasHardwareVp9_4k = vp9_4k
        hasHardwareAvc = avc || true
    }
}