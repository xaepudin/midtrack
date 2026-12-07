package com.xaepudin.midtrack

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.color.DynamicColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xaepudin.midtrack.databinding.ActivitySetupBinding
import com.xaepudin.midtrack.system.DeviceSettings
import com.xaepudin.midtrack.system.Permissions
import com.xaepudin.midtrack.system.ServiceController

/**
 * Guided first-run checklist explaining notification access, notifications,
 * background reliability, and offering a live test jump. Reopenable anytime
 * from the Settings tab.
 */
class SetupActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySetupBinding
    private val settings by lazy { MidtrackApp.from(this).settings }
    private val handler = Handler(Looper.getMainLooper())

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        render()
        if (!granted && !Permissions.notificationsEnabled(this)) {
            Toast.makeText(this, R.string.banner_notif_body, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (settings.current.dynamicColors) {
            DynamicColors.applyToActivityIfAvailable(this)
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        binding = ActivitySetupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.setupRoot) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(),
            )
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.btnAccessSetup.setOnClickListener {
            if (Permissions.hasNotificationAccess(this)) {
                startActivity(Permissions.notificationAccessIntent())
            } else {
                Permissions.showNotificationAccessDisclosure(this)
            }
        }
        binding.btnNotificationsSetup.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33 &&
                Permissions.needsRuntimeNotificationRequest(this, settings.current.notificationsRequested)
            ) {
                settings.setNotificationsRequested(true)
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                startActivity(Permissions.appNotificationSettingsIntent(this))
            }
        }
        binding.btnBatterySetup.setOnClickListener { DeviceSettings.openBatterySettings(this) }
        binding.btnTest.setOnClickListener { testJump() }
        binding.btnDone.setOnClickListener { confirmDone() }
        binding.btnSkip.setOnClickListener { finishSetup() }

        render()
    }

    override fun onResume() {
        super.onResume()
        ServiceController.startServiceIfReady(this)
        render()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun render() {
        val access = Permissions.hasNotificationAccess(this)
        setRowStatus(
            binding.accessIcon,
            binding.accessStatus,
            ok = access,
            okText = R.string.perm_access_ok,
            badText = R.string.perm_access_needed,
        )
        binding.btnAccessSetup.setText(
            if (access) R.string.setup_access_manage else R.string.setup_access_enable,
        )

        val notifications = Permissions.notificationsEnabled(this)
        setRowStatus(
            binding.notificationIcon,
            binding.notificationStatus,
            ok = notifications,
            okText = R.string.perm_notif_ok,
            badText = R.string.perm_notif_needed,
        )
        val needsReq = Permissions.needsRuntimeNotificationRequest(
            this,
            settings.current.notificationsRequested,
        )
        binding.btnNotificationsSetup.setText(
            when {
                notifications -> R.string.setup_notifications_manage
                needsReq -> R.string.setup_notifications_allow
                else -> R.string.setup_notifications_manage
            },
        )

        val battery = DeviceSettings.isIgnoringBatteryOptimizations(this)
        setRowStatus(
            binding.batteryIcon,
            binding.batteryStatus,
            ok = battery,
            okText = R.string.perm_battery_ok,
            badText = R.string.perm_battery_needed,
        )
        binding.btnBatterySetup.setText(R.string.setup_battery_settings)

        binding.btnTest.isEnabled = access
        binding.btnTest.alpha = if (access) 1f else 0.5f
    }

    private fun setRowStatus(
        icon: ImageView,
        text: TextView,
        ok: Boolean,
        okText: Int,
        badText: Int,
    ) {
        icon.setImageResource(if (ok) R.drawable.ic_check else R.drawable.ic_warning)
        val tint = getColor(if (ok) R.color.status_on else R.color.status_warning)
        icon.setColorFilter(tint)
        text.setText(if (ok) okText else badText)
        text.setTextColor(tint)
    }

    private fun testJump() {
        if (!Permissions.hasNotificationAccess(this)) {
            Toast.makeText(this, R.string.setup_test_no_access, Toast.LENGTH_SHORT).show()
            return
        }
        ServiceController.startServiceIfReady(this)
        handler.postDelayed({
            ServiceController.sendJumpNow(this)
            Toast.makeText(this, R.string.setup_test_sent, Toast.LENGTH_SHORT).show()
        }, 500L)
    }

    private fun confirmDone() {
        if (!Permissions.hasNotificationAccess(this)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setup_finish_title)
                .setMessage(R.string.setup_finish_message)
                .setPositiveButton(R.string.setup_finish_anyway) { _, _ -> finishSetup() }
                .setNegativeButton(R.string.setup_stay, null)
                .show()
        } else {
            finishSetup()
        }
    }

    private fun finishSetup() {
        settings.setSetupCompleted(true)
        finish()
    }
}
