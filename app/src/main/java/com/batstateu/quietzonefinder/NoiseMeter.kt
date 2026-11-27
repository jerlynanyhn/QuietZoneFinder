package com.batstateu.quietzonefinder

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

object NoiseMeter {
    /**
     * Two-point piecewise calibration for Realme 6 (VOICE_RECOGNITION linear path),
     * trimmed by -4.0 dB to align quiet, moderate, and loud tiers with iPad NIOSH LAeq:
     * - Maps quiet room floor (-82 dBFS) -> ~44 dBA
     * - Maps conversational/ambient mid-level (-56 dBFS) -> ~64 dBA
     * - Preserves 0.72 upper slope above -56 dBFS so loud sources track without capping.
     */
    internal fun rmsToCalibratedDba(rms: Double): Int {
        if (rms <= 1e-6) return 40
        val rawDbfs = 20.0 * log10(rms)

        val calibrated = when {
            rawDbfs < -56.0 -> {
                val clampedRaw = rawDbfs.coerceAtLeast(-90.0)
                44.0 + ((clampedRaw - (-82.0)) / 26.0) * 20.0
            }
            else -> {
                64.0 + (rawDbfs - (-56.0)) * 0.72
            }
        }

        return calibrated.roundToInt().coerceIn(38, 110)
    }

    private fun buildRecord(
        source: Int,
        sampleRate: Int,
        channelConfig: Int,
        audioFormat: Int,
        bufferSize: Int
    ): AudioRecord? = try {
        val record = AudioRecord(source, sampleRate, channelConfig, audioFormat, bufferSize)
        if (record.state == AudioRecord.STATE_INITIALIZED) record else {
            record.release()
            null
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Measures a 10-second A-weighted equivalent level (LAeq).
     * Returns the calibrated dBA, or null if the measurement was cancelled (isStopped) or the
     * microphone could not be used. Never returns a made-up value.
     */
    @SuppressLint("MissingPermission")
    suspend fun measureFor10Seconds(
        isStopped: () -> Boolean,
        onTick: (currentDb: Int, secondsLeft: Int) -> Unit
    ): Int? = withContext(Dispatchers.IO) {
        val sampleRate = 44100
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)

        if (minBufferSize == AudioRecord.ERROR || minBufferSize == AudioRecord.ERROR_BAD_VALUE) {
            return@withContext null
        }

        val samplesPerBlock = sampleRate / 10
        val bufferSize = maxOf(minBufferSize, samplesPerBlock * 2)

        val audioRecord =
            buildRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate, channelConfig, audioFormat, bufferSize)
                ?: buildRecord(MediaRecorder.AudioSource.DEFAULT, sampleRate, channelConfig, audioFormat, bufferSize)
                ?: return@withContext null

        val buffer = ShortArray(samplesPerBlock)
        val filter = AWeightingFilter44k()

        var totalWeightedSquares = 0.0
        var totalSamples = 0L

        val warmUpMs = 250L
        val totalDurationMs = 10_250L
        var lastUiUpdateMs = 0L

        try {
            audioRecord.startRecording()
            if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                return@withContext null
            }
            val startTime = System.currentTimeMillis()

            while (true) {
                ensureActive() // lets Back/Cancel stop the loop immediately and release the mic
                val elapsed = System.currentTimeMillis() - startTime
                if (elapsed >= totalDurationMs) break
                if (isStopped()) return@withContext null

                val readCount = audioRecord.read(buffer, 0, buffer.size)
                if (readCount < 0) return@withContext null // mic error / mic taken by another app

                if (readCount > 0) {
                    var blockSumSquares = 0.0
                    for (i in 0 until readCount) {
                        val normalized = buffer[i].toDouble() / 32767.0
                        val weighted = filter.process(normalized)
                        blockSumSquares += weighted * weighted
                    }

                    if (elapsed >= warmUpMs) {
                        totalWeightedSquares += blockSumSquares
                        totalSamples += readCount

                        if (elapsed - lastUiUpdateMs >= 200L && totalSamples > 0L) {
                            lastUiUpdateMs = elapsed
                            val runningRms = sqrt(totalWeightedSquares / totalSamples)
                            val runningLaeq = rmsToCalibratedDba(runningRms)
                            val secondsLeft = (((totalDurationMs - elapsed) + 999L) / 1000L)
                                .toInt()
                                .coerceIn(1, 10)

                            withContext(Dispatchers.Main) {
                                onTick(runningLaeq, secondsLeft)
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withContext null // e.g. mic busy (IllegalStateException) or permission revoked
        } finally {
            try {
                audioRecord.stop()
            } catch (_: Exception) { }
            audioRecord.release()
        }

        return@withContext if (totalSamples > 0L) {
            rmsToCalibratedDba(sqrt(totalWeightedSquares / totalSamples))
        } else {
            null
        }
    }

    private class AWeightingFilter44k {
        private val s1 = Biquad(
            b0 = 0.99706716, b1 = -1.99413432, b2 = 0.99706716,
            a1 = -1.99412572, a2 = 0.99414292
        )
        private val s2 = Biquad(
            b0 = 0.94696962, b1 = -1.89393924, b2 = 0.94696962,
            a1 = -1.89119242, a2 = 0.89668606
        )
        private val s3 = Biquad(
            b0 = 0.25574113, b1 = 0.51148225, b2 = 0.25574113,
            a1 = -0.14053608, a2 = 0.16350059
        )

        fun process(x: Double): Double = s3.process(s2.process(s1.process(x)))

        private class Biquad(
            private val b0: Double,
            private val b1: Double,
            private val b2: Double,
            private val a1: Double,
            private val a2: Double
        ) {
            private var z1 = 0.0
            private var z2 = 0.0

            fun process(x: Double): Double {
                val y = b0 * x + z1
                z1 = b1 * x - a1 * y + z2
                z2 = b2 * x - a2 * y
                return y
            }
        }
    }
}