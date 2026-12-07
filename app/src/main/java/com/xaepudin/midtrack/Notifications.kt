package com.xaepudin.midtrack

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import com.xaepudin.midtrack.data.AppSettings
import com.xaepudin.midtrack.domain.ScopeMode
import com.xaepudin.midtrack.domain.SeekLogic

/**
 * Single source of truth for the foreground-service notification:
 *
 *   Midtrack
 *   On · 20% · 2 apps            (or "On · 0:15 · YouTube only")
 *   ▶ Blinding Lights            (while a session is attached)
 *   [Turn off]  [Mode: 20%]  [Jump now]
 */
object Notifications {
    const val CHANNEL_ID = "midtrack"
    const val NOTIF_ID = 1

    private const val REQ_OPEN_APP = 1
    private const val REQ_TOGGLE = 10
    private const val REQ_CYCLE_MODE = 11
    private const val REQ_JUMP_NOW = 12

    fun build(ctx: Context): Notification {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                ctx.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = ctx.getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
        )
        val app = MidtrackApp.from(ctx)
        val settings = app.settings.current
        val session = app.sessionStore.currentSession
        val activePkg = session?.pkg
        val cfg = settings.configFor(activePkg)
        val ruleLabel = SeekLogic.modeLabel(cfg)
        val customHere = activePkg != null && settings.hasAppRule(activePkg)

        val notification = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(ctx.getString(R.string.app_name))
            .setContentText(statusText(ctx, settings, ruleLabel, customHere, session?.appLabel))
            .setContentIntent(openApp(ctx))
            .setOngoing(false)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)

        if (Build.VERSION.SDK_INT >= 31) {
            notification.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        if (settings.enabled && session != null) {
            notification.setSubText(ctx.getString(R.string.notification_now_playing, session.title))
        }
        notification.addAction(
            action(
                ctx,
                R.drawable.ic_power,
                ctx.getString(
                    if (settings.enabled) R.string.notification_turn_off else R.string.notification_turn_on
                ),
                MidtrackActionReceiver.ACTION_TOGGLE,
                REQ_TOGGLE,
            )
        )
        notification.addAction(
            action(
                ctx,
                R.drawable.ic_mode,
                ctx.getString(R.string.notification_mode, ruleLabel),
                MidtrackActionReceiver.ACTION_CYCLE_MODE,
                REQ_CYCLE_MODE,
            )
        )
        if (settings.enabled) {
            notification.addAction(
                action(
                    ctx,
                    R.drawable.ic_arrow_forward,
                    ctx.getString(R.string.notification_jump_now),
                    MidtrackService.ACTION_JUMP_NOW,
                    REQ_JUMP_NOW,
                )
            )
        }
        return notification.build()
    }

    /** Reposts the notification only while it is currently showing. */
    fun repost(ctx: Context) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.activeNotifications.any { it.id == NOTIF_ID }) {
                nm.notify(NOTIF_ID, build(ctx))
            }
        } catch (_: Exception) {
            // notification permission missing or system busy
        }
    }

    private fun statusText(
        ctx: Context,
        settings: AppSettings,
        ruleLabel: String,
        customHere: Boolean,
        appName: String?,
    ): String {
        if (!settings.enabled) return ctx.getString(R.string.notification_status_off)
        if (customHere && appName != null) {
            return ctx.getString(R.string.notification_status_custom, ruleLabel, appName)
        }
        return ctx.getString(R.string.notification_status_default, ruleLabel, scopeSuffix(ctx, settings))
    }

    private fun scopeSuffix(ctx: Context, settings: AppSettings): String = when (settings.scopeMode) {
        ScopeMode.ALL -> ""
        ScopeMode.SELECTED -> when (val n = settings.selectedApps.size) {
            0 -> ctx.getString(R.string.notification_scope_none)
            1 -> ctx.getString(R.string.notification_scope_one)
            else -> ctx.getString(R.string.notification_scope_many, n)
        }
        ScopeMode.EXCLUDED -> when (val n = settings.excludedApps.size) {
            0 -> ""
            1 -> ctx.getString(R.string.notification_scope_except_one)
            else -> ctx.getString(R.string.notification_scope_except_many, n)
        }
    }

    private fun action(
        ctx: Context,
        icon: Int,
        title: String,
        action: String,
        requestCode: Int,
    ): Notification.Action = Notification.Action.Builder(
        Icon.createWithResource(ctx, icon),
        title,
        pending(ctx, action, requestCode),
    ).build()

    private fun pending(ctx: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(ctx, MidtrackActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            ctx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openApp(ctx: Context): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            ctx,
            REQ_OPEN_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
