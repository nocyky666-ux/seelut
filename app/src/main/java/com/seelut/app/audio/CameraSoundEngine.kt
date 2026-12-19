package com.seelut.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Tactile retro cinema & rangefinder camera SFX engine.
 * Synthesizes metallic dial ticks, lens ring detents, and two-stage shutter snaps
 * into reusable MODE_STATIC AudioTrack buffers (zero asset overhead, <1ms trigger).
 */
object CameraSoundEngine {

    private const val SAMPLE_RATE = 44100
    private val audioExec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "SeeLut-CamSFX").apply { isDaemon = true }
    }

    @Volatile
    var enabled: Boolean = true

    @Volatile
    private var lastTickTimeMs = 0L

    private var tickTrack: AudioTrack? = null
    private var detentTrack: AudioTrack? = null
    private var shutterTrack: AudioTrack? = null

    fun playDialTick(pitchBoost: Float = 1f) {
        if (!enabled || audioExec.isShutdown) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTickTimeMs < 24L) return
        lastTickTimeMs = now
        val rate = (SAMPLE_RATE * pitchBoost.coerceIn(0.86f, 1.22f)).roundToInt()
        audioExec.execute {
            runCatching {
                val track = tickTrack ?: buildStaticTrack(
                    synthesizeTickPcm(durationMs = 7, baseHz = 3150.0, decay = 92.0, amp = 0.25)
                ).also { tickTrack = it }
                replayTrack(track, rate)
            }
        }
    }

    fun playApertureDetent() {
        if (!enabled || audioExec.isShutdown) return
        audioExec.execute {
            runCatching {
                val track = detentTrack ?: buildStaticTrack(
                    synthesizeTickPcm(durationMs = 12, baseHz = 1650.0, decay = 52.0, amp = 0.34)
                ).also { detentTrack = it }
                replayTrack(track, SAMPLE_RATE)
            }
        }
    }

    fun playShutterSnap() {
        if (!enabled || audioExec.isShutdown) return
        audioExec.execute {
            runCatching {
                val track = shutterTrack ?: buildStaticTrack(synthesizeShutterPcm()).also { shutterTrack = it }
                replayTrack(track, SAMPLE_RATE)
            }
        }
    }

    private fun replayTrack(track: AudioTrack, rate: Int) {
        if (track.state != AudioTrack.STATE_INITIALIZED) return
        if (track.playState != AudioTrack.PLAYSTATE_STOPPED) {
            track.stop()
        }
        track.reloadStaticData()
        if (track.playbackRate != rate) {
            track.playbackRate = rate
        }
        track.play()
    }

    private fun buildStaticTrack(samples: ShortArray): AudioTrack {
        val byteSize = samples.size * 2
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(byteSize)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
            .apply { write(samples, 0, samples.size) }
    }

    private fun synthesizeTickPcm(durationMs: Int, baseHz: Double, decay: Double, amp: Double): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * decay * 10.0)
            val body = sin(2.0 * PI * baseHz * t) + 0.55 * sin(2.0 * PI * (baseHz * 1.92) * t)
            (body * env * amp * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private fun synthesizeShutterPcm(): ShortArray {
        val count = (SAMPLE_RATE * 50) / 1000
        var seed = 0x13579BDFu
        return ShortArray(count) { i ->
            val tMs = i * 1000.0 / SAMPLE_RATE
            seed = seed * 1664525u + 1013904223u
            val noise = ((seed shr 16).toInt() and 0xFFFF) / 32768.0 - 1.0
            val frontBlade = if (tMs < 14.0) {
                val env = exp(-tMs * 0.42)
                env * (0.65 * sin(2.0 * PI * 1120.0 * tMs / 1000.0) + 0.35 * noise)
            } else 0.0
            val rearCurtain = if (tMs >= 19.0) {
                val dt = tMs - 19.0
                val env = exp(-dt * 0.34)
                env * (0.70 * sin(2.0 * PI * 1580.0 * dt / 1000.0) + 0.30 * noise)
            } else 0.0
            ((frontBlade * 0.42 + rearCurtain * 0.50) * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
