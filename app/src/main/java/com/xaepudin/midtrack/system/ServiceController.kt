package com.xaepudin.midtrack.system

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.appcompat.app.AppCompatDelegate
import com.xaepudin.midtrack.MidtrackService
import com.xaepudin.midtrack.domain.ThemeMode

/** Shared Android helpers for service lifecycle, package labels/icons, and theme mode. */
object ServiceController {

    fun startServiceIfReady(ctx: Context) {
        if (!Permissions.hasNotificationAccess(ctx)) return
        try {
            ctx.startForegroundService(Intent(ctx, MidtrackService::class.java))
        } catch (_: Exception) {
            // service already running or background start restricted — listener stays bound
        }
    }

    fun sendJumpNow(ctx: Context) {
        ctx.sendBroadcast(Intent(MidtrackService.ACTION_JUMP_NOW).setPackage(ctx.packageName))
    }

    fun sendRestartTrack(ctx: Context) {
        ctx.sendBroadcast(Intent(MidtrackService.ACTION_RESTART_TRACK).setPackage(ctx.packageName))
    }

    fun resolveAppLabelOrNull(ctx: Context, pkg: String): String? = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        null
    }

    fun resolveAppLabel(ctx: Context, pkg: String): String =
        resolveAppLabelOrNull(ctx, pkg) ?: pkg

    fun resolveAppIcon(ctx: Context, pkg: String): Drawable? = try {
        ctx.packageManager.getApplicationIcon(pkg)
    } catch (_: Exception) {
        null
    }

    fun applyThemeMode(mode: ThemeMode) {
        val nightMode = when (mode) {
            ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
        }
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }
}
