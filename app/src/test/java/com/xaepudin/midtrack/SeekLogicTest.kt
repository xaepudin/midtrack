package com.xaepudin.midtrack

import com.xaepudin.midtrack.domain.JumpMode
import com.xaepudin.midtrack.domain.SeekLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for target computation, guardrails, playback position
 * extrapolation, natural-end detection, and formatting.
 */
class SeekLogicTest {

    private fun cfg(
        mode: JumpMode = JumpMode.RELATIVE,
        absoluteSeconds: Int = 60,
        relativePercent: Int = 20,
        randomMin: Int = 15,
        randomMax: Int = 60,
        autoNext: Boolean = true,
        minDurationSec: Int = 0,
        maxTargetPercent: Int = 0,
        guardrailsEnabled: Boolean = true,
    ) = SeekLogic.Config(
        enabled = true,
        mode = mode,
        absoluteSeconds = absoluteSeconds,
        relativePercent = relativePercent,
        randomMin = randomMin,
        randomMax = randomMax,
        seekOnAutoNext = autoNext,
        minDurationSec = minDurationSec,
        maxTargetPercent = maxTargetPercent,
        guardrailsEnabled = guardrailsEnabled,
    )

    // ---- target computation ----

    @Test
    fun `percent mode lands the configured fraction in`() {
        assertEquals(60_000L, SeekLogic.computeTarget(300_000L, cfg(relativePercent = 20)))
    }

    @Test
    fun `absolute mode ignores the track length`() {
        assertEquals(60_000L, SeekLogic.computeTarget(600_000L, cfg(mode = JumpMode.ABSOLUTE)))
        assertEquals(60_000L, SeekLogic.computeTarget(120_000L, cfg(mode = JumpMode.ABSOLUTE)))
    }

    @Test
    fun `random mode stays inside its window`() {
        val c = cfg(mode = JumpMode.RANDOM, randomMin = 15, randomMax = 60)
        assertEquals(30_000L, SeekLogic.computeTarget(200_000L, c, randomFactor = 0.0))
        assertEquals(120_000L, SeekLogic.computeTarget(200_000L, c, randomFactor = 1.0))
        repeat(100) {
            val target = SeekLogic.computeTarget(200_000L, c) ?: error("expected a target")
            assertTrue("$target below the window", target >= 30_000L)
            assertTrue("$target above the window", target <= 120_000L)
        }
    }

    // ---- unknown duration ----

    @Test
    fun `a track with no length is never seeked`() {
        assertNull(SeekLogic.computeTarget(0L, cfg()))
        assertNull(SeekLogic.computeTarget(1000L, cfg()))
        assertNull(SeekLogic.computeTarget(-1L, cfg(mode = JumpMode.ABSOLUTE)))
        assertNotNull(SeekLogic.skipReason(0L, cfg()))
    }

    // ---- guardrails ----

    @Test
    fun `guardrails do nothing until the master switch is on`() {
        val off = cfg(minDurationSec = 90, maxTargetPercent = 30, guardrailsEnabled = false)
        assertNull(SeekLogic.skipReason(60_000L, off))
        assertEquals(
            60_000L,
            SeekLogic.computeTarget(120_000L, off.copy(mode = JumpMode.ABSOLUTE)),
        )
        assertEquals("", SeekLogic.guardrailLabel(off))
        assertNull(SeekLogic.computeTarget(0L, off))
    }

    @Test
    fun `short tracks are skipped when a minimum is set`() {
        val c = cfg(minDurationSec = 90)
        assertNull(SeekLogic.computeTarget(60_000L, c))
        assertNotNull(SeekLogic.computeTarget(90_000L, c))
        assertTrue(SeekLogic.skipReason(60_000L, c)!!.contains("1:30"))
    }

    @Test
    fun `a minimum of zero means no minimum`() {
        assertNotNull(SeekLogic.computeTarget(30_000L, cfg(minDurationSec = 0)))
        assertNull(SeekLogic.skipReason(30_000L, cfg(minDurationSec = 0)))
    }

    @Test
    fun `the cap pulls a late target back`() {
        val target = SeekLogic.computeTarget(120_000L, cfg(mode = JumpMode.ABSOLUTE, maxTargetPercent = 30))
        assertEquals(36_000L, target)
    }

    @Test
    fun `the cap also applies to random mode`() {
        val c = cfg(mode = JumpMode.RANDOM, randomMin = 50, randomMax = 90, maxTargetPercent = 25)
        repeat(50) {
            val target = SeekLogic.computeTarget(200_000L, c)!!
            assertTrue("$target past the 25% cap", target <= 50_000L)
        }
    }

