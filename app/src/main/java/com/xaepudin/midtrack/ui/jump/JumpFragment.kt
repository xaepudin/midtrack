package com.xaepudin.midtrack.ui.jump

import android.Manifest
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.color.MaterialColors
import com.xaepudin.midtrack.MainActivity
import com.xaepudin.midtrack.MidtrackApp
import com.xaepudin.midtrack.R
import com.xaepudin.midtrack.data.AppSettings
import com.xaepudin.midtrack.data.LiveSession
import com.xaepudin.midtrack.databinding.FragmentJumpBinding
import com.xaepudin.midtrack.domain.JumpMode
import com.xaepudin.midtrack.domain.ScopeMode
import com.xaepudin.midtrack.domain.SeekLogic
import com.xaepudin.midtrack.system.DeviceSettings
import com.xaepudin.midtrack.system.Permissions
import com.xaepudin.midtrack.system.ServiceController
import com.xaepudin.midtrack.ui.common.JumpControlHelper
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * Primary studio control surface:
 *  - Compact branded header with live status pill & Activity Log trigger
 *  - Conditional non-intrusive attention banner (only when access/battery/notif needs action)
 *  - Unified Auto-Jump switch + Live Now Playing strip (with Jump now & 0:00 restart)
 *  - Hero interactive WaveformScrubberView + quick preset chips + tap-for-exact-value
 */
class JumpFragment : Fragment() {

    private var _binding: FragmentJumpBinding? = null
    private val binding get() = _binding!!

    private val app by lazy { MidtrackApp.from(requireContext()) }
    private val settings by lazy { app.settings }
    private val sessionStore by lazy { app.sessionStore }

    private var renderedPresetMode: JumpMode? = null
    private var suppressModeListener = false

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        renderBanner(settings.current)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentJumpBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnActivityLog.setOnClickListener { openActivityLog() }
        binding.lastJumpRow.setOnClickListener { openActivityLog() }

        binding.switchEnabled.setOnCheckedChangeListener { _, checked ->
            if (settings.current.enabled != checked) {
                settings.setEnabled(checked)
                if (checked) ServiceController.startServiceIfReady(requireContext())
            }
        }

        binding.btnJumpNow.setOnClickListener {
            ServiceController.startServiceIfReady(requireContext())
            ServiceController.sendJumpNow(requireContext())
        }
        binding.btnRestartTrack.setOnClickListener {
            ServiceController.sendRestartTrack(requireContext())
        }

