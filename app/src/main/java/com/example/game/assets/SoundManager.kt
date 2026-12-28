package com.example.game.assets

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import android.util.Log
import java.io.File

/**
 * Optional audio playback layer driven by installed external audio packs.
 * Stays cleanly silent (zero error popups, zero allocations per frame) when no audio pack exists.
 */
class SoundManager {

    private var soundPool: SoundPool? = null
    private val cueIds = mutableMapOf<AudioCue, Int>()
    private val loadedCueIds = mutableSetOf<Int>()
    private var enginePlayer: MediaPlayer? = null
    private var enginePrepared = false
    private var enginePausedByApp = false

    @Volatile private var settings = AudioSettings()
    private var lastScreechTimeMs = 0L
    private var lastCollisionTimeMs = 0L

    fun applyAudioSettings(newSettings: AudioSettings) {
        settings = newSettings
        updateEngineVolumeAndPitch(speedRatio = 0f, throttle = 0f, active = false)
    }

    fun reloadFromCueFiles(cueFiles: Map<AudioCue, File>) {
        release()
        if (cueFiles.isEmpty()) return

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val pool = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(attrs)
            .build()
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                synchronized(loadedCueIds) {
                    loadedCueIds.add(sampleId)
                }
            }
        }
        soundPool = pool

        for ((cue, file) in cueFiles) {
            if (cue == AudioCue.ENGINE_LOOP) {
                prepareEnginePlayer(file, attrs)
                continue
            }
            try {
                val id = pool.load(file.absolutePath, 1)
                if (id > 0) cueIds[cue] = id
            } catch (e: Exception) {
                Log.w(TAG, "Failed loading audio cue ${cue.key}: ${e.message}")
            }
        }
    }

    private fun prepareEnginePlayer(file: File, attrs: AudioAttributes) {
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(file.absolutePath)
                isLooping = true
                setVolume(0f, 0f)
                setOnPreparedListener {
                    enginePrepared = true
                }
                setOnErrorListener { _, _, _ ->
                    enginePrepared = false
                    true
                }
                prepareAsync()
            }
            enginePlayer = mp
        } catch (e: Exception) {
            Log.w(TAG, "Failed preparing engine loop: ${e.message}")
            enginePrepared = false
        }
    }

    fun playCue(cue: AudioCue, volumeScale: Float = 1f, rate: Float = 1f) {
        val s = settings
        if (s.muted) return
        val effectiveVol = (s.masterVolume * s.sfxVolume * volumeScale).coerceIn(0f, 1f)
        if (effectiveVol <= 0.005f) return

        val pool = soundPool ?: return
        val id = cueIds[cue] ?: return
        val ready = synchronized(loadedCueIds) { loadedCueIds.contains(id) }
        if (!ready) return
        pool.play(id, effectiveVol, effectiveVol, 1, 0, rate.coerceIn(0.5f, 2.0f))
    }

    fun onTireScreech(intensity: Float) {
        val now = System.currentTimeMillis()
        if (now - lastScreechTimeMs < 360L) return
        lastScreechTimeMs = now
        playCue(AudioCue.TIRE_SCREECH, volumeScale = intensity.coerceIn(0.2f, 0.85f), rate = 1f)
    }

    fun onCollision(strength: Float = 0.7f) {
        val now = System.currentTimeMillis()
        if (now - lastCollisionTimeMs < 240L) return
        lastCollisionTimeMs = now
        playCue(AudioCue.COLLISION, volumeScale = strength.coerceIn(0.25f, 1.0f), rate = 0.9f + strength * 0.25f)
    }

    fun updateEngineLoop(speedRatio: Float, throttle: Float, isRacing: Boolean) {
        val s = settings
        val active = isRacing && !s.muted && !enginePausedByApp
        updateEngineVolumeAndPitch(speedRatio, throttle, active)
    }

    private fun updateEngineVolumeAndPitch(speedRatio: Float, throttle: Float, active: Boolean) {
        val mp = enginePlayer ?: return
        if (!enginePrepared) return
        try {
            if (!active) {
                mp.setVolume(0f, 0f)
                if (mp.isPlaying) mp.pause()
                return
            }
            val s = settings
            val ratio = speedRatio.coerceIn(0f, 1f)
            val vol = (s.masterVolume * (0.18f + ratio * 0.52f + throttle.coerceIn(0f, 1f) * 0.22f)).coerceIn(0f, 1f)
            mp.setVolume(vol, vol)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val targetPitch = (0.78f + ratio * 0.92f).coerceIn(0.6f, 2.0f)
                val params = mp.playbackParams
                params.pitch = targetPitch
                params.speed = 1f
                mp.playbackParams = params
            }
            if (!mp.isPlaying) mp.start()
        } catch (_: Exception) {
            // Keep driving silent rather than interrupting gameplay
        }
    }

    fun pause() {
        enginePausedByApp = true
        try {
            enginePlayer?.let {
                if (enginePrepared && it.isPlaying) it.pause()
            }
            soundPool?.autoPause()
        } catch (_: Exception) {
        }
    }

    fun resume() {
        enginePausedByApp = false
        try {
            soundPool?.autoResume()
        } catch (_: Exception) {
        }
    }

    fun release() {
        enginePrepared = false
        try {
            enginePlayer?.release()
        } catch (_: Exception) {
        }
        enginePlayer = null
        cueIds.clear()
        synchronized(loadedCueIds) {
            loadedCueIds.clear()
        }
        try {
            soundPool?.release()
        } catch (_: Exception) {
        }
        soundPool = null
    }

    companion object {
        private const val TAG = "SoundManager"
    }
}
