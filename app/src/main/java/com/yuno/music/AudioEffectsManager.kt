package com.yuno.music

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C

@Immutable
data class EqPreset(
    val name: String,
    /** Gains in millibels for 5 normalized bands: 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz. */
    val bandGainsMb: List<Int>,
    val bassStrength: Int = 0,
)

/**
 * 5-Band Equalizer & Bass Boost backed by `"playback"` SharedPreferences.
 * Every Android AudioEffect operation is guarded with `audioSessionId > 0` checks and `runCatching`
 * so unsupported hardware or session transitions never crash playback.
 */
object AudioEffectsManager {
    private const val TAG = "YunoEq"
    private const val KEY_ENABLED = "eq_enabled"
    private const val KEY_PRESET = "eq_preset"
    private const val KEY_BANDS = "eq_bands"
    private const val KEY_BASS = "eq_bass_strength"

    val BAND_LABELS = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")

    val PRESETS = listOf(
        EqPreset("Flat", listOf(0, 0, 0, 0, 0), 0),
        EqPreset("Bass Boost", listOf(600, 400, 100, 0, 100), 450),
        EqPreset("Vocal", listOf(-200, 150, 500, 450, 150), 0),
        EqPreset("Pop", listOf(-100, 300, 450, 300, -100), 150),
        EqPreset("Rock", listOf(450, 250, -150, 300, 500), 250),
        EqPreset("Classical", listOf(350, 200, -100, 250, 400), 100),
    )

    private var prefs: SharedPreferences? = null

    var enabled by mutableStateOf(false)
        private set
    var presetName by mutableStateOf("Flat")
        private set
    var bandLevelsMb by mutableStateOf(listOf(0, 0, 0, 0, 0))
        private set
    var bassStrength by mutableIntStateOf(0)
        private set
    var minLevelMb by mutableIntStateOf(-1500)
        private set
    var maxLevelMb by mutableIntStateOf(1500)
        private set

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var attachedSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    fun init(context: Context) {
        val sp = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        prefs = sp
        enabled = sp.getBoolean(KEY_ENABLED, false)
        presetName = sp.getString(KEY_PRESET, "Flat") ?: "Flat"
        bassStrength = sp.getInt(KEY_BASS, 0).coerceIn(0, 1000)
        val raw = sp.getString(KEY_BANDS, null)
        val parsed = raw?.split(",")?.mapNotNull { it.trim().toIntOrNull() }
        bandLevelsMb = if (parsed != null && parsed.size == 5) parsed else listOf(0, 0, 0, 0, 0)
    }

    fun setMasterEnabled(enable: Boolean) {
        enabled = enable
        prefs?.edit()?.putBoolean(KEY_ENABLED, enable)?.apply()
        sync(attachedSessionId)
    }

    fun applyPreset(preset: EqPreset) {
        presetName = preset.name
        bandLevelsMb = preset.bandGainsMb.map { it.coerceIn(minLevelMb, maxLevelMb) }
        bassStrength = preset.bassStrength.coerceIn(0, 1000)
        if (!enabled) enabled = true
        saveAll()
        sync(attachedSessionId)
    }

    fun setBandLevel(bandIndex: Int, levelMb: Int) {
        if (bandIndex !in 0 until 5) return
        val clamped = levelMb.coerceIn(minLevelMb, maxLevelMb)
        val next = bandLevelsMb.toMutableList()
        next[bandIndex] = clamped
        bandLevelsMb = next
        presetName = "Custom"
        if (!enabled) enabled = true
        saveAll()
        sync(attachedSessionId)
    }

    fun setBassBoost(strength: Int) {
        bassStrength = strength.coerceIn(0, 1000)
        presetName = "Custom"
        if (!enabled && bassStrength > 0) enabled = true
        saveAll()
        sync(attachedSessionId)
    }

    fun resetFlat() {
        applyPreset(PRESETS.first())
    }

    private fun saveAll() {
        prefs?.edit()
            ?.putBoolean(KEY_ENABLED, enabled)
            ?.putString(KEY_PRESET, presetName)
            ?.putString(KEY_BANDS, bandLevelsMb.joinToString(","))
            ?.putInt(KEY_BASS, bassStrength)
            ?.apply()
    }

    @Synchronized
    fun sync(audioSessionId: Int) {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) {
            release()
            return
        }
        if (!enabled) {
            runCatching { equalizer?.enabled = false }
            runCatching { bassBoost?.enabled = false }
            attachedSessionId = audioSessionId
            return
        }

        if (attachedSessionId != audioSessionId || equalizer == null) {
            releaseEffectsOnly()
            runCatching {
                val eq = Equalizer(0, audioSessionId)
                val range = runCatching { eq.bandLevelRange }.getOrNull()
                if (range != null && range.size == 2) {
                    minLevelMb = range[0].toInt()
                    maxLevelMb = range[1].toInt()
                }
                equalizer = eq
            }.onFailure {
                Log.w(TAG, "Equalizer init skipped", it)
                equalizer = null
            }

            runCatching {
                val bb = BassBoost(0, audioSessionId)
                if (bb.strengthSupported) {
                    bassBoost = bb
                } else {
                    bb.release()
                }
            }.onFailure {
                Log.w(TAG, "BassBoost init skipped", it)
                bassBoost = null
            }
            attachedSessionId = audioSessionId
        }

        runCatching {
            val eq = equalizer ?: return@runCatching
            val bands = eq.numberOfBands.toInt().coerceAtLeast(0)
            for (b in 0 until minOf(bands, bandLevelsMb.size)) {
                val clamped = bandLevelsMb[b].coerceIn(minLevelMb, maxLevelMb).toShort()
                eq.setBandLevel(b.toShort(), clamped)
            }
            eq.enabled = true
        }

        runCatching {
            val bb = bassBoost ?: return@runCatching
            bb.setStrength(bassStrength.coerceIn(0, 1000).toShort())
            bb.enabled = bassStrength > 0
        }
    }

    @Synchronized
    fun release() {
        releaseEffectsOnly()
        attachedSessionId = C.AUDIO_SESSION_ID_UNSET
    }

    private fun releaseEffectsOnly() {
        runCatching { equalizer?.release() }
        equalizer = null
        runCatching { bassBoost?.release() }
        bassBoost = null
    }
}
