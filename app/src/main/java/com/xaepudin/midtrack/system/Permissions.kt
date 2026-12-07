package com.xaepudin.midtrack.system

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xaepudin.midtrack.R

/**
 * Notification-access and runtime notification permission checks, plus the
 * prominent Play-compliant disclosure shown before opening Notification Access.
 */
object Permissions {

    fun hasNotificationAccess(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(
            ctx.contentResolver,
            "enabled_notification_listeners",
        ) ?: return false
        return flat.split(":").any { it.startsWith("${ctx.packageName}/") }
    }

    fun notificationAccessIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    /** App-level notifications, including the runtime permission on Android 13+. */
    fun notificationsEnabled(ctx: Context): Boolean =
        NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    fun needsRuntimeNotificationRequest(ctx: Context, alreadyRequested: Boolean): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED &&
            !alreadyRequested

    fun appNotificationSettingsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)

    /**
     * Prominent disclosure before opening the system Notification Access screen.
     * Clearly states Midtrack inspects only the active media session and never
     * reads notification contents.
     */
    fun showNotificationAccessDisclosure(ctx: Context) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.notification_access_title)
            .setMessage(R.string.notification_access_message)
            .setPositiveButton(R.string.notification_access_continue) { _, _ ->
                try {
                    ctx.startActivity(notificationAccessIntent())
                } catch (_: Exception) {
                    // heavily modified builds may not expose the screen
                }
            }
            .setNegativeButton(R.string.notification_access_cancel, null)
            .show()
    }
}
