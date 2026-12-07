package com.xaepudin.midtrack.ui.apps

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.xaepudin.midtrack.MidtrackApp
import com.xaepudin.midtrack.R
import com.xaepudin.midtrack.databinding.SheetAppRuleBinding
import com.xaepudin.midtrack.domain.JumpMode
import com.xaepudin.midtrack.domain.SeekLogic
import com.xaepudin.midtrack.ui.common.JumpControlHelper
import kotlin.math.max
import kotlin.math.min

/**
 * Modal bottom sheet for customizing one player's jump rule (Mode, Target via
 * WaveformScrubberView + presets, and Auto-Next toggle). Writes through on every
 * change so the running service picks it up on the next track with no restart.
 */
class AppRuleBottomSheet : BottomSheetDialogFragment() {

    private var _binding: SheetAppRuleBinding? = null
    private val binding get() = _binding!!

    private val app by lazy { MidtrackApp.from(requireContext()) }
    private val settings by lazy { app.settings }

    private lateinit var pkg: String
    private lateinit var appName: String
    private lateinit var draft: SeekLogic.Config

    private var renderedPresetMode: JumpMode? = null
    private var suppressListeners = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = SheetAppRuleBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        pkg = requireArguments().getString(ARG_PKG).orEmpty()
        appName = requireArguments().getString(ARG_LABEL).orEmpty()
        draft = settings.current.configFor(pkg)

        val icon = app.appsRepository.getIcon(pkg)
        if (icon != null) binding.sheetAppIcon.setImageDrawable(icon) else binding.sheetAppIcon.setImageResource(R.drawable.ic_brand)
        binding.sheetAppName.text = appName

        binding.sheetModeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressListeners) return@addOnButtonCheckedListener
            val nextMode = when (checkedId) {
                R.id.rbSheetTime -> JumpMode.ABSOLUTE
                R.id.rbSheetRandom -> JumpMode.RANDOM
                else -> JumpMode.RELATIVE
            }
            if (draft.mode != nextMode) {
                persist(draft.copy(mode = nextMode))
            }
        }

        binding.sheetWaveform.onSingleChanged = { value, fromUser ->
            if (fromUser) {
                when (draft.mode) {
                    JumpMode.ABSOLUTE -> persist(draft.copy(absoluteSeconds = value))
                    JumpMode.RELATIVE -> persist(draft.copy(relativePercent = value))
                    JumpMode.RANDOM -> Unit
                }
            }
        }
        binding.sheetWaveform.onRangeChanged = { lo, hi, fromUser ->
            if (fromUser && draft.mode == JumpMode.RANDOM) {
                persist(draft.copy(randomMin = lo, randomMax = hi))
            }
        }

        binding.sheetValueRow.setOnClickListener {
            JumpControlHelper.showExactValueDialog(
                context = requireContext(),
                mode = draft.mode,
                absoluteSeconds = draft.absoluteSeconds,
                relativePercent = draft.relativePercent,
                randomMin = draft.randomMin,
                randomMax = draft.randomMax,
                onApplyTime = {
                    persist(draft.copy(absoluteSeconds = it), animateScrubber = true)
                },
                onApplyPercent = {
                    persist(draft.copy(relativePercent = it), animateScrubber = true)
                },
                onApplyRandom = { lo, hi ->
                    persist(draft.copy(randomMin = lo, randomMax = hi), animateScrubber = true)
                },
            )
        }

        binding.sheetAutoNext.setOnCheckedChangeListener { _, checked ->
            if (!suppressListeners && draft.seekOnAutoNext != checked) {
                persist(draft.copy(seekOnAutoNext = checked))
            }
        }

        binding.btnSheetReset.setOnClickListener {
            settings.clearAppRule(pkg)
            dismiss()
        }
        binding.btnSheetDone.setOnClickListener { dismiss() }

        render(animateScrubber = false)
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun persist(next: SeekLogic.Config, animateScrubber: Boolean = false) {
        draft = next
        settings.setAppRule(pkg, next)
        render(animateScrubber = animateScrubber)
    }

    private fun render(animateScrubber: Boolean) {
        val ctx = context ?: return
        val hasCustom = settings.current.hasAppRule(pkg)
        binding.sheetRuleStatus.setText(
            if (hasCustom) R.string.sheet_rule_custom else R.string.sheet_rule_default,
        )
        binding.btnSheetReset.visibility = if (hasCustom) View.VISIBLE else View.GONE

        suppressListeners = true
        val modeBtn = when (draft.mode) {
            JumpMode.ABSOLUTE -> R.id.rbSheetTime
            JumpMode.RANDOM -> R.id.rbSheetRandom
            JumpMode.RELATIVE -> R.id.rbSheetPercent
        }
        if (binding.sheetModeGroup.checkedButtonId != modeBtn) {
            binding.sheetModeGroup.check(modeBtn)
        }
        if (binding.sheetAutoNext.isChecked != draft.seekOnAutoNext) {
            binding.sheetAutoNext.isChecked = draft.seekOnAutoNext
        }
        suppressListeners = false

        when (draft.mode) {
            JumpMode.ABSOLUTE -> {
                binding.sheetValueReadout.text = SeekLogic.formatMs(draft.absoluteSeconds * 1000L)
                binding.sheetWaveform.configureSingle(
                    minValue = JumpControlHelper.TIME_SCRUBBER_MIN_SEC,
                    maxValue = JumpControlHelper.TIME_SCRUBBER_MAX_SEC,
                    step = JumpControlHelper.TIME_SCRUBBER_STEP_SEC,
                    value = draft.absoluteSeconds,
                    animate = animateScrubber,
                )
            }
            JumpMode.RELATIVE -> {
                binding.sheetValueReadout.text = getString(R.string.percent_value, draft.relativePercent)
                binding.sheetWaveform.configureSingle(
                    minValue = 1,
                    maxValue = 99,
                    step = 1,
                    value = draft.relativePercent,
                    animate = animateScrubber,
                )
            }
            JumpMode.RANDOM -> {
                val lo = min(draft.randomMin, draft.randomMax)
                val hi = max(draft.randomMin, draft.randomMax)
                binding.sheetValueReadout.text = getString(R.string.range_percent_value, lo, hi)
                binding.sheetWaveform.configureRange(
                    minValue = 1,
                    maxValue = 99,
                    low = lo,
                    high = hi,
                    animate = animateScrubber,
                )
            }
        }

        if (renderedPresetMode != draft.mode) {
            renderedPresetMode = draft.mode
            JumpControlHelper.buildPresetChips(
                context = ctx,
                group = binding.sheetPresets,
                mode = draft.mode,
                onTimeSelected = { sec ->
                    persist(draft.copy(absoluteSeconds = sec), animateScrubber = true)
                },
                onPercentSelected = { pct ->
                    persist(draft.copy(relativePercent = pct), animateScrubber = true)
                },
                onRandomSelected = { lo, hi ->
                    persist(draft.copy(randomMin = lo, randomMax = hi), animateScrubber = true)
                },
            )
        }
    }

    companion object {
        const val TAG = "AppRuleBottomSheet"
        private const val ARG_PKG = "pkg"
        private const val ARG_LABEL = "label"

        fun newInstance(pkg: String, label: String): AppRuleBottomSheet =
            AppRuleBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_PKG, pkg)
                    putString(ARG_LABEL, label)
                }
            }
    }
}
