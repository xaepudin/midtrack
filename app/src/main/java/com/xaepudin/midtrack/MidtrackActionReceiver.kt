package com.xaepudin.midtrack

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.xaepudin.midtrack.system.ServiceController

/**
 * Handles notification action buttons:
 *  - master toggle
 *  - mode cycling (edits the active app's own rule if it has one, otherwise global)
 *  - jump now (forwarded in-process to [MidtrackService])
 *
 * Updates flow reactively to open UI surfaces via [com.xaepudin.midtrack.data.SettingsRepository].
 */
class MidtrackActionReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        val app = MidtrackApp.from(ctx)
        val settings = app.settings

        when (intent.action) {
            ACTION_TOGGLE -> settings.setEnabled(!settings.current.enabled)

            ACTION_CYCLE_MODE -> {
                val activePkg = app.sessionStore.currentSession?.pkg
                val snap = settings.current
                if (activePkg != null && snap.hasAppRule(activePkg)) {
                    val cfg = snap.configFor(activePkg)
                    settings.setAppRule(activePkg, cfg.copy(mode = cfg.mode.next()))
                } else {
                    settings.setMode(snap.mode.next())
                }
            }

            MidtrackService.ACTION_JUMP_NOW -> {
                ServiceController.sendJumpNow(ctx)
                return
            }
        }
        Notifications.repost(ctx)
    }

    companion object {
        const val ACTION_TOGGLE = "com.xaepudin.midtrack.TOGGLE"
        const val ACTION_CYCLE_MODE = "com.xaepudin.midtrack.CYCLE_MODE"
    }
}
