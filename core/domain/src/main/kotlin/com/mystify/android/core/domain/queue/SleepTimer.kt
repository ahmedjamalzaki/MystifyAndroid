package com.mystify.android.core.domain.queue

/**
 * Sleep timer configuration matching Mystify Rust (`crates/mystify/src/everyday.rs`).
 */
sealed interface SleepTimerState {
    data object Off : SleepTimerState
    data class Countdown(val endsAtMs: Long, val totalMinutes: Int) : SleepTimerState
    data class EndOfTrack(val trackUri: String) : SleepTimerState
}

/**
 * Result of evaluating the active sleep timer at the current playback tick.
 */
data class SleepTimerEvaluation(
    val fadeGain: Float,
    val shouldPauseNow: Boolean,
    val blockAutoAdvance: Boolean,
)

/**
 * Linear volume fade during the final 60 seconds of a sleep timer,
 * matching Rust `fade_gain(remaining_ms)`.
 */
object SleepFadeCalculator {
    const val FADE_WINDOW_MS = 60_000L

    fun fadeGain(remainingMs: Long): Float =
        remainingMs.coerceIn(0L, FADE_WINDOW_MS).toFloat() / FADE_WINDOW_MS.toFloat()

    fun evaluate(
        state: SleepTimerState,
        nowMs: Long,
        currentTrackUri: String?,
        currentPositionMs: Long,
        currentDurationMs: Long,
        fadeEnabled: Boolean,
    ): SleepTimerEvaluation = when (state) {
        SleepTimerState.Off -> SleepTimerEvaluation(
            fadeGain = 1f,
            shouldPauseNow = false,
            blockAutoAdvance = false,
        )

        is SleepTimerState.Countdown -> {
            val remainingMs = (state.endsAtMs - nowMs).coerceAtLeast(0L)
            if (remainingMs == 0L) {
                SleepTimerEvaluation(
                    fadeGain = 0f,
                    shouldPauseNow = true,
                    blockAutoAdvance = true,
                )
            } else {
                SleepTimerEvaluation(
                    fadeGain = if (fadeEnabled) fadeGain(remainingMs) else 1f,
                    shouldPauseNow = false,
                    blockAutoAdvance = false,
                )
            }
        }

        is SleepTimerState.EndOfTrack -> {
            val gain = if (
                fadeEnabled &&
                currentTrackUri != null &&
                currentTrackUri == state.trackUri &&
                currentDurationMs > 0L
            ) {
                val remainingMs = (currentDurationMs - currentPositionMs).coerceAtLeast(0L)
                fadeGain(remainingMs)
            } else {
                1f
            }
            SleepTimerEvaluation(
                fadeGain = gain,
                shouldPauseNow = false,
                blockAutoAdvance = true,
            )
        }
    }
}
