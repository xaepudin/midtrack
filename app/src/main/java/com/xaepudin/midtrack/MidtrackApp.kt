package com.xaepudin.midtrack

import android.app.Application
import android.content.Context
import com.xaepudin.midtrack.data.InstalledAppsRepository
import com.xaepudin.midtrack.data.SessionStateStore
import com.xaepudin.midtrack.data.SettingsRepository
import com.xaepudin.midtrack.system.ServiceController

/**
 * Process-wide holder for lightweight singletons. No DI framework needed for a
 * focused offline utility; every Activity, Fragment, Service, Receiver, and
 * Tile shares the exact same reactive state instances.
 */
class MidtrackApp : Application() {

    lateinit var settings: SettingsRepository
        private set

    lateinit var sessionStore: SessionStateStore
        private set

    lateinit var appsRepository: InstalledAppsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        sessionStore = SessionStateStore()
        appsRepository = InstalledAppsRepository(this)
        ServiceController.applyThemeMode(settings.current.themeMode)
    }

    companion object {
        fun from(ctx: Context): MidtrackApp = ctx.applicationContext as MidtrackApp
    }
}
