package com.clean.files.core.audio

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.roundToInt

/**
 * AudioEffectsManager: High-performance audio effect engine for local music playback.
 * Features:
 * - 300% Sound Booster via LoudnessEnhancer (+2000 mB gain)
 * - Hardware Bass Boost (0 - 1000 strength)
 * - Dolby 3D Spatial Virtualizer (0 - 1000 strength)
 * - Equalizer with tailored frequency presets
 */
object AudioEffectsManager {

    private const val PREFS_NAME = "files_audio_effects"
    private const val KEY_VOLUME = "key_volume_percent"
    private const val KEY_BASS = "key_bass_percent"
    private const val KEY_TREBLE = "key_treble_percent"
    private const val KEY_DOLBY = "key_dolby_percent"
    private const val KEY_PRESET = "key_eq_preset"

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var equalizer: Equalizer? = null

    private var audioSessionId: Int = 0
    private var prefs: SharedPreferences? = null

    var volumePercent: Int = 100
        private set
    var bassPercent: Int = 50
        private set
    var treblePercent: Int = 50
        private set
    var dolbyPercent: Int = 50
        private set
    var currentPreset: String = "Normal"
        private set

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            volumePercent = prefs?.getInt(KEY_VOLUME, 100) ?: 100
            bassPercent = prefs?.getInt(KEY_BASS, 50) ?: 50
            treblePercent = prefs?.getInt(KEY_TREBLE, 50) ?: 50
            dolbyPercent = prefs?.getInt(KEY_DOLBY, 50) ?: 50
            currentPreset = prefs?.getString(KEY_PRESET, "Normal") ?: "Normal"
        }
    }

    /**
     * Attach all hardware audio effects to the active ExoPlayer audio session.
     */
    fun attachToPlayer(context: Context, player: ExoPlayer) {
        init(context)
        val sessionId = player.audioSessionId
        if (sessionId == 0) return

        if (audioSessionId != sessionId) {
            releaseEffects()
            audioSessionId = sessionId

            try {
                // 1. 300% Loudness Booster
                loudnessEnhancer = LoudnessEnhancer(sessionId).apply {
                    enabled = true
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            try {
                // 2. Hardware Bass Boost with priority 1000 to override system/MIUI audio policies
                bassBoost = BassBoost(1000, sessionId).apply {
                    enabled = true
                }
            } catch (e: Exception) {
                try {
                    bassBoost = BassBoost(0, sessionId).apply {
                        enabled = true
                    }
                } catch (e2: Exception) {
                    e2.printStackTrace()
                }
            }

            try {
                // 3. Dolby 3D Spatial Virtualizer with priority 1000
                virtualizer = Virtualizer(1000, sessionId).apply {
                    enabled = true
                }
            } catch (e: Exception) {
                try {
                    virtualizer = Virtualizer(0, sessionId).apply {
                        enabled = true
                    }
                } catch (e2: Exception) {
                    e2.printStackTrace()
                }
            }

            try {
                // 4. Equalizer with priority 1000
                equalizer = Equalizer(1000, sessionId).apply {
                    enabled = true
                }
            } catch (e: Exception) {
                try {
                    equalizer = Equalizer(0, sessionId).apply {
                        enabled = true
                    }
                } catch (e2: Exception) {
                    e2.printStackTrace()
                }
            }
        }

        // Apply saved parameters with true mobile volume sync
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager != null) {
            val maxSys = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val curSys = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (volumePercent <= 100) {
                // Keep strictly in sync with mobile phone volume
                volumePercent = ((curSys * 100f) / maxSys).roundToInt()
                try {
                    loudnessEnhancer?.setTargetGain(0)
                } catch (e: Exception) {}
            } else {
                applyVolume(audioManager, volumePercent)
            }
        }
        applyBass(bassPercent)
        applyTreble(treblePercent)
        applyDolby(dolbyPercent)
        applyPreset(currentPreset)
    }

    /**
     * Volume Boost (0% - 300%):
     * 0% - 100%: System STREAM_MUSIC volume.
     * 101% - 300%: Full system volume + LoudnessEnhancer gain up to +2000mB (+20 dB).
     */
    fun applyVolume(audioManager: AudioManager, percent: Int) {
        volumePercent = percent.coerceIn(0, 300)
        prefs?.edit()?.putInt(KEY_VOLUME, volumePercent)?.apply()

        try {
            val maxSys = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

            if (volumePercent <= 100) {
                val targetSys = (volumePercent * maxSys) / 100
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetSys, 0)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                try {
                    loudnessEnhancer?.setTargetGain(0)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            } else {
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxSys, 0)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                val boostFraction = (volumePercent - 100) / 200f // 0.0 to 1.0
                val targetGainmB = (boostFraction * 2000).roundToInt() // Up to +20 dB boost
                try {
                    loudnessEnhancer?.setTargetGain(targetGainmB)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Hardware Bass Boost: 0% to 100%.
     * 0%: Hardware BassBoost completely disabled AND low frequency EQ deeply scooped down to min level (-1000 mB) - making bass very low!
     * 50%: Balanced / neutral preset level with moderate hardware punch.
     * 100%: Maximum hardware BassBoost (1000 strength) AND low frequency EQ punch up to max level (+1000 mB) - high booming bass!
     */
    fun applyBass(percent: Int) {
        bassPercent = percent.coerceIn(0, 100)
        prefs?.edit()?.putInt(KEY_BASS, bassPercent)?.apply()
        try {
            if (bassPercent == 0) {
                bassBoost?.enabled = false
                bassBoost?.setStrength(0.toShort())
            } else {
                bassBoost?.enabled = true
                val strength = ((bassPercent / 100f) * 1000).toInt().coerceIn(0, 1000).toShort()
                bassBoost?.setStrength(strength)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        applyEqualizerAllBands()
    }

    /**
     * Treble & Vocal Clarity: 0% to 100%.
     * 0%: Vocals and highs deeply scooped to min hardware level (e.g. -1000 mB) - making vocals very low!
     * 50%: Balanced / neutral preset level.
     * 100%: Massive high treble & vocal boost up to max hardware level (+1000 mB) - crystal clear, high vocals!
     */
    fun applyTreble(percent: Int) {
        treblePercent = percent.coerceIn(0, 100)
        prefs?.edit()?.putInt(KEY_TREBLE, treblePercent)?.apply()
        applyEqualizerAllBands()
    }

    /**
     * Applies both Bass Boost and Treble/Vocal curves across all equalizer bands on top of active preset.
     */
    private fun applyEqualizerAllBands() {
        val eq = equalizer ?: return
        try {
            val totalBands = eq.numberOfBands.toInt()
            if (totalBands <= 0) return

            val range = try { eq.bandLevelRange } catch (e: Exception) { null }
            val minL = range?.getOrNull(0)?.toInt() ?: -1000
            val maxL = range?.getOrNull(1)?.toInt() ?: 1000

            for (band in 0 until totalBands) {
                val base = getPresetBaseLevel(currentPreset, band)
                val isBass = isBassBand(eq, band, totalBands)
                val target = if (isBass) {
                    computeInterpolatedLevel(bassPercent, base, minL, maxL)
                } else {
                    computeInterpolatedLevel(treblePercent, base, minL, maxL)
                }
                val clamped = target.coerceIn(minL, maxL).toShort()
                eq.setBandLevel(band.toShort(), clamped)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun isBassBand(eq: Equalizer, band: Int, totalBands: Int): Boolean {
        return try {
            val freq = eq.getCenterFreq(band.toShort()) // in mHz
            freq < 400_000 // frequencies < 400 Hz are Bass
        } catch (e: Exception) {
            if (totalBands <= 3) band == 0 else band < 2
        }
    }

    /**
     * Continuous 0% -> 50% -> 100% interpolation:
     * - 0%: minL (heavily cut / very low)
     * - 50%: baseLevel (preset's standard level)
     * - 100%: maxL (maximum boost / high)
     */
    private fun computeInterpolatedLevel(percent: Int, baseLevel: Int, minL: Int, maxL: Int): Int {
        return if (percent <= 50) {
            val t = percent / 50f // 0.0 at 0%, 1.0 at 50%
            (minL * (1f - t) + baseLevel * t).roundToInt()
        } else {
            val t = (percent - 50) / 50f // 0.0 at 50%, 1.0 at 100%
            (baseLevel * (1f - t) + maxL * t).roundToInt()
        }
    }

    private fun getPresetBaseLevel(preset: String, band: Int): Int {
        return when (preset) {
            "Bass Boost" -> when (band) {
                0 -> 800
                1 -> 500
                2 -> 0
                3 -> 200
                4 -> 300
                else -> 0
            }
            "Rock" -> when (band) {
                0 -> 600
                1 -> 300
                2 -> -100
                3 -> 400
                4 -> 700
                else -> 0
            }
            "Pop" -> when (band) {
                0 -> -100
                1 -> 200
                2 -> 500
                3 -> 200
                4 -> -100
                else -> 0
            }
            "Vocal" -> when (band) {
                0 -> -300
                1 -> 100
                2 -> 600
                3 -> 400
                4 -> 0
                else -> 0
            }
            "Dolby 3D" -> when (band) {
                0 -> 500
                1 -> 200
                2 -> 300
                3 -> 500
                4 -> 800
                else -> 0
            }
            else -> 0 // Flat / Normal
        }
    }

    /**
     * Dolby 3D Spatial Virtualizer: 0% to 100% -> maps to 0 to 1000 strength.
     */
    fun applyDolby(percent: Int) {
        dolbyPercent = percent.coerceIn(0, 100)
        prefs?.edit()?.putInt(KEY_DOLBY, dolbyPercent)?.apply()
        try {
            val strength = ((dolbyPercent / 100f) * 1000).toInt().toShort()
            virtualizer?.setStrength(strength)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /**
     * Equalizer Presets: Flat, Bass Boost, Rock, Pop, Vocal, Dolby 3D
     */
    fun applyPreset(presetName: String) {
        currentPreset = presetName
        prefs?.edit()?.putString(KEY_PRESET, currentPreset)?.apply()
        applyEqualizerAllBands()
    }

    fun releaseEffects() {
        try {
            loudnessEnhancer?.release()
            bassBoost?.release()
            virtualizer?.release()
            equalizer?.release()
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            loudnessEnhancer = null
            bassBoost = null
            virtualizer = null
            equalizer = null
            audioSessionId = 0
        }
    }
}
