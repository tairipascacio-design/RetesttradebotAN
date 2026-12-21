package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure Kotlin PCM synthesizer replicating the Web Audio API cues:
 * - Arcade maquinita micro-switch click
 * - Arcade coin-insert / radar-lock arpeggio
 * - Cash register "CACHÍN!" mechanical drawer + metallic bell + falling coins
 * - Heavy low-end impact cue for Kill Switch / critical breach
 */
class EmpireSoundEngine {
    companion object {
        private const val SAMPLE_RATE = 44100
    }

    private val executor = Executors.newSingleThreadExecutor()
    @Volatile var enabled: Boolean = true

    fun playArcadeClick() {
        if (!enabled) return
        executor.execute {
            val dur = 0.055
            val count = (SAMPLE_RATE * dur).toInt()
            val pcm = ShortArray(count)
            var phase = 0.0
            for (i in 0 until count) {
                val t = i.toDouble() / SAMPLE_RATE
                val freq = 880.0 * (420.0 / 880.0).pow((t / 0.045).coerceIn(0.0, 1.0))
                phase += 2.0 * PI * freq / SAMPLE_RATE
                val square = if (sin(phase) >= 0.0) 1.0 else -1.0
                val env = 0.08 * exp(-t / 0.015)
                pcm[i] = (square * env * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            playPcm(pcm)
        }
    }

    fun playArcadeMaquinitaArm() {
        if (!enabled) return
        executor.execute {
            val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50) // C5 E5 G5 C6
            val step = 0.055
            val noteLen = 0.095
            val totalDur = (notes.size - 1) * step + noteLen + 0.02
            val count = (SAMPLE_RATE * totalDur).toInt()
            val mix = DoubleArray(count)

            notes.forEachIndexed { idx, freq ->
                val startIdx = (idx * step * SAMPLE_RATE).toInt()
                val nCount = (noteLen * SAMPLE_RATE).toInt()
                var phase = 0.0
                for (j in 0 until nCount) {
                    val outIdx = startIdx + j
                    if (outIdx >= count) break
                    val t = j.toDouble() / SAMPLE_RATE
                    phase += 2.0 * PI * freq / SAMPLE_RATE
                    val sq = if (sin(phase) >= 0.0) 1.0 else -1.0
                    val env = 0.085 * exp(-t / 0.025)
                    mix[outIdx] += sq * env
                }
            }
            playPcm(toPcm(mix))
        }
    }

    fun playCashRegisterChaching() {
        if (!enabled) return
        executor.execute {
            val totalDur = 1.05
            val count = (SAMPLE_RATE * totalDur).toInt()
            val mix = DoubleArray(count)

            // 1. Mechanical drawer "ka-" clunk (bandpass-ish noise burst)
            val noiseCount = (0.06 * SAMPLE_RATE).toInt()
            var bp1 = 0.0
            var bp2 = 0.0
            val w0 = 2.0 * PI * 1100.0 / SAMPLE_RATE
            val alpha = sin(w0) / (2.0 * 2.5)
            val b0 = alpha
            val a0 = 1.0 + alpha
            val a1 = -2.0 * cos(w0)
            val a2 = 1.0 - alpha
            var x1 = 0.0
            var x2 = 0.0
            for (i in 0 until noiseCount.coerceAtMost(count)) {
                val t = i.toDouble() / SAMPLE_RATE
                val white = Random.nextDouble(-1.0, 1.0) * exp(-t / 0.015)
                val y = (b0 * white - b0 * x2 - a1 * bp1 - a2 * bp2) / a0
                x2 = x1
                x1 = white
                bp2 = bp1
                bp1 = y
                mix[i] += y * 0.42
            }

            // 2. Crisp brass bell harmonics ("CHÍN!")
            val bellStart = 0.07
            val bellFreqs = doubleArrayOf(2093.0, 2637.02, 3135.96, 4186.01)
            val bellStartIdx = (bellStart * SAMPLE_RATE).toInt()
            val bellCount = (0.58 * SAMPLE_RATE).toInt()
            bellFreqs.forEachIndexed { i, freq ->
                val amp = 0.19 / (i + 1)
                for (j in 0 until bellCount) {
                    val outIdx = bellStartIdx + j
                    if (outIdx >= count) break
                    val t = j.toDouble() / SAMPLE_RATE
                    val wave = if (i == 0) triangle(2.0 * PI * freq * t) else sin(2.0 * PI * freq * t)
                    mix[outIdx] += wave * amp * exp(-t / 0.13)
                }
            }

            // 3. Cascading falling coins (8 staggered metallic clinks)
            val coinFreqs = doubleArrayOf(3420.0, 4180.0, 2980.0, 4620.0, 3760.0, 5120.0, 3310.0, 4410.0)
            coinFreqs.forEachIndexed { idx, baseFreq ->
                val startIdx = ((bellStart + 0.14 + idx * 0.068) * SAMPLE_RATE).toInt()
                val coinLen = (0.12 * SAMPLE_RATE).toInt()
                val vol = 0.11 * 0.88.pow(idx.toDouble())
                var phase1 = 0.0
                var phase2 = 0.0
                for (j in 0 until coinLen) {
                    val outIdx = startIdx + j
                    if (outIdx >= count) break
                    val t = j.toDouble() / SAMPLE_RATE
                    val f1 = baseFreq * (1.0 + 0.04 * (t / 0.04).coerceIn(0.0, 1.0))
                    phase1 += 2.0 * PI * f1 / SAMPLE_RATE
                    phase2 += 2.0 * PI * (baseFreq * 1.51) / SAMPLE_RATE
                    val env = vol * exp(-t / 0.025)
                    mix[outIdx] += (sin(phase1) + sin(phase2) * 0.6) * env
                }
            }

            playPcm(toPcm(mix))
        }
    }

    fun playImpactCue() {
        if (!enabled) return
        executor.execute {
            val dur = 0.22
            val count = (SAMPLE_RATE * dur).toInt()
            val mix = DoubleArray(count)
            var phase = 0.0
            var lp = 0.0
            for (i in 0 until count) {
                val t = i.toDouble() / SAMPLE_RATE
                val freq = 165.0 * (36.0 / 165.0).pow((t / 0.14).coerceIn(0.0, 1.0))
                phase += 2.0 * PI * freq / SAMPLE_RATE
                val thump = triangle(phase) * 0.42 * exp(-t / 0.045)

                val white = Random.nextDouble(-1.0, 1.0) * exp(-t / 0.035)
                val cutoff = 2400.0 * (350.0 / 2400.0).pow((t / 0.18).coerceIn(0.0, 1.0))
                val rc = 1.0 / (2.0 * PI * cutoff)
                val dt = 1.0 / SAMPLE_RATE
                val alpha = dt / (rc + dt)
                lp += alpha * (white - lp)
                mix[i] = thump + lp * 0.35
            }
            playPcm(toPcm(mix))
        }
    }

    private fun triangle(phase: Double): Double {
        val norm = (phase / (2.0 * PI)) % 1.0
        val u = if (norm < 0.0) norm + 1.0 else norm
        return 4.0 * kotlin.math.abs(u - 0.5) - 1.0
    }

    private fun toPcm(mix: DoubleArray): ShortArray {
        val out = ShortArray(mix.size)
        for (i in mix.indices) {
            val clamped = mix[i].coerceIn(-1.0, 1.0)
            out[i] = (clamped * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun playPcm(pcm: ShortArray) {
        var track: AudioTrack? = null
        try {
            val byteSize = pcm.size * 2
            track = AudioTrack.Builder()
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
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(byteSize.coerceAtLeast(2))
                .build()
            track.write(pcm, 0, pcm.size)
            track.play()
            val sleepMs = (pcm.size * 1000L / SAMPLE_RATE) + 40L
            Thread.sleep(sleepMs)
        } catch (_: Throwable) {
            // Audio device unavailable on headless/muted runtime
        } finally {
            try {
                track?.stop()
                track?.release()
            } catch (_: Throwable) {
            }
        }
    }
}
