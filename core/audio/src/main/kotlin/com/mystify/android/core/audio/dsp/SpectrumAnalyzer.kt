package com.mystify.android.core.audio.dsp

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure Kotlin Cooley-Tukey radix-2 FFT spectrum analyzer porting Mystify Rust's
 * `crates/mystify-audio/src/spectrum.rs`.
 *
 * Packs stereo L/R into a single complex transform of size 4096 with a Hann window
 * and sums conjugate bin power `power(k) + power(N - k)` so out-of-phase stereo stays visible.
 */
@OptIn(UnstableApi::class)
class SpectrumAnalyzer(
    barCount: Int = DEFAULT_BAR_COUNT,
) {
    private val n = MystifyAudioProcessor.SpectrumTap.FFT_SIZE
    private val halfN = n / 2

    private val window = FloatArray(n) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / n)).toFloat()
    }
    private val leftScratch = FloatArray(n)
    private val rightScratch = FloatArray(n)
    private val re = FloatArray(n)
    private val im = FloatArray(n)
    private val edges = buildLogEdges(barCount, MIN_FREQ_HZ, MAX_FREQ_HZ)
    private var lastHead = 0

    fun readBars(
        tap: MystifyAudioProcessor.SpectrumTap,
        sampleRateHz: Float,
        outLevels: FloatArray,
    ): Boolean {
        val head = tap.snapshotStereo(leftScratch, rightScratch, leaseFrames = 24)
        if (head == lastHead) return false
        lastHead = head

        for (i in 0 until n) {
            val w = window[i]
            re[i] = leftScratch[i] * w
            im[i] = rightScratch[i] * w
        }

        fftInPlace(re, im)

        val hzPerBin = sampleRateHz.coerceAtLeast(1_000f) / n.toFloat()
        val normScale = 4f / (n.toFloat() * n.toFloat())
        val bars = minOf(outLevels.size, edges.size - 1)

        for (b in 0 until bars) {
            val start = (edges[b] / hzPerBin).roundToInt().coerceAtLeast(1)
            val end = (edges[b + 1] / hzPerBin).roundToInt().coerceAtLeast(start + 1).coerceAtMost(halfN)
            var peakPower = 0f
            for (k in start until end) {
                val p1 = re[k] * re[k] + im[k] * im[k]
                val conj = n - k
                val p2 = re[conj] * re[conj] + im[conj] * im[conj]
                val total = p1 + p2
                if (total > peakPower) peakPower = total
            }
            val db = 10f * log10((peakPower * normScale).coerceAtLeast(1e-10f))
            val target = ((db + DB_FLOOR) / DB_FLOOR).coerceIn(0f, 1f)
            val prev = outLevels[b]
            val smoothing = if (target > prev) ATTACK else RELEASE
            outLevels[b] = prev + (target - prev) * smoothing
        }
        return true
    }

    fun reset(outLevels: FloatArray? = null) {
        lastHead = 0
        outLevels?.fill(0f)
    }

    private fun fftInPlace(real: FloatArray, imag: FloatArray) {
        val len = real.size
        var j = 0
        for (i in 1 until len) {
            var bit = len shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
        }

        var size = 2
        while (size <= len) {
            val half = size shr 1
            val angleStep = -2.0 * PI / size
            val wStepRe = cos(angleStep).toFloat()
            val wStepIm = sin(angleStep).toFloat()
            var start = 0
            while (start < len) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until half) {
                    val even = start + k
                    val odd = even + half
                    val tRe = wRe * real[odd] - wIm * imag[odd]
                    val tIm = wRe * imag[odd] + wIm * real[odd]
                    real[odd] = real[even] - tRe
                    imag[odd] = imag[even] - tIm
                    real[even] += tRe
                    imag[even] += tIm
                    val nextRe = wRe * wStepRe - wIm * wStepIm
                    wIm = wRe * wStepIm + wIm * wStepRe
                    wRe = nextRe
                }
                start += size
            }
            size = size shl 1
        }
    }

    companion object {
        const val DEFAULT_BAR_COUNT = 28
        private const val MIN_FREQ_HZ = 24f
        private const val MAX_FREQ_HZ = 18_000f
        private const val DB_FLOOR = 78f
        private const val ATTACK = 0.72f
        private const val RELEASE = 0.21f

        private fun buildLogEdges(barCount: Int, minHz: Float, maxHz: Float): FloatArray {
            val ratio = (maxHz / minHz).toDouble()
            return FloatArray(barCount + 1) { i ->
                (minHz * ratio.pow(i.toDouble() / barCount)).toFloat()
            }
        }
    }
}