    @Test
    fun `no target ever reaches the very end of the track`() {
        val target = SeekLogic.computeTarget(180_000L, cfg(mode = JumpMode.ABSOLUTE, absoluteSeconds = 179))
        assertEquals(178_000L, target)
        val uncapped = SeekLogic.computeTarget(180_000L, cfg(relativePercent = 99, maxTargetPercent = 0))
        assertEquals(178_000L, uncapped)
    }

    // ---- position extrapolation & natural end ----

    @Test
    fun `estimatePositionMs extrapolates elapsed time while playing`() {
        val est = SeekLogic.estimatePositionMs(
            positionMs = 30_000L,
            playbackSpeed = 1.0f,
            lastUpdateElapsedMs = 1_000L,
            nowElapsedMs = 151_000L,
            isPlaying = true,
            durationMs = 180_000L,
        )
        assertEquals(180_000L, est)
        assertTrue(SeekLogic.isAutoNext(est, 180_000L))
    }

    @Test
    fun `estimatePositionMs does not advance when paused`() {
        val est = SeekLogic.estimatePositionMs(
            positionMs = 30_000L,
            playbackSpeed = 1.0f,
            lastUpdateElapsedMs = 1_000L,
            nowElapsedMs = 151_000L,
            isPlaying = false,
            durationMs = 180_000L,
        )
        assertEquals(30_000L, est)
        assertFalse(SeekLogic.isAutoNext(est, 180_000L))
    }

    @Test
    fun `estimatePositionMs respects playback speed and clamps to duration`() {
        val fast = SeekLogic.estimatePositionMs(
            positionMs = 10_000L,
            playbackSpeed = 1.5f,
            lastUpdateElapsedMs = 1000L,
            nowElapsedMs = 21_000L,
            isPlaying = true,
            durationMs = 180_000L,
        )
        assertEquals(40_000L, fast)

        val clamped = SeekLogic.estimatePositionMs(
            positionMs = 170_000L,
            playbackSpeed = 1.0f,
            lastUpdateElapsedMs = 1000L,
            nowElapsedMs = 60_000L,
            isPlaying = true,
            durationMs = 180_000L,
        )
        assertEquals(180_000L, clamped)
    }

    @Test
    fun `a track that ended on its own counts as an auto-next`() {
        assertTrue(SeekLogic.isAutoNext(179_000L, 180_000L))
        assertTrue(SeekLogic.isAutoNext(177_000L, 180_000L))
        assertFalse(SeekLogic.isAutoNext(176_000L, 180_000L))
        assertFalse(SeekLogic.isAutoNext(0L, 0L))
    }

    @Test
    fun `JumpMode cycles time to percent to random and back`() {
        assertEquals(JumpMode.RELATIVE, JumpMode.ABSOLUTE.next())
        assertEquals(JumpMode.RANDOM, JumpMode.RELATIVE.next())
        assertEquals(JumpMode.ABSOLUTE, JumpMode.RANDOM.next())
        assertEquals(JumpMode.RELATIVE, JumpMode.fromKey("unknown"))
    }

    // ---- labels ----

    @Test
    fun `mode labels read like the setting they describe`() {
        assertEquals("1:00", SeekLogic.modeLabel(cfg(mode = JumpMode.ABSOLUTE, absoluteSeconds = 60)))
        assertEquals("20%", SeekLogic.modeLabel(cfg(relativePercent = 20)))
        assertEquals("random 15–60%", SeekLogic.modeLabel(cfg(mode = JumpMode.RANDOM)))
        assertEquals("15–60%", SeekLogic.compactModeLabel(cfg(mode = JumpMode.RANDOM, randomMin = 60, randomMax = 15)))
    }

    @Test
    fun `guardrail labels only mention guardrails that are on`() {
        assertEquals("", SeekLogic.guardrailLabel(cfg()))
        assertEquals(">1:30", SeekLogic.guardrailLabel(cfg(minDurationSec = 90)))
        assertEquals("≤80%", SeekLogic.guardrailLabel(cfg(maxTargetPercent = 80)))
        assertEquals(">1:30 · ≤80%", SeekLogic.guardrailLabel(cfg(minDurationSec = 90, maxTargetPercent = 80)))
        assertEquals("", SeekLogic.guardrailLabel(cfg(maxTargetPercent = 100)))
    }
}