        binding.modeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressModeListener) return@addOnButtonCheckedListener
            val mode = when (checkedId) {
                R.id.rbTime -> JumpMode.ABSOLUTE
                R.id.rbRandom -> JumpMode.RANDOM
                else -> JumpMode.RELATIVE
            }
            if (settings.current.mode != mode) {
                settings.setMode(mode)
            }
        }

        binding.waveformScrubber.onSingleChanged = { value, fromUser ->
            if (fromUser) {
                when (settings.current.mode) {
                    JumpMode.ABSOLUTE -> settings.setAbsoluteSeconds(value)
                    JumpMode.RELATIVE -> settings.setRelativePercent(value)
                    JumpMode.RANDOM -> Unit
                }
            }
        }
        binding.waveformScrubber.onRangeChanged = { lo, hi, fromUser ->
            if (fromUser && settings.current.mode == JumpMode.RANDOM) {
                settings.setRandomRange(lo, hi)
            }
        }

        binding.valueReadoutRow.setOnClickListener {
            val s = settings.current
            JumpControlHelper.showExactValueDialog(
                context = requireContext(),
                mode = s.mode,
                absoluteSeconds = s.absoluteSeconds,
                relativePercent = s.relativePercent,
                randomMin = s.randomMin,
                randomMax = s.randomMax,
                onApplyTime = {
                    settings.setAbsoluteSeconds(it)
                    binding.waveformScrubber.configureSingle(
                        JumpControlHelper.TIME_SCRUBBER_MIN_SEC,
                        JumpControlHelper.TIME_SCRUBBER_MAX_SEC,
                        JumpControlHelper.TIME_SCRUBBER_STEP_SEC,
                        it,
                        animate = true,
                    )
                },
                onApplyPercent = {
                    settings.setRelativePercent(it)
                    binding.waveformScrubber.configureSingle(1, 99, 1, it, animate = true)
                },
                onApplyRandom = { lo, hi ->
                    settings.setRandomRange(lo, hi)
                    binding.waveformScrubber.configureRange(1, 99, lo, hi, animate = true)
                },
            )
        }

        binding.guardrailsPill.setOnClickListener {
            (activity as? MainActivity)?.navigateToTab(R.id.nav_settings)
        }
        binding.autoJumpSubtitle.setOnClickListener {
            (activity as? MainActivity)?.navigateToTab(R.id.nav_apps)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(settings.state, sessionStore.liveSession) { s, session -> s to session }
                    .collect { (s, session) ->
                        render(s, session)
                    }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        render(settings.current, sessionStore.currentSession)
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun render(s: AppSettings, session: LiveSession?) {
        val ctx = context ?: return
        val hasAccess = Permissions.hasNotificationAccess(ctx)

        // 1. Top status pill
        val statusColor: Int
        val statusBg: Int
        val statusLabel: Int
        when {
            !hasAccess -> {
                statusColor = ctx.getColor(R.color.status_warning)
                statusBg = ctx.getColor(R.color.status_warning_container)
                statusLabel = R.string.status_pill_setup
            }
            !s.enabled -> {
                statusColor = ctx.getColor(R.color.status_off)
                statusBg = MaterialColors.getColor(
                    binding.statusPillCard,
                    com.google.android.material.R.attr.colorSurfaceContainerHigh,
                )
                statusLabel = R.string.status_pill_paused
            }
            else -> {
                statusColor = ctx.getColor(R.color.status_on)
                statusBg = ctx.getColor(R.color.status_on_container)
                statusLabel = R.string.status_pill_active
            }
        }
        binding.statusPillCard.setCardBackgroundColor(statusBg)
        binding.statusPillText.setText(statusLabel)
        binding.statusPillText.setTextColor(statusColor)
        binding.statusPillDot.backgroundTintList = ColorStateList.valueOf(statusColor)

        // 2. Attention banner
        renderBanner(s)

        // 3. Master switch & live summary
        if (binding.switchEnabled.isChecked != s.enabled) {
            binding.switchEnabled.isChecked = s.enabled
        }
        binding.autoJumpSubtitle.text = when {
            !hasAccess -> getString(R.string.auto_jump_no_access)
            !s.enabled -> getString(R.string.auto_jump_paused)
            s.scopeMode == ScopeMode.SELECTED -> when (val n = s.selectedApps.size) {
                0 -> getString(R.string.auto_jump_selected_none)
                1 -> getString(R.string.auto_jump_selected_one)
                else -> getString(R.string.auto_jump_selected_many, n)
            }
            s.scopeMode == ScopeMode.EXCLUDED -> when (val n = s.excludedApps.size) {
                0 -> getString(R.string.auto_jump_all)
                1 -> getString(R.string.auto_jump_excluded_one)
                else -> getString(R.string.auto_jump_excluded_many, n)
            }
            else -> getString(R.string.auto_jump_all)
        }

        // 4. Live Now Playing vs Idle Last Jump
        if (session != null && hasAccess) {
            binding.nowPlayingGroup.visibility = View.VISIBLE
            binding.lastJumpRow.visibility = View.GONE
            val icon = app.appsRepository.getIcon(session.pkg)
            if (icon != null) {
                binding.nowPlayingIcon.setImageDrawable(icon)
            } else {
                binding.nowPlayingIcon.setImageResource(R.drawable.ic_brand)
            }
            binding.nowPlayingTitle.text = session.title
            val metaParts = ArrayList<String>(3)
            session.artist?.let { metaParts += it }
            metaParts += session.appLabel
            if (!session.isPlaying) metaParts += getString(R.string.now_playing_paused_tag)
            binding.nowPlayingMeta.text = metaParts.joinToString(" · ")

            if (s.hasAppRule(session.pkg)) {
                val customLabel = SeekLogic.compactModeLabel(s.configFor(session.pkg))
                binding.nowPlayingRuleBadge.text = getString(R.string.now_playing_custom_badge, customLabel)
                binding.nowPlayingRuleBadge.visibility = View.VISIBLE
            } else {
                binding.nowPlayingRuleBadge.visibility = View.GONE
            }
            binding.btnJumpNow.isEnabled = s.enabled
            binding.btnJumpNow.alpha = if (s.enabled) 1f else 0.5f
        } else {
            binding.nowPlayingGroup.visibility = View.GONE
            binding.lastJumpRow.visibility = View.VISIBLE
            val lastTitle = s.lastJumpTitle
            binding.lastJumpText.text = if (lastTitle != null && s.lastJumpAtMs >= 0L) {
                getString(R.string.last_jump_compact, lastTitle, SeekLogic.formatMs(s.lastJumpAtMs))
            } else {
                getString(R.string.last_jump_idle)
            }
        }

        // 5. Mode segmented buttons
        val targetModeBtn = when (s.mode) {
            JumpMode.ABSOLUTE -> R.id.rbTime
            JumpMode.RANDOM -> R.id.rbRandom
            JumpMode.RELATIVE -> R.id.rbPercent
        }
        if (binding.modeGroup.checkedButtonId != targetModeBtn) {
            suppressModeListener = true
            binding.modeGroup.check(targetModeBtn)
            suppressModeListener = false
        }

        // 6. Hero tabular readout + waveform scrubber
        when (s.mode) {
            JumpMode.ABSOLUTE -> {
                val formatted = SeekLogic.formatMs(s.absoluteSeconds * 1000L)
                binding.valueReadout.text = formatted
                binding.valueCaption.text = getString(R.string.jump_caption_time, formatted)
                binding.waveformScrubber.configureSingle(
                    minValue = JumpControlHelper.TIME_SCRUBBER_MIN_SEC,
                    maxValue = JumpControlHelper.TIME_SCRUBBER_MAX_SEC,
                    step = JumpControlHelper.TIME_SCRUBBER_STEP_SEC,
                    value = s.absoluteSeconds,
                    animate = false,
                )
            }
            JumpMode.RELATIVE -> {
                binding.valueReadout.text = getString(R.string.percent_value, s.relativePercent)
                binding.valueCaption.text = getString(R.string.jump_caption_percent, s.relativePercent)
                binding.waveformScrubber.configureSingle(
                    minValue = 1,
                    maxValue = 99,
                    step = 1,
                    value = s.relativePercent,
                    animate = false,
                )
            }
            JumpMode.RANDOM -> {
                val lo = min(s.randomMin, s.randomMax)
                val hi = max(s.randomMin, s.randomMax)
                binding.valueReadout.text = getString(R.string.range_percent_value, lo, hi)
                binding.valueCaption.text = getString(R.string.jump_caption_random, lo, hi)
                binding.waveformScrubber.configureRange(
                    minValue = 1,
                    maxValue = 99,
                    low = lo,
                    high = hi,
                    animate = false,
                )
            }
        }

        // 7. Quick presets (rebuild only when mode changes)
        if (renderedPresetMode != s.mode) {
            renderedPresetMode = s.mode
            JumpControlHelper.buildPresetChips(
                context = ctx,
                group = binding.presetChips,
                mode = s.mode,
                onTimeSelected = { sec ->
                    settings.setAbsoluteSeconds(sec)
                    binding.waveformScrubber.configureSingle(
                        JumpControlHelper.TIME_SCRUBBER_MIN_SEC,
                        JumpControlHelper.TIME_SCRUBBER_MAX_SEC,
                        JumpControlHelper.TIME_SCRUBBER_STEP_SEC,
                        sec,
                        animate = true,
                    )
                },
                onPercentSelected = { pct ->
                    settings.setRelativePercent(pct)
                    binding.waveformScrubber.configureSingle(1, 99, 1, pct, animate = true)
                },
                onRandomSelected = { lo, hi ->
                    settings.setRandomRange(lo, hi)
                    binding.waveformScrubber.configureRange(1, 99, lo, hi, animate = true)
                },
            )
        }

        // 8. Guardrails badge
        val guardrailText = SeekLogic.guardrailLabel(s.globalConfig())
        if (guardrailText.isNotEmpty()) {
            binding.guardrailsPill.visibility = View.VISIBLE
            binding.guardrailsPillText.text = getString(R.string.guardrails_pill_active, guardrailText)
        } else {
            binding.guardrailsPill.visibility = View.GONE
        }
    }

    private fun renderBanner(s: AppSettings) {
        val ctx = context ?: return
        val hasAccess = Permissions.hasNotificationAccess(ctx)
        val hasNotifs = Permissions.notificationsEnabled(ctx)
        val unrestricted = DeviceSettings.isIgnoringBatteryOptimizations(ctx)

        when {
            !hasAccess -> {
                binding.attentionCard.visibility = View.VISIBLE
                binding.btnAttentionDismiss.visibility = View.GONE
                binding.attentionTitle.setText(R.string.banner_access_title)
                binding.attentionBody.setText(R.string.banner_access_body)
                binding.btnAttentionAction.setText(R.string.banner_access_action)
                binding.btnAttentionAction.setOnClickListener {
                    Permissions.showNotificationAccessDisclosure(ctx)
                }
            }
            !unrestricted && !s.batteryBannerDismissed -> {
                binding.attentionCard.visibility = View.VISIBLE
                binding.btnAttentionDismiss.visibility = View.VISIBLE
                binding.attentionTitle.setText(R.string.banner_battery_title)
                binding.attentionBody.setText(R.string.banner_battery_body)
                binding.btnAttentionAction.setText(R.string.banner_battery_action)
                binding.btnAttentionAction.setOnClickListener {
                    DeviceSettings.openBatterySettings(ctx)
                }
                binding.btnAttentionDismiss.setOnClickListener {
                    settings.setBatteryBannerDismissed(true)
                }
            }
            !hasNotifs -> {
                binding.attentionCard.visibility = View.VISIBLE
                binding.btnAttentionDismiss.visibility = View.GONE
                binding.attentionTitle.setText(R.string.banner_notif_title)
                binding.attentionBody.setText(R.string.banner_notif_body)
                binding.btnAttentionAction.setText(R.string.banner_notif_action)
                binding.btnAttentionAction.setOnClickListener {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        Permissions.needsRuntimeNotificationRequest(ctx, s.notificationsRequested)
                    ) {
                        settings.setNotificationsRequested(true)
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        startActivity(Permissions.appNotificationSettingsIntent(ctx))
                    }
                }
            }
            else -> binding.attentionCard.visibility = View.GONE
        }
    }

    private fun openActivityLog() {
        ActivityLogBottomSheet().show(childFragmentManager, ActivityLogBottomSheet.TAG)
    }
}
