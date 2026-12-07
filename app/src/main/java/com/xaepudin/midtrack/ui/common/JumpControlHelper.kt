package com.xaepudin.midtrack.ui.common

import android.content.Context
import android.text.InputType
import android.widget.LinearLayout
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.xaepudin.midtrack.R
import com.xaepudin.midtrack.domain.JumpMode
import com.xaepudin.midtrack.domain.SeekLogic

/**
 * Shared preset chips and exact-number entry dialog used by both
 * [com.xaepudin.midtrack.ui.jump.JumpFragment] and
 * [com.xaepudin.midtrack.ui.apps.AppRuleBottomSheet].
 */
object JumpControlHelper {

    const val TIME_SCRUBBER_MIN_SEC = 5
    const val TIME_SCRUBBER_MAX_SEC = 180
    const val TIME_SCRUBBER_STEP_SEC = 5

    val TIME_PRESETS_SEC = intArrayOf(15, 30, 45, 60, 90)
    val PERCENT_PRESETS = intArrayOf(15, 25, 35, 50)
    val RANDOM_PRESETS = listOf(10 to 30, 15 to 50, 20 to 60, 30 to 70)

    fun buildPresetChips(
        context: Context,
        group: ChipGroup,
        mode: JumpMode,
        onTimeSelected: (Int) -> Unit,
        onPercentSelected: (Int) -> Unit,
        onRandomSelected: (Int, Int) -> Unit,
    ) {
        group.removeAllViews()
        when (mode) {
            JumpMode.ABSOLUTE -> {
                for (sec in TIME_PRESETS_SEC) {
                    group.addView(createChip(context, SeekLogic.formatMs(sec * 1000L)) {
                        onTimeSelected(sec)
                    })
                }
            }
            JumpMode.RELATIVE -> {
                for (pct in PERCENT_PRESETS) {
                    group.addView(createChip(context, "$pct%") {
                        onPercentSelected(pct)
                    })
                }
            }
            JumpMode.RANDOM -> {
                for ((lo, hi) in RANDOM_PRESETS) {
                    group.addView(createChip(context, "$lo–$hi%") {
                        onRandomSelected(lo, hi)
                    })
                }
            }
        }
    }

    private fun createChip(context: Context, label: String, onClick: () -> Unit): Chip {
        return Chip(context, null, com.google.android.material.R.attr.chipStyle).apply {
            text = label
            isCheckable = false
            setEnsureMinTouchTargetSize(false)
            setOnClickListener { onClick() }
        }
    }

    fun showExactValueDialog(
        context: Context,
        mode: JumpMode,
        absoluteSeconds: Int,
        relativePercent: Int,
        randomMin: Int,
        randomMax: Int,
        onApplyTime: (Int) -> Unit,
        onApplyPercent: (Int) -> Unit,
        onApplyRandom: (Int, Int) -> Unit,
    ) {
        val padH = (20 * context.resources.displayMetrics.density).toInt()
        val padTop = (12 * context.resources.displayMetrics.density).toInt()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(padH, padTop, padH, 0)
        }

        when (mode) {
            JumpMode.ABSOLUTE -> {
                val (wrap, edit) = numericField(
                    context,
                    hint = context.getString(R.string.seconds),
                    suffix = context.getString(R.string.seconds_suffix),
                    initial = absoluteSeconds,
                )
                container.addView(wrap, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.exact_time_title)
                    .setView(container)
                    .setPositiveButton(R.string.exact_apply) { _, _ ->
                        val v = edit.text?.toString()?.toIntOrNull() ?: return@setPositiveButton
                        onApplyTime(v.coerceIn(0, 7200))
                    }
                    .setNegativeButton(R.string.exact_cancel, null)
                    .show()
            }
            JumpMode.RELATIVE -> {
                val (wrap, edit) = numericField(
                    context,
                    hint = context.getString(R.string.percent),
                    suffix = context.getString(R.string.percent_suffix),
                    initial = relativePercent,
                )
                container.addView(wrap, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.exact_percent_title)
                    .setView(container)
                    .setPositiveButton(R.string.exact_apply) { _, _ ->
                        val v = edit.text?.toString()?.toIntOrNull() ?: return@setPositiveButton
                        onApplyPercent(v.coerceIn(1, 99))
                    }
                    .setNegativeButton(R.string.exact_cancel, null)
                    .show()
            }
            JumpMode.RANDOM -> {
                val (minWrap, minEdit) = numericField(
                    context,
                    hint = context.getString(R.string.min_percent),
                    suffix = context.getString(R.string.percent_suffix),
                    initial = randomMin,
                )
                val (maxWrap, maxEdit) = numericField(
                    context,
                    hint = context.getString(R.string.max_percent),
                    suffix = context.getString(R.string.percent_suffix),
                    initial = randomMax,
                )
                val gap = (12 * context.resources.displayMetrics.density).toInt()
                container.addView(
                    minWrap,
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = gap / 2
                    },
                )
                container.addView(
                    maxWrap,
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = gap / 2
                    },
                )
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.exact_random_title)
                    .setView(container)
                    .setPositiveButton(R.string.exact_apply) { _, _ ->
                        val lo = minEdit.text?.toString()?.toIntOrNull() ?: randomMin
                        val hi = maxEdit.text?.toString()?.toIntOrNull() ?: randomMax
                        onApplyRandom(lo.coerceIn(1, 98), hi.coerceIn(2, 99))
                    }
                    .setNegativeButton(R.string.exact_cancel, null)
                    .show()
            }
        }
    }

    private fun numericField(
        context: Context,
        hint: String,
        suffix: String,
        initial: Int,
    ): Pair<TextInputLayout, TextInputEditText> {
        val layout = TextInputLayout(
            context,
            null,
            com.google.android.material.R.attr.textInputOutlinedStyle,
        ).apply {
            this.hint = hint
            this.suffixText = suffix
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        }
        val edit = TextInputEditText(layout.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSelectAllOnFocus(true)
            setText(context.getString(R.string.number_value, initial))
        }
        layout.addView(edit)
        return layout to edit
    }
}
