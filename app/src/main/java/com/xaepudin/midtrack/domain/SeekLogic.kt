package com.xaepudin.midtrack.domain

import kotlin.math.max
import kotlin.math.min

/**
 * Target computation, guardrails, and playback-position estimation.
 * Pure Kotlin with zero Android imports so the entire decision layer is
 * directly unit-tested on the JVM.
 */
object SeekLogic {

    data class Config(
        val enabled: Boolean,
        val mode: JumpMode,
        val absoluteSeconds: Int,
        val relativePercent: Int,
        val randomMin: Int,
        val randomMax: Int,
        val seekOnAutoNext: Boolean,
        /** Skip tracks shorter than this many seconds (0 = no minimum). */
        val minDurationSec: Int = 0,
        /** Never jump past this percent of the track (0 = no cap). */
        val maxTargetPercent: Int = 0,
        /** Master switch for both guardrails. Off by default. */
        val guardrailsEnabled: Boolean = false,
    )

    fun computeTarget(durationMs: Long, cfg: Config, randomFactor: Double = Math.random()): Long? {
        if (skipReason(durationMs, cfg) != null) return null
        val dur = durationMs / 1000.0
        val t: Double = when (cfg.mode) {
            JumpMode.ABSOLUTE -> cfg.absoluteSeconds.toDouble()
            JumpMode.RANDOM -> {
                val lo = min(cfg.randomMin, cfg.randomMax).toDouble()
                val hi = max(cfg.randomMin, cfg.randomMax).toDouble()
                val f = randomFactor.coerceIn(0.0, 1.0)
                dur * (lo + f * (hi - lo)) / 100.0
            }
            JumpMode.RELATIVE -> dur * cfg.relativePercent / 100.0
        }
        if (!t.isFinite() || t <= 0.0) return null
        // Never land on the very end, and never past the user's cap.
        var ceiling = dur - 2.0
        if (cfg.guardrailsEnabled && cfg.maxTargetPercent in 1..99) {
            ceiling = min(ceiling, dur * cfg.maxTargetPercent / 100.0)
        }
        val maxTarget = max(ceiling, 1.0)
        val clamped = min(max(t, 0.5), maxTarget)
        return (clamped * 1000.0).toLong()
    }

    /**
     * Why this track gets no jump at all, or null when it is a candidate.
     * Shown in the in-memory Activity Log and logged so "nothing happened"
     * is always explainable.
     */
    fun skipReason(durationMs: Long, cfg: Config): String? {
        val dur = durationMs / 1000.0
        if (dur <= 1.0) return "Track length unknown (live stream, ad, or no duration)"
        if (cfg.guardrailsEnabled && cfg.minDurationSec > 0 && dur < cfg.minDurationSec) {
            return "Track is ${formatMs(durationMs)} — shorter than ${formatMs(cfg.minDurationSec * 1000L)} minimum"
        }
        return null
    }

    /**
     * Estimates live playback position from an Android PlaybackState snapshot.
     * Many players do not emit per-second PlaybackState updates while playing,
     * so extrapolating `position + (now - lastUpdate) * speed` ensures natural
     * track endings are detected reliably.
     */
    fun estimatePositionMs(
        positionMs: Long,
        playbackSpeed: Float,
        lastUpdateElapsedMs: Long,
        nowElapsedMs: Long,
        isPlaying: Boolean,
        durationMs: Long = 0L,
    ): Long {
        val base = max(0L, positionMs)
        if (!isPlaying || lastUpdateElapsedMs <= 0L || nowElapsedMs <= lastUpdateElapsedMs) {
            return if (durationMs > 0L) min(base, durationMs) else base
        }
        val effectiveSpeed = if (playbackSpeed > 0f && playbackSpeed.isFinite()) playbackSpeed else 1f
        val elapsedMs = nowElapsedMs - lastUpdateElapsedMs
        val estimated = base + (elapsedMs * effectiveSpeed).toLong()
        return if (durationMs > 0L) min(estimated, durationMs) else estimated
    }

    /** Natural end detection: was the previous track within the last 3 s? */
    fun isAutoNext(lastPositionMs: Long, lastDurationMs: Long): Boolean =
        lastDurationMs > 0 && lastPositionMs >= lastDurationMs - 3000

    /** "1:00", "20%", "15–60%" — concise label shared by every surface. */
    fun modeLabel(cfg: Config): String = when (cfg.mode) {
        JumpMode.ABSOLUTE -> formatMs(cfg.absoluteSeconds * 1000L)
        JumpMode.RANDOM -> {
            val lo = min(cfg.randomMin, cfg.randomMax)
            val hi = max(cfg.randomMin, cfg.randomMax)
            "random $lo–$hi%"
        }
        JumpMode.RELATIVE -> "${cfg.relativePercent}%"
    }

    /** Short badge label for compact UI chips: "1:00", "20%", "15–60%". */
    fun compactModeLabel(cfg: Config): String = when (cfg.mode) {
        JumpMode.ABSOLUTE -> formatMs(cfg.absoluteSeconds * 1000L)
        JumpMode.RANDOM -> {
            val lo = min(cfg.randomMin, cfg.randomMax)
            val hi = max(cfg.randomMin, cfg.randomMax)
            "$lo–$hi%"
        }
        JumpMode.RELATIVE -> "${cfg.relativePercent}%"
    }

    /** ">1:30 · ≤80%" — active guardrails summary, or "" when disabled. */
    fun guardrailLabel(cfg: Config): String {
        if (!cfg.guardrailsEnabled) return ""
        val parts = ArrayList<String>(2)
        if (cfg.minDurationSec > 0) parts += ">${formatMs(cfg.minDurationSec * 1000L)}"
        if (cfg.maxTargetPercent in 1..99) parts += "≤${cfg.maxTargetPercent}%"
        return parts.joinToString(" · ")
    }

    fun formatMs(ms: Long): String {
        val safe = max(0L, ms)
        val total = safe / 1000
        return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
    }
}
