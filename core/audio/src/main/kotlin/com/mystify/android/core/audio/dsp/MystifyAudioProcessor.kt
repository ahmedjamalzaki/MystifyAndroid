package com.mystify.android.core.audio.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.mystify.android.core.model.EqConfig
import com.mystify.android.core.model.EqEffect
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Pure Kotlin Media3 [BaseAudioProcessor] porting Mystify's Rust DSP pipeline
 * (`crates/mystify-audio/src/eq.rs` and `crates/mystify-audio/src/spectrum.rs`):
 *
 * - 6/12-band Biquad Peaking EQ (`Q = 1.15`, ±6 dB) with smooth parameter ramping
 * - Automatic headroom preamp computed off the audio thread (512-point log sweep)
 * - 8 creative DSP effects (Underwater, Underwater Wave, Lo-Fi, Telephone, Echo, Chorus, Reverb)
 * - Loudness normalization & sleep-timer fade gain staging
 * - Channel-linked zero-latency soft-knee peak limiter (5ms lookahead, ceiling 0.966)
 * - Lock-free ring-buffer tap with lease counter for live spectrum analyzers
 */
@OptIn(UnstableApi::class)
@Singleton
class MystifyAudioProcessor @Inject constructor() : BaseAudioProcessor() {

    private data class Snapshot(
        val config: EqConfig,
        val bandGains: FloatArray,
        val preampLinear: Float,
    )

    private val desiredConfig = AtomicReference(EqConfig())
    private val version = AtomicLong(1L)
    private var appliedVersion = 0L

    @Volatile
    private var snapshot = Snapshot(EqConfig(), FloatArray(EqConfig.TOTAL_BANDS), 1f)

    @Volatile
    private var sampleRateHz = 48_000f

    @Volatile
    private var normalizationGain = 1f

    @Volatile
    private var sleepFadeGain = 1f

    /** Lock-free ring buffer capturing post-EQ stereo samples for spectrum rendering. */
    val spectrumTap = SpectrumTap()

    private var channelCount = 2
    private var inputEncoding = C.ENCODING_PCM_16BIT

    private val targetGains = FloatArray(EqConfig.TOTAL_BANDS)
    private val currentGains = FloatArray(EqConfig.TOTAL_BANDS)
    private val coeffs = Array(EqConfig.TOTAL_BANDS) { Biquad() }
    private var filterStates = Array(2) { Array(EqConfig.TOTAL_BANDS) { BiquadState() } }
    private val activeBands = IntArray(EqConfig.TOTAL_BANDS)
    private var activeBandCount = 0

    private var tick = 0
    private var smoothCoeff = 0.05f
    private var rampCoeff = 0.005f
    private var preampLinear = 1f
    private var targetPreampLinear = 1f

    private var wantedEffect = EqEffect.NONE
    private var activeEffect = EqEffect.NONE
    private var effectMix = 0f
    private var effectRamp = 0.001f
    private var fxPhase = 0.0
    private val fxCoeffs = Array(2) { Biquad() }
    private var fxChannels = Array(2) { EffectChannel(48_000f) }
    private var lofiPeriod = 4

    private var limiter = SoftLimiter(48_000f)
    private var scratchFrame = FloatArray(2)
    private var workBuffer = FloatArray(0)

    fun configureEq(config: EqConfig) {
        val clean = config.sanitized()
        desiredConfig.set(clean)
        recomputeSnapshot(clean, sampleRateHz)
    }

    fun setNormalizationGain(linearGain: Float) {
        normalizationGain = if (linearGain.isFinite() && linearGain > 0f) linearGain else 1f
    }

    fun setSleepFadeGain(linearGain: Float) {
        sleepFadeGain = if (linearGain.isFinite()) linearGain.coerceIn(0f, 1f) else 1f
    }

    fun currentAutoPreampDb(): Float = computePreampDb(desiredConfig.get(), sampleRateHz)

    fun currentSampleRateHz(): Float = sampleRateHz

