package com.xaepudin.midtrack.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.core.net.toUri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.xaepudin.midtrack.BuildConfig
import com.xaepudin.midtrack.MidtrackApp
import com.xaepudin.midtrack.R
import com.xaepudin.midtrack.SetupActivity
import com.xaepudin.midtrack.data.AppSettings
import com.xaepudin.midtrack.databinding.FragmentSettingsBinding
import com.xaepudin.midtrack.domain.SeekLogic
import com.xaepudin.midtrack.domain.ThemeMode
import com.xaepudin.midtrack.system.DeviceSettings
import com.xaepudin.midtrack.system.Permissions
import com.xaepudin.midtrack.system.ServiceController
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Settings tab:
 *  - Playback safety (guardrails with smooth sliders instead of greyed-out EditTexts)
 *  - Playback behavior (auto-next)
 *  - Appearance (System/Light/Dark + optional Material You on Android 12+)
 *  - Permissions & reliability live checklist
 *  - About & privacy links
 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private val settings by lazy { MidtrackApp.from(requireContext()).settings }
    private var suppressListeners = false

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        renderPermissions()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.switchGuardrails.setOnCheckedChangeListener { _, checked ->
            if (!suppressListeners && settings.current.guardrailsEnabled != checked) {
                settings.setGuardrailsEnabled(checked)
            }
        }

        binding.sliderMinDuration.setLabelFormatter { v ->
            val sec = v.roundToInt()
            if (sec <= 0) getString(R.string.min_length_off) else SeekLogic.formatMs(sec * 1000L)
        }
        binding.sliderMinDuration.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                settings.setMinDurationSec(value.roundToInt())
            }
        }

        binding.sliderMaxTarget.setLabelFormatter { v ->
            val pct = v.roundToInt()
            if (pct >= 100) getString(R.string.max_jump_off) else "$pct%"
        }
        binding.sliderMaxTarget.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val pct = value.roundToInt()
                settings.setMaxTargetPercent(if (pct >= 100) 0 else pct)
            }
        }

        binding.switchAutoNext.setOnCheckedChangeListener { _, checked ->
            if (!suppressListeners && settings.current.seekOnAutoNext != checked) {
                settings.setSeekOnAutoNext(checked)
            }
        }

        binding.themeGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressListeners) return@addOnButtonCheckedListener
            val mode = when (checkedId) {
                R.id.rbThemeLight -> ThemeMode.LIGHT
                R.id.rbThemeDark -> ThemeMode.DARK
                else -> ThemeMode.SYSTEM
            }
            if (settings.current.themeMode != mode) {
                settings.setThemeMode(mode)
                ServiceController.applyThemeMode(mode)
            }
        }

        binding.dynamicColorRow.visibility = if (Build.VERSION.SDK_INT >= 31) View.VISIBLE else View.GONE
        binding.switchDynamicColors.setOnCheckedChangeListener { _, checked ->
            if (!suppressListeners && settings.current.dynamicColors != checked) {
                settings.setDynamicColors(checked)
                activity?.recreate()
            }
        }

        binding.btnPermAccess.setOnClickListener {
            val ctx = requireContext()
            if (Permissions.hasNotificationAccess(ctx)) {
                startActivity(Permissions.notificationAccessIntent())
            } else {
                Permissions.showNotificationAccessDisclosure(ctx)
            }
        }
        binding.btnPermNotif.setOnClickListener {
            val ctx = requireContext()
            if (Build.VERSION.SDK_INT >= 33 &&
                Permissions.needsRuntimeNotificationRequest(ctx, settings.current.notificationsRequested)
            ) {
                settings.setNotificationsRequested(true)
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                startActivity(Permissions.appNotificationSettingsIntent(ctx))
            }
        }
        binding.btnPermBattery.setOnClickListener {
            DeviceSettings.openBatterySettings(requireContext())
        }
        binding.btnOpenSetup.setOnClickListener {
            startActivity(Intent(requireContext(), SetupActivity::class.java))
        }

        binding.footerVersion.text = getString(
            R.string.footer_version,
            getString(R.string.app_name),
            BuildConfig.VERSION_NAME,
        )
        binding.privacyLink.setOnClickListener { openUrl(getString(R.string.privacy_url)) }
        binding.sourceLink.setOnClickListener { openUrl(getString(R.string.source_url)) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settings.state.collect { s ->
                    renderSettings(s)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        renderPermissions()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    private fun renderSettings(s: AppSettings) {
        suppressListeners = true

        if (binding.switchGuardrails.isChecked != s.guardrailsEnabled) {
            binding.switchGuardrails.isChecked = s.guardrailsEnabled
        }
        binding.guardrailsControls.visibility = if (s.guardrailsEnabled) View.VISIBLE else View.GONE

        val snappedMin = ((s.minDurationSec.coerceIn(0, 300) + 7) / 15) * 15
        if (binding.sliderMinDuration.value.roundToInt() != snappedMin) {
            binding.sliderMinDuration.value = snappedMin.toFloat()
        }
        binding.minDurationValue.text = if (s.minDurationSec <= 0) {
            getString(R.string.min_length_off)
        } else {
            SeekLogic.formatMs(s.minDurationSec * 1000L)
        }

        val maxSliderVal = if (s.maxTargetPercent <= 0 || s.maxTargetPercent >= 100) {
            100
        } else {
            ((s.maxTargetPercent.coerceIn(30, 95) + 2) / 5) * 5
        }
        if (binding.sliderMaxTarget.value.roundToInt() != maxSliderVal) {
            binding.sliderMaxTarget.value = maxSliderVal.toFloat()
        }
        binding.maxTargetValue.text = if (s.maxTargetPercent <= 0 || s.maxTargetPercent >= 100) {
            getString(R.string.max_jump_off)
        } else {
            getString(R.string.percent_value, s.maxTargetPercent)
        }

        if (binding.switchAutoNext.isChecked != s.seekOnAutoNext) {
            binding.switchAutoNext.isChecked = s.seekOnAutoNext
        }

        val themeBtn = when (s.themeMode) {
            ThemeMode.LIGHT -> R.id.rbThemeLight
            ThemeMode.DARK -> R.id.rbThemeDark
            ThemeMode.SYSTEM -> R.id.rbThemeSystem
        }
        if (binding.themeGroup.checkedButtonId != themeBtn) {
            binding.themeGroup.check(themeBtn)
        }

        if (binding.switchDynamicColors.isChecked != s.dynamicColors) {
            binding.switchDynamicColors.isChecked = s.dynamicColors
        }

        suppressListeners = false
        renderPermissions()
    }

    private fun renderPermissions() {
        val ctx = context ?: return

        val access = Permissions.hasNotificationAccess(ctx)
        bindPermRow(
            binding.permAccessIcon,
            binding.permAccessStatus,
            binding.btnPermAccess,
            ok = access,
            okText = R.string.perm_access_ok,
            badText = R.string.perm_access_needed,
        )

        val notifs = Permissions.notificationsEnabled(ctx)
        bindPermRow(
            binding.permNotifIcon,
            binding.permNotifStatus,
            binding.btnPermNotif,
            ok = notifs,
            okText = R.string.perm_notif_ok,
            badText = R.string.perm_notif_needed,
        )

        val battery = DeviceSettings.isIgnoringBatteryOptimizations(ctx)
        bindPermRow(
            binding.permBatteryIcon,
            binding.permBatteryStatus,
            binding.btnPermBattery,
            ok = battery,
            okText = R.string.perm_battery_ok,
            badText = R.string.perm_battery_needed,
        )
    }

    private fun bindPermRow(
        icon: ImageView,
        status: TextView,
        button: com.google.android.material.button.MaterialButton,
        ok: Boolean,
        okText: Int,
        badText: Int,
    ) {
        val ctx = requireContext()
        val color = ctx.getColor(if (ok) R.color.status_on else R.color.status_warning)
        icon.setImageResource(if (ok) R.drawable.ic_check else R.drawable.ic_warning)
        icon.setColorFilter(color)
        status.setText(if (ok) okText else badText)
        status.setTextColor(color)
        button.setText(if (ok) R.string.perm_manage else R.string.perm_fix)
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (_: Exception) {
            // no browser installed
        }
    }
}
