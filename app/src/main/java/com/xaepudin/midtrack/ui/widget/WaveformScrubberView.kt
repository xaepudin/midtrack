package com.xaepudin.midtrack.ui.widget

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.MaterialColors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive audio waveform scrubber inspired by Midtrack's brand icon:
 *  - Single-needle mode (Time / Percent): dimmed skipped-intro bars to the left,
 *    glowing active-track bars to the right, and a draggable amber playhead needle.
 *  - Dual-needle range mode (Random): two draggable amber handles framing a
 *    translucent shaded landing zone.
 */
class WaveformScrubberView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    enum class ScrubberMode { SINGLE, RANGE }

    var onSingleChanged: ((value: Int, fromUser: Boolean) -> Unit)? = null
    var onRangeChanged: ((minValue: Int, maxValue: Int, fromUser: Boolean) -> Unit)? = null

    private var mode: ScrubberMode = ScrubberMode.SINGLE
    private var minBound: Int = 1
    private var maxBound: Int = 99
    private var stepSize: Int = 1
    private var minRangeGap: Int = 5

    // Animated visual fractions in [0f, 1f]
    private var singleFraction: Float = 0.2f
    private var rangeMinFraction: Float = 0.15f
    private var rangeMaxFraction: Float = 0.60f

    private var currentSingle: Int = 20
    private var currentRangeMin: Int = 15
    private var currentRangeMax: Int = 60

    private var activeThumb: Int = THUMB_NONE
    private var animator: ValueAnimator? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val trackPaddingH = dp(18f)
    private val needleWidth = dp(2.5f)
    private val needleGlowWidth = dp(11f)
    private val thumbRadius = dp(9.5f)
    private val thumbActiveRadius = dp(11.5f)
    private val barCorner = dp(3f)

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val zonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val needleGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = needleGlowWidth
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = needleWidth
    }
    private val thumbFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val thumbRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
    }

    private val barRect = RectF()
    private val zoneRect = RectF()

    private var colorPrimary: Int = 0
    private var colorTertiary: Int = 0
    private var colorDimBar: Int = 0
    private var colorSurface: Int = 0
    private var colorZoneFill: Int = 0
    private var colorNeedleGlow: Int = 0

    init {
        isFocusable = true
        isClickable = true
        refreshColors()
    }

    private fun refreshColors() {
        colorPrimary = MaterialColors.getColor(
            this,
            androidx.appcompat.R.attr.colorPrimary,
            0xFF6CE5D8.toInt(),
        )
        colorTertiary = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorTertiary,
            0xFFFBA652.toInt(),
        )
        val onSurfaceVariant = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            0xFF8FA0B0.toInt(),
        )
        colorSurface = MaterialColors.getColor(
            this,
            com.google.android.material.R.attr.colorSurfaceContainer,
            0xFF16212C.toInt(),
        )
        colorDimBar = ColorUtils.setAlphaComponent(onSurfaceVariant, 62)
        colorZoneFill = ColorUtils.setAlphaComponent(colorTertiary, 34)
        colorNeedleGlow = ColorUtils.setAlphaComponent(colorTertiary, 48)
    }

    fun configureSingle(
        minValue: Int,
        maxValue: Int,
        step: Int = 1,
        value: Int,
        animate: Boolean = false,
    ) {
        val modeChanged = mode != ScrubberMode.SINGLE
        mode = ScrubberMode.SINGLE
        minBound = minValue
        maxBound = max(minValue + 1, maxValue)
        stepSize = max(1, step)
        val clamped = value.coerceIn(minBound, maxBound)
        currentSingle = clamped
        val targetFraction = valueToFraction(clamped)
        if (animate && !modeChanged && isLaidOut) {
            animateSingleTo(targetFraction)
        } else {
            animator?.cancel()
            singleFraction = targetFraction
            invalidate()
        }
    }

    fun configureRange(
        minValue: Int = 1,
        maxValue: Int = 99,
        low: Int,
        high: Int,
        animate: Boolean = false,
    ) {
        val modeChanged = mode != ScrubberMode.RANGE
        mode = ScrubberMode.RANGE
        minBound = minValue
        maxBound = max(minValue + minRangeGap, maxValue)
        stepSize = 1
        val lo = min(low, high).coerceIn(minBound, maxBound - 1)
        val hi = max(low, high).coerceIn(lo + 1, maxBound)
        currentRangeMin = lo
        currentRangeMax = hi
        val targetLo = valueToFraction(lo)
        val targetHi = valueToFraction(hi)
        if (animate && !modeChanged && isLaidOut) {
            animateRangeTo(targetLo, targetHi)
        } else {
            animator?.cancel()
            rangeMinFraction = targetLo
            rangeMaxFraction = targetHi
            invalidate()
        }
    }

    private fun animateSingleTo(target: Float) {
        animator?.cancel()
        val start = singleFraction
        animator = ValueAnimator.ofFloat(start, target).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                singleFraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateRangeTo(targetLo: Float, targetHi: Float) {
        animator?.cancel()
        val startLo = rangeMinFraction
        val startHi = rangeMaxFraction
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val p = it.animatedValue as Float
                rangeMinFraction = startLo + (targetLo - startLo) * p
                rangeMaxFraction = startHi + (targetHi - startHi) * p
                invalidate()
            }
            start()
        }
    }

    private fun valueToFraction(v: Int): Float {
        val span = (maxBound - minBound).coerceAtLeast(1)
        return ((v - minBound).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    private fun fractionToSteppedValue(f: Float): Int {
        val raw = minBound + f.coerceIn(0f, 1f) * (maxBound - minBound)
        val stepped = ((raw - minBound) / stepSize).roundToInt() * stepSize + minBound
        return stepped.coerceIn(minBound, maxBound)
    }

    private fun trackLeft(): Float = paddingLeft + trackPaddingH
    private fun trackRight(): Float = (width - paddingRight - trackPaddingH).coerceAtLeast(trackLeft() + 1f)
    private fun fractionToX(f: Float): Float = trackLeft() + f.coerceIn(0f, 1f) * (trackRight() - trackLeft())
    private fun xToFraction(x: Float): Float = ((x - trackLeft()) / (trackRight() - trackLeft())).coerceIn(0f, 1f)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredH = dp(84f).roundToInt() + paddingTop + paddingBottom
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = resolveSize(desiredH, heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = trackLeft()
        val right = trackRight()
        val trackW = right - left
        if (trackW <= 0f) return

        val topPad = paddingTop + dp(12f)
        val bottomPad = height - paddingBottom - dp(12f)
        val waveH = (bottomPad - topPad).coerceAtLeast(dp(24f))
        val centerY = topPad + waveH / 2f

        // Shaded random landing zone behind waveform bars
        if (mode == ScrubberMode.RANGE) {
            val xLo = fractionToX(rangeMinFraction)
            val xHi = fractionToX(rangeMaxFraction)
            zoneRect.set(xLo, topPad - dp(4f), xHi, bottomPad + dp(4f))
            zonePaint.color = colorZoneFill
            canvas.drawRoundRect(zoneRect, dp(10f), dp(10f), zonePaint)
        }

        // Draw 44 stylized symmetric audio waveform bars
        val barCount = WAVEFORM_AMPLITUDES.size
        val slotW = trackW / barCount
        val barW = (slotW * 0.56f).coerceIn(dp(2.5f), dp(5.5f))

        for (i in 0 until barCount) {
            val barCenterF = (i + 0.5f) / barCount
            val cx = left + barCenterF * trackW
            val amp = WAVEFORM_AMPLITUDES[i]
            val halfH = (waveH * 0.48f * amp).coerceAtLeast(dp(3.5f))

            val isActive = when (mode) {
                ScrubberMode.SINGLE -> barCenterF >= singleFraction
                ScrubberMode.RANGE -> barCenterF in rangeMinFraction..rangeMaxFraction
            }
            barPaint.color = if (isActive) colorPrimary else colorDimBar
            barRect.set(cx - barW / 2f, centerY - halfH, cx + barW / 2f, centerY + halfH)
            canvas.drawRoundRect(barRect, barCorner, barCorner, barPaint)
        }

        // Draw playhead needle(s)
        needleGlowPaint.color = colorNeedleGlow
        needlePaint.color = colorTertiary
        thumbFillPaint.color = colorTertiary
        thumbRingPaint.color = colorSurface

        val needleTop = topPad - dp(6f)
        val needleBottom = bottomPad + dp(6f)

        if (mode == ScrubberMode.SINGLE) {
            val nx = fractionToX(singleFraction)
            drawNeedle(canvas, nx, needleTop, needleBottom, centerY, activeThumb == THUMB_SINGLE)
        } else {
            val xLo = fractionToX(rangeMinFraction)
            val xHi = fractionToX(rangeMaxFraction)
            drawNeedle(canvas, xLo, needleTop, needleBottom, centerY, activeThumb == THUMB_MIN)
            drawNeedle(canvas, xHi, needleTop, needleBottom, centerY, activeThumb == THUMB_MAX)
        }
    }

    private fun drawNeedle(
        canvas: Canvas,
        x: Float,
        top: Float,
        bottom: Float,
        centerY: Float,
        dragging: Boolean,
    ) {
        canvas.drawLine(x, top, x, bottom, needleGlowPaint)
        canvas.drawLine(x, top, x, bottom, needlePaint)
        val r = if (dragging) thumbActiveRadius else thumbRadius
        canvas.drawCircle(x, centerY, r, thumbFillPaint)
        canvas.drawCircle(x, centerY, r, thumbRingPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                animator?.cancel()
                parent?.requestDisallowInterceptTouchEvent(true)
                activeThumb = pickThumb(event.x)
                handleDrag(event.x)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (activeThumb != THUMB_NONE) {
                    handleDrag(event.x)
                    return true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (activeThumb != THUMB_NONE) {
                    handleDrag(event.x)
                    activeThumb = THUMB_NONE
                    invalidate()
                    performClick()
                }
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activeThumb = THUMB_NONE
                invalidate()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    private fun pickThumb(x: Float): Int {
        if (mode == ScrubberMode.SINGLE) return THUMB_SINGLE
        val xLo = fractionToX(rangeMinFraction)
        val xHi = fractionToX(rangeMaxFraction)
        val dLo = abs(x - xLo)
        val dHi = abs(x - xHi)
        return when {
            abs(dLo - dHi) < dp(6f) -> if (x >= (xLo + xHi) / 2f) THUMB_MAX else THUMB_MIN
            dLo < dHi -> THUMB_MIN
            else -> THUMB_MAX
        }
    }

    private fun handleDrag(x: Float) {
        val f = xToFraction(x)
        if (mode == ScrubberMode.SINGLE) {
            singleFraction = f
            val stepped = fractionToSteppedValue(f)
            if (stepped != currentSingle) {
                currentSingle = stepped
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSingleChanged?.invoke(stepped, true)
            }
            invalidate()
        } else {
            val rawVal = fractionToSteppedValue(f)
            if (activeThumb == THUMB_MIN) {
                val maxAllowed = (currentRangeMax - minRangeGap).coerceAtLeast(minBound)
                val nextMin = rawVal.coerceIn(minBound, maxAllowed)
                rangeMinFraction = valueToFraction(nextMin)
                if (nextMin != currentRangeMin) {
                    currentRangeMin = nextMin
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onRangeChanged?.invoke(currentRangeMin, currentRangeMax, true)
                }
            } else if (activeThumb == THUMB_MAX) {
                val minAllowed = (currentRangeMin + minRangeGap).coerceAtMost(maxBound)
                val nextMax = rawVal.coerceIn(minAllowed, maxBound)
                rangeMaxFraction = valueToFraction(nextMax)
                if (nextMax != currentRangeMax) {
                    currentRangeMax = nextMax
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onRangeChanged?.invoke(currentRangeMin, currentRangeMax, true)
                }
            }
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }

    companion object {
        private const val THUMB_NONE = 0
        private const val THUMB_SINGLE = 1
        private const val THUMB_MIN = 2
        private const val THUMB_MAX = 3

        /** Organic 44-bar song amplitude envelope: gentle intro, rising build, energetic chorus, outro taper. */
        private val WAVEFORM_AMPLITUDES = floatArrayOf(
            0.18f, 0.24f, 0.30f, 0.22f, 0.34f, 0.42f, 0.31f, 0.48f,
            0.55f, 0.44f, 0.62f, 0.74f, 0.66f, 0.85f, 0.96f, 0.80f,
            0.92f, 0.72f, 0.58f, 0.68f, 0.52f, 0.46f, 0.60f, 0.76f,
            0.88f, 0.98f, 0.84f, 0.94f, 0.78f, 0.64f, 0.82f, 0.90f,
            0.70f, 0.58f, 0.66f, 0.50f, 0.42f, 0.48f, 0.36f, 0.30f,
            0.26f, 0.22f, 0.18f, 0.14f,
        )
    }
}