    private fun recomputeSnapshot(config: EqConfig, fs: Float) {
        val gains = config.effectiveBandGains()
        val preampDb = if (config.enabled) computePreampDb(config, fs) else 0f
        val preampAmp = 10.0.pow(preampDb / 20.0).toFloat()
        snapshot = Snapshot(config = config, bandGains = gains, preampLinear = preampAmp)
        version.incrementAndGet()
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val enc = inputAudioFormat.encoding
        if (enc != C.ENCODING_PCM_16BIT && enc != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        if (inputAudioFormat.channelCount <= 0 || inputAudioFormat.sampleRate <= 0) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        inputEncoding = inputAudioFormat.encoding
        val fs = inputAudioFormat.sampleRate.toFloat().coerceAtLeast(1_000f)
        sampleRateHz = fs

        smoothCoeff = (1.0 - exp(-32.0 / (0.009 * fs))).toFloat()
        rampCoeff = (1.0 - exp(-1.0 / (0.009 * fs))).toFloat()
        effectRamp = (1.0 - exp(-1.0 / (0.045 * fs))).toFloat()
        lofiPeriod = (fs / 11_025f).roundToInt().coerceAtLeast(1)

        filterStates = Array(channelCount) { Array(EqConfig.TOTAL_BANDS) { BiquadState() } }
        fxChannels = Array(channelCount) { EffectChannel(fs) }
        limiter = SoftLimiter(fs)
        scratchFrame = FloatArray(channelCount)
        fxPhase = 0.0
        tick = 0

        recomputeSnapshot(desiredConfig.get(), fs)
        val snap = snapshot
        appliedVersion = version.get()
        for (i in 0 until EqConfig.TOTAL_BANDS) {
            targetGains[i] = snap.bandGains[i]
            currentGains[i] = snap.bandGains[i]
        }
        preampLinear = snap.preampLinear
        targetPreampLinear = snap.preampLinear
        wantedEffect = if (snap.config.enabled) snap.config.effect else EqEffect.NONE
        activeEffect = wantedEffect
        effectMix = if (activeEffect == EqEffect.NONE) 0f else 1f
        updateFilterCoeffs(fs)
        updateFxCoeffs(fs)
    }

    override fun onReset() {
        workBuffer = FloatArray(0)
        spectrumTap.reset()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val currentVersion = version.get()
        if (currentVersion != appliedVersion) {
            val snap = snapshot
            for (i in 0 until EqConfig.TOTAL_BANDS) targetGains[i] = snap.bandGains[i]
            targetPreampLinear = snap.preampLinear
            wantedEffect = if (snap.config.enabled) snap.config.effect else EqEffect.NONE
            appliedVersion = currentVersion
        }

        val bytesPerSample = if (inputEncoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val sampleCount = remaining / bytesPerSample
        val frameCount = sampleCount / channelCount
        if (frameCount == 0) return

        val needCapture = spectrumTap.consumeLease()
        val normAndSleep = normalizationGain * sleepFadeGain
        val fs = sampleRateHz

        if (workBuffer.size < sampleCount) {
            workBuffer = FloatArray(sampleCount)
        }

        // Decode input PCM into internal float working buffer.
        if (inputEncoding == C.ENCODING_PCM_FLOAT) {
            for (i in 0 until sampleCount) {
                workBuffer[i] = sanitizeSample(inputBuffer.float)
            }
        } else {
            for (i in 0 until sampleCount) {
                workBuffer[i] = inputBuffer.short / 32_768f
            }
        }

        // Apply EQ cascade, creative DSP effect, preamp, and post-EQ spectrum tap.
        var idx = 0
        for (f in 0 until frameCount) {
            for (ch in 0 until channelCount) {
                val out = processSample(ch, workBuffer[idx], fs) * preampLinear
                workBuffer[idx] = out
                scratchFrame[ch] = out
                idx++
            }
            if (needCapture) {
                val left = scratchFrame[0]
                val right = if (channelCount > 1) scratchFrame[1] else left
                spectrumTap.push(left, right)
            }
        }

        // Apply loudness normalization and sleep-timer fade before final soft-knee limiter.
        if (normAndSleep != 1f) {
            for (i in 0 until sampleCount) {
                workBuffer[i] *= normAndSleep
            }
        }

        limiter.processBuffer(workBuffer, sampleCount, channelCount)

        val outputBuffer = replaceOutputBuffer(frameCount * channelCount * bytesPerSample)
            .order(ByteOrder.nativeOrder())

        if (inputEncoding == C.ENCODING_PCM_FLOAT) {
            for (i in 0 until sampleCount) {
                outputBuffer.putFloat(workBuffer[i])
            }
        } else {
            for (i in 0 until sampleCount) {
                val scaled = (workBuffer[i].coerceIn(-1f, 1f) * 32_767f).roundToInt()
                outputBuffer.putShort(scaled.toShort())
            }
        }
        outputBuffer.flip()
    }

    private fun processSample(channel: Int, rawX: Float, fs: Float): Float {
        if (channel == 0) {
            tick = (tick + 1) and 31
            val diffAmp = targetPreampLinear - preampLinear
            preampLinear = if (abs(diffAmp) < 0.00005f) {
                targetPreampLinear
            } else {
                preampLinear + diffAmp * rampCoeff
            }

            if (activeEffect != wantedEffect) {
                effectMix += (0f - effectMix) * effectRamp
                if (effectMix < 0.001f) {
                    effectMix = 0f
                    activeEffect = wantedEffect
                    resetFxStates()
                    updateFxCoeffs(fs)
                }
            } else {
                val targetMix = if (activeEffect == EqEffect.NONE) 0f else 1f
                val diffMix = targetMix - effectMix
                effectMix = if (abs(diffMix) < 0.0005f) targetMix else effectMix + diffMix * effectRamp
            }

            val lfoRate = when (activeEffect) {
                EqEffect.UNDERWATER_WAVE -> WATER_LFO_HZ
                EqEffect.CHORUS -> CHORUS_LFO_HZ
                else -> 0.0
            }
            if (lfoRate > 0.0) {
                fxPhase += TAU * lfoRate / fs
                if (fxPhase >= TAU) fxPhase -= TAU
            }

            if (tick == 0) {
                if (gainsDiffer()) updateFilterCoeffs(fs)
                if (activeEffect == EqEffect.UNDERWATER_WAVE) updateFxCoeffs(fs)
            }
        }

        var y = rawX.coerceIn(-16f, 16f).toDouble()
        val states = filterStates[channel]
        for (k in 0 until activeBandCount) {
            val band = activeBands[k]
            y = states[band].run(coeffs[band], y)
        }

        if (effectMix > 0.001f && activeEffect != EqEffect.NONE) {
            val dry = y.toFloat()
            val wet = processEffect(channel, dry, fs)
            y = (dry + (wet - dry) * effectMix).toDouble()
        }
        return y.toFloat()
    }

    private fun processEffect(channel: Int, dry: Float, fs: Float): Float {
        val ch = fxChannels[channel]
        return when (activeEffect) {
            EqEffect.NONE -> dry
            EqEffect.UNDERWATER, EqEffect.UNDERWATER_WAVE -> {
                val a = ch.states[0].run(fxCoeffs[0], dry.toDouble())
                ch.states[1].run(fxCoeffs[1], a).toFloat()
            }
            EqEffect.TELEPHONE -> {
                val hp = ch.states[0].run(fxCoeffs[0], dry.toDouble())
                val lp = ch.states[1].run(fxCoeffs[1], hp).toFloat()
                tanh(lp * 1.7f) * 0.78f
            }
            EqEffect.LO_FI -> {
                val lp = ch.states[0].run(fxCoeffs[0], dry.toDouble()).toFloat()
                if (ch.holdRemaining == 0) {
                    ch.holdValue = (lp * 96f).roundToInt() / 96f
                    ch.holdRemaining = lofiPeriod - 1
                } else {
                    ch.holdRemaining--
                }
                ch.holdValue
            }
            EqEffect.ECHO -> {
                val delayed = ch.echo.read(fs * 0.24f)
                ch.echo.write(dry + delayed * 0.32f)
                dry + delayed * 0.48f
            }
            EqEffect.CHORUS -> {
                val lfo = sin(fxPhase + channel * 0.9).toFloat()
                val delayed = ch.chorus.read(fs * (14f + 3f * lfo) / 1000f)
                ch.chorus.write(dry)
                dry * 0.68f + delayed * 0.42f
            }
            EqEffect.REVERB -> {
                var sum = 0f
                for (i in ch.reverb.indices) {
                    val line = ch.reverb[i]
                    val delayed = line.read(line.maxDelayFloat)
                    line.write(dry + delayed * 0.52f)
                    sum += delayed
                }
                dry * 0.78f + sum * 0.19f
            }
        }
    }

    private fun gainsDiffer(): Boolean {
        for (i in 0 until EqConfig.TOTAL_BANDS) {
            if (currentGains[i] != targetGains[i]) return true
        }
        return false
    }

    private fun updateFilterCoeffs(fs: Float) {
        activeBandCount = 0
        for (i in 0 until EqConfig.TOTAL_BANDS) {
            val diff = targetGains[i] - currentGains[i]
            currentGains[i] = if (abs(diff) < 0.0005f) {
                targetGains[i]
            } else {
                currentGains[i] + diff * smoothCoeff
            }
            val gainDb = currentGains[i]
            if (abs(gainDb) < 0.0001f) {
                for (ch in filterStates) ch[i].reset()
            } else {
                activeBands[activeBandCount++] = i
                coeffs[i] = Biquad.peaking(fs, EqConfig.PRO_FREQUENCIES_HZ[i], gainDb)
            }
        }
    }

    private fun updateFxCoeffs(fs: Float) {
        val hi = fs * 0.45f
        when (activeEffect) {
            EqEffect.UNDERWATER -> {
                fxCoeffs[0] = Biquad.lowpass(fs, WATER_STATIC_CUTOFF.coerceAtMost(hi), WATER_Q1)
                fxCoeffs[1] = Biquad.lowpass(fs, (WATER_STATIC_CUTOFF * 1.45f).coerceAtMost(hi), WATER_Q2)
            }
            EqEffect.UNDERWATER_WAVE -> {
                val mult = 1f + WATER_DEPTH * sin(fxPhase).toFloat()
                fxCoeffs[0] = Biquad.lowpass(fs, (WATER_WAVE_CUTOFF * mult).coerceAtMost(hi), WATER_Q1)
                fxCoeffs[1] = Biquad.lowpass(fs, (WATER_WAVE_CUTOFF * 1.45f * mult).coerceAtMost(hi), WATER_Q2)
            }
            EqEffect.TELEPHONE -> {
                fxCoeffs[0] = Biquad.highpass(fs, 320f, 0.75f)
                fxCoeffs[1] = Biquad.lowpass(fs, 3200f, 0.70f)
            }
            EqEffect.LO_FI -> {
                fxCoeffs[0] = Biquad.lowpass(fs, 3400f, 0.70f)
            }
            else -> Unit
        }
    }

    private fun resetFxStates() {
        fxPhase = 0.0
        for (ch in fxChannels) ch.reset()
    }

    companion object {
        private const val TAU = 2.0 * PI
        private const val EQ_Q = 1.15
        private const val WATER_STATIC_CUTOFF = 480f
        private const val WATER_WAVE_CUTOFF = 560f
        private const val WATER_LFO_HZ = 0.27
        private const val WATER_DEPTH = 0.24f
        private const val CHORUS_LFO_HZ = 0.55
        private const val WATER_Q1 = 1.08f
        private const val WATER_Q2 = 0.72f

        private const val LIMITER_KNEE = 0.88f
        private const val LIMITER_CEILING = 0.966f
        private const val LIMITER_ATTACK_SECS = 0.0015f
        private const val LIMITER_RELEASE_SECS = 0.180f
        private const val LIMITER_LOOKAHEAD_SECS = 0.005f

        private fun sanitizeSample(v: Float): Float = if (v.isFinite()) v else 0f

        /**
         * Matches Rust `EqConfig::preamp_db`: 512-point logarithmic frequency sweep
         * computing exact peak gain compensation across overlapping bands.
         */
        fun computePreampDb(config: EqConfig, sampleRateHz: Float): Float {
            val clean = config.sanitized()
            clean.preampDb?.let { return it }
            val gains = clean.effectiveBandGains()
            if (gains.none { it > 0f }) return 0f

            val fs = sampleRateHz.coerceAtLeast(1_000f).toDouble()
            val cw = DoubleArray(EqConfig.TOTAL_BANDS)
            val alphaSq = DoubleArray(EqConfig.TOTAL_BANDS)
            val a2 = DoubleArray(EqConfig.TOTAL_BANDS)
            for (i in 0 until EqConfig.TOTAL_BANDS) {
                val w = TAU * (EqConfig.PRO_FREQUENCIES_HZ[i] / fs).coerceAtMost(0.45)
                cw[i] = cos(w)
                alphaSq[i] = (sin(w) / (2.0 * EQ_Q)).pow(2.0)
                a2[i] = 10.0.pow(gains[i] / 20.0)
            }

            var peak = 1.0
            val step = (fs * 0.49 / 15.0).pow(1.0 / 512.0)
            var freq = 15.0
            repeat(513) {
                val w = TAU * freq / fs
                val s = sin(w)
                val c = cos(w)
                var mag = 1.0
                for (i in 0 until EqConfig.TOTAL_BANDS) {
                    val gainA2 = a2[i]
                    if (gainA2 == 1.0) continue
                    val u = (c - cw[i]).pow(2.0)
                    val v = s * s * alphaSq[i]
                    mag *= (u + v * gainA2) / (u + v / gainA2)
                }
                if (mag > peak) peak = mag
                freq *= step
            }
            return -ceil(100.0 * log10(peak)).toFloat() / 10f
        }
    }

    private data class Biquad(
        val b0: Double = 1.0,
        val b1: Double = 0.0,
        val b2: Double = 0.0,
        val a1: Double = 0.0,
        val a2: Double = 0.0,
    ) {
        companion object {
            fun peaking(fs: Float, freq: Float, db: Float): Biquad {
                val w = TAU * (freq / fs.coerceAtLeast(1_000f)).coerceAtMost(0.45f)
                val a = 10.0.pow(db / 40.0)
                val alpha = sin(w) / (2.0 * EQ_Q)
                val norm = 1.0 / (1.0 + alpha / a)
                return Biquad(
                    b0 = (1.0 + alpha * a) * norm,
                    b1 = -2.0 * cos(w) * norm,
                    b2 = (1.0 - alpha * a) * norm,
                    a1 = -2.0 * cos(w) * norm,
                    a2 = (1.0 - alpha / a) * norm,
                )
            }

            fun lowpass(fs: Float, freq: Float, q: Float): Biquad {
                val w = TAU * (freq / fs.coerceAtLeast(1_000f)).coerceIn(0.0001f, 0.45f)
                val s = sin(w)
                val c = cos(w)
                val alpha = s / (2.0 * q.coerceAtLeast(0.05f))
                val norm = 1.0 / (1.0 + alpha)
                return Biquad(
                    b0 = (1.0 - c) * 0.5 * norm,
                    b1 = (1.0 - c) * norm,
                    b2 = (1.0 - c) * 0.5 * norm,
                    a1 = -2.0 * c * norm,
                    a2 = (1.0 - alpha) * norm,
                )
            }

            fun highpass(fs: Float, freq: Float, q: Float): Biquad {
                val w = TAU * (freq / fs.coerceAtLeast(1_000f)).coerceIn(0.0001f, 0.45f)
                val s = sin(w)
                val c = cos(w)
                val alpha = s / (2.0 * q.coerceAtLeast(0.05f))
                val norm = 1.0 / (1.0 + alpha)
                return Biquad(
                    b0 = (1.0 + c) * 0.5 * norm,
                    b1 = -(1.0 + c) * norm,
                    b2 = (1.0 + c) * 0.5 * norm,
                    a1 = -2.0 * c * norm,
                    a2 = (1.0 - alpha) * norm,
                )
            }
        }
    }

    private class BiquadState {
        private var x1 = 0.0
        private var x2 = 0.0
        private var y1 = 0.0
        private var y2 = 0.0

        fun run(c: Biquad, x: Double): Double {
            var y = c.b0 * x + c.b1 * x1 + c.b2 * x2 - c.a1 * y1 - c.a2 * y2
            if (abs(y) < 1e-30) y = 0.0 // Flush denormals.
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            return y
        }

        fun reset() {
            x1 = 0.0
            x2 = 0.0
            y1 = 0.0
            y2 = 0.0
        }
    }

    private class DelayLine(maxSamples: Int) {
        private val buffer = FloatArray(maxSamples.coerceAtLeast(4))
        private var pos = 0
        val maxDelayFloat: Float = (buffer.size - 1).toFloat()

        fun read(delaySamples: Float): Float {
            val len = buffer.size
            val delay = delaySamples.coerceIn(1f, (len - 1).toFloat())
            var p = pos - delay
            while (p < 0f) p += len
            val i0 = p.toInt() % len
            val i1 = (i0 + 1) % len
            val frac = p - p.toInt()
            return buffer[i0] + (buffer[i1] - buffer[i0]) * frac
        }

        fun write(sample: Float) {
            buffer[pos] = sample
            pos = (pos + 1) % buffer.size
        }

        fun clear() {
            buffer.fill(0f)
            pos = 0
        }
    }

    private class EffectChannel(fs: Float) {
        val states = Array(2) { BiquadState() }
        val echo = DelayLine(ceil(fs * 0.30f).toInt() + 4)
        val chorus = DelayLine(ceil(fs * 0.035f).toInt() + 4)
        val reverb = arrayOf(
            DelayLine(ceil(fs * 0.0297f).toInt() + 4),
            DelayLine(ceil(fs * 0.0371f).toInt() + 4),
            DelayLine(ceil(fs * 0.0411f).toInt() + 4),
        )
        var holdRemaining = 0
        var holdValue = 0f

        fun reset() {
            states.forEach { it.reset() }
            echo.clear()
            chorus.clear()
            reverb.forEach { it.clear() }
            holdRemaining = 0
            holdValue = 0f
        }
    }

    /**
     * Allocation-free channel-linked soft-knee peak limiter with 5ms monotonic-deque lookahead.
     */
    private class SoftLimiter(fs: Float) {
        private val safeFs = fs.coerceAtLeast(1_000f)
        private val attack = (1.0 - exp(-1.0 / (LIMITER_ATTACK_SECS * safeFs))).toFloat()
        private val release = (1.0 - exp(-1.0 / (LIMITER_RELEASE_SECS * safeFs))).toFloat()
        private val lookaheadFrames = (safeFs * LIMITER_LOOKAHEAD_SECS).roundToInt().coerceIn(1, 512)
        private val dequeCap = lookaheadFrames + 1
        private val dequeIndices = IntArray(dequeCap)
        private val dequePeaks = FloatArray(dequeCap)
        private var gain = 1f

        private fun targetGain(peak: Float): Float {
            if (peak <= LIMITER_KNEE) return 1f
            val kneeEnd = 2f * LIMITER_CEILING - LIMITER_KNEE
            return if (peak < kneeEnd) {
                val t = (peak - LIMITER_KNEE) / (kneeEnd - LIMITER_KNEE)
                val out = LIMITER_KNEE + (LIMITER_CEILING - LIMITER_KNEE) * (2f * t - t * t)
                (out / peak).coerceAtMost(1f)
            } else {
                (LIMITER_CEILING / peak).coerceAtMost(1f)
            }
        }

        private fun softCeiling(x: Float): Float {
            val a = abs(x)
            if (a <= LIMITER_CEILING) return x
            val room = 1f - LIMITER_CEILING
            val shaped = LIMITER_CEILING + room * tanh((a - LIMITER_CEILING) / room)
            return (if (x < 0f) -shaped else shaped).coerceIn(-1f, 1f)
        }

        fun processBuffer(buffer: FloatArray, sampleCount: Int, channels: Int) {
            if (channels <= 0 || sampleCount <= 0) return
            val frames = sampleCount / channels

            var anyHot = gain < 1f
            if (!anyHot) {
                for (i in 0 until sampleCount) {
                    if (abs(buffer[i]) > LIMITER_KNEE) {
                        anyHot = true
                        break
                    }
                }
                if (!anyHot) return
            }

            val window = lookaheadFrames.coerceAtMost(frames).coerceAtLeast(1)
            var head = 0
            var tail = 0
            var count = 0

            fun framePeak(f: Int): Float {
                var p = 0f
                val base = f * channels
                for (c in 0 until channels) {
                    val a = abs(buffer[base + c])
                    if (a > p) p = a
                }
                return p
            }

            fun pushPeak(index: Int, value: Float) {
                while (count > 0) {
                    val back = (tail + dequeCap - 1) % dequeCap
                    if (dequePeaks[back] <= value) {
                        tail = back
                        count--
                    } else {
                        break
                    }
                }
                dequeIndices[tail] = index
                dequePeaks[tail] = value
                tail = (tail + 1) % dequeCap
                count++
            }

            for (f in 0 until window) pushPeak(f, framePeak(f))

            for (i in 0 until frames) {
                while (count > 0 && dequeIndices[head] < i) {
                    head = (head + 1) % dequeCap
                    count--
                }
                val ahead = if (count > 0) dequePeaks[head] else 0f
                val nextF = i + window
                if (nextF < frames) pushPeak(nextF, framePeak(nextF))

                val base = i * channels
                var peak = ahead
                for (c in 0 until channels) {
                    val a = abs(buffer[base + c])
                    if (a > peak) peak = a
                }
                if (gain >= 1f && peak <= LIMITER_KNEE) continue

                val desired = targetGain(peak)
                if (desired < gain) {
                    gain += (desired - gain) * attack
                } else {
                    gain += (desired - gain) * release
                    if (gain > 0.9995f && desired >= 1f) gain = 1f
                }

                for (c in 0 until channels) {
                    buffer[base + c] = softCeiling(buffer[base + c] * gain)
                }
            }
        }
    }

    /**
     * Lock-free stereo ring buffer with lease counter matching Rust `spectrum::Tap`.
     * When the spectrum UI is hidden, `lease` expires to 0 and audio thread skips writes.
     */
    class SpectrumTap {
        private val ring = AtomicLongArray(CAPACITY)
        private val head = AtomicInteger(0)
        private val lease = AtomicInteger(0)

        fun consumeLease(): Boolean {
            while (true) {
                val cur = lease.get()
                if (cur <= 0) return false
                if (lease.compareAndSet(cur, cur - 1)) return true
            }
        }

        fun push(left: Float, right: Float) {
            val lBits = left.toRawBits().toLong() and 0xFFFF_FFFFL
            val rBits = right.toRawBits().toLong() and 0xFFFF_FFFFL
            val h = head.get()
            ring.set(h % CAPACITY, lBits or (rBits shl 32))
            head.lazySet(h + 1)
        }

        /** Called from UI thread when drawing the equalizer spectrum. */
        fun snapshotStereo(leftOut: FloatArray, rightOut: FloatArray, leaseFrames: Int = 24): Int {
            lease.set(leaseFrames)
            val count = minOf(leftOut.size, rightOut.size, FFT_SIZE)
            val h = head.get()
            val start = h - count
            for (i in 0 until count) {
                val slot = ((start + i) % CAPACITY + CAPACITY) % CAPACITY
                val packed = ring.get(slot)
                leftOut[i] = Float.fromBits(packed.toInt())
                rightOut[i] = Float.fromBits((packed ushr 32).toInt())
            }
            return h
        }

        fun reset() {
            lease.set(0)
            head.set(0)
        }

        companion object {
            const val FFT_SIZE = 4096
            private const val CAPACITY = FFT_SIZE * 2
        }
    }
}
