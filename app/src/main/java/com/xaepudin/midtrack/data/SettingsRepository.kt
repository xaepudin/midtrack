package com.xaepudin.midtrack.data

import android.content.Context
import android.content.SharedPreferences
import com.xaepudin.midtrack.domain.AppRules
import com.xaepudin.midtrack.domain.AppScope
import com.xaepudin.midtrack.domain.JumpMode
import com.xaepudin.midtrack.domain.ScopeMode
import com.xaepudin.midtrack.domain.SeekLogic
import com.xaepudin.midtrack.domain.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.min

/** Snapshot of all persisted Midtrack preferences. */
data class AppSettings(
    val enabled: Boolean,
    val mode: JumpMode,
    val absoluteSeconds: Int,
    val relativePercent: Int,
    val randomMin: Int,
    val randomMax: Int,
    val seekOnAutoNext: Boolean,
    val guardrailsEnabled: Boolean,
    val minDurationSec: Int,
    val maxTargetPercent: Int,
    val scopeMode: ScopeMode,
    val selectedApps: Set<String>,
    val excludedApps: Set<String>,
    val seenApps: Set<String>,
    val showAllApps: Boolean,
    val appRules: Map<String, String>,
    val themeMode: ThemeMode,
    val dynamicColors: Boolean,
    val setupCompleted: Boolean,
    val setupOffered: Boolean,
    val notificationsRequested: Boolean,
    val batteryBannerDismissed: Boolean,
    val lastJumpTitle: String?,
    val lastJumpAtMs: Long,
) {
    /** Global default rule inherited by every app without its own override. */
    fun globalConfig(): SeekLogic.Config = SeekLogic.Config(
        enabled = enabled,
        mode = mode,
        absoluteSeconds = absoluteSeconds,
        relativePercent = relativePercent,
        randomMin = randomMin,
        randomMax = randomMax,
        seekOnAutoNext = seekOnAutoNext,
        minDurationSec = minDurationSec,
        maxTargetPercent = maxTargetPercent,
        guardrailsEnabled = guardrailsEnabled,
    )

    /** Effective rule for [pkg]: its custom rule when present, or the global default. */
    fun configFor(pkg: String?): SeekLogic.Config {
        val global = globalConfig()
        if (pkg.isNullOrEmpty()) return global
        val raw = appRules[pkg] ?: return global
        return AppRules.decode(raw, global)
    }

    fun hasAppRule(pkg: String): Boolean = appRules.containsKey(pkg)

    fun isAppAllowed(pkg: String?): Boolean =
        AppScope.allows(scopeMode, selectedApps, excludedApps, pkg)
}

/**
 * Reactive settings store backed by the existing `"settings"` SharedPreferences
 * file so upgrades from 1.x preserve all user rules, whitelists, and toggles.
 */
class SettingsRepository(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(readSnapshot())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    val current: AppSettings get() = _state.value

    private fun readSnapshot(): AppSettings {
        val all = sp.all
        val rules = HashMap<String, String>()
        for ((k, v) in all) {
            if (k.startsWith(RULE_PREFIX) && v is String) {
                rules[k.removePrefix(RULE_PREFIX)] = v
            }
        }
        return AppSettings(
            enabled = sp.getBoolean(KEY_ENABLED, true),
            mode = JumpMode.fromKey(sp.getString(KEY_MODE, JumpMode.RELATIVE.key)),
            absoluteSeconds = sp.getInt(KEY_ABSOLUTE_SECONDS, 60).coerceIn(0, 7200),
            relativePercent = sp.getInt(KEY_RELATIVE_PERCENT, 20).coerceIn(1, 99),
            randomMin = sp.getInt(KEY_RANDOM_MIN, 15).coerceIn(1, 99),
            randomMax = sp.getInt(KEY_RANDOM_MAX, 60).coerceIn(1, 99),
            seekOnAutoNext = sp.getBoolean(KEY_AUTO_NEXT, true),
            guardrailsEnabled = sp.getBoolean(KEY_GUARDRAILS_ENABLED, false),
            minDurationSec = sp.getInt(KEY_MIN_DURATION, DEFAULT_MIN_DURATION_SEC).coerceIn(0, 7200),
            maxTargetPercent = sp.getInt(KEY_MAX_TARGET, DEFAULT_MAX_TARGET_PERCENT).coerceIn(0, 100),
            scopeMode = ScopeMode.fromKey(sp.getString(KEY_APP_SCOPE, ScopeMode.ALL.key)),
            selectedApps = sp.getStringSet(KEY_SELECTED_APPS, emptySet())?.toSet().orEmpty(),
            excludedApps = sp.getStringSet(KEY_EXCLUDED_APPS, emptySet())?.toSet().orEmpty(),
            seenApps = sp.getStringSet(KEY_SEEN_APPS, emptySet())?.toSet().orEmpty(),
            showAllApps = sp.getBoolean(KEY_SHOW_ALL_APPS, false),
            appRules = rules,
            themeMode = ThemeMode.fromKey(sp.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.key)),
            dynamicColors = sp.getBoolean(KEY_DYNAMIC_COLORS, false),
            setupCompleted = sp.getBoolean(KEY_SETUP_COMPLETED, false),
            setupOffered = sp.getBoolean(KEY_SETUP_OFFERED, false),
            notificationsRequested = sp.getBoolean(KEY_NOTIFICATIONS_REQUESTED, false),
            batteryBannerDismissed = sp.getBoolean(KEY_BATTERY_BANNER_DISMISSED, false),
            lastJumpTitle = sp.getString(KEY_LAST_JUMP_TITLE, null),
            lastJumpAtMs = sp.getLong(KEY_LAST_JUMP_AT_MS, -1L),
        )
    }

    private inline fun mutate(block: SharedPreferences.Editor.() -> Unit) {
        sp.edit().apply(block).apply()
        _state.value = readSnapshot()
    }

    fun setEnabled(enabled: Boolean) = mutate { putBoolean(KEY_ENABLED, enabled) }

    fun setMode(mode: JumpMode) = mutate { putString(KEY_MODE, mode.key) }

    fun setAbsoluteSeconds(seconds: Int) = mutate {
        putInt(KEY_ABSOLUTE_SECONDS, seconds.coerceIn(0, 7200))
    }

    fun setRelativePercent(percent: Int) = mutate {
        putInt(KEY_RELATIVE_PERCENT, percent.coerceIn(1, 99))
    }

    fun setRandomRange(minPct: Int, maxPct: Int) {
        val lo = min(minPct, maxPct).coerceIn(1, 98)
        val hi = max(minPct, maxPct).coerceIn(lo + 1, 99)
        mutate {
            putInt(KEY_RANDOM_MIN, lo)
            putInt(KEY_RANDOM_MAX, hi)
        }
    }

    fun setSeekOnAutoNext(enabled: Boolean) = mutate { putBoolean(KEY_AUTO_NEXT, enabled) }

    fun setGuardrailsEnabled(enabled: Boolean) = mutate {
        putBoolean(KEY_GUARDRAILS_ENABLED, enabled)
    }

    fun setMinDurationSec(sec: Int) = mutate {
        putInt(KEY_MIN_DURATION, sec.coerceIn(0, 7200))
    }

    fun setMaxTargetPercent(pct: Int) = mutate {
        putInt(KEY_MAX_TARGET, pct.coerceIn(0, 100))
    }

    fun setScopeMode(mode: ScopeMode) = mutate { putString(KEY_APP_SCOPE, mode.key) }

    fun setAppSelected(pkg: String, selected: Boolean) {
        val next = current.selectedApps.toMutableSet()
        if (selected) next.add(pkg) else next.remove(pkg)
        mutate { putStringSet(KEY_SELECTED_APPS, next) }
    }

    fun setAppExcluded(pkg: String, excluded: Boolean) {
        val next = current.excludedApps.toMutableSet()
        if (excluded) next.add(pkg) else next.remove(pkg)
        mutate { putStringSet(KEY_EXCLUDED_APPS, next) }
    }

    fun clearSelectedApps() = mutate { putStringSet(KEY_SELECTED_APPS, emptySet()) }

    fun clearExcludedApps() = mutate { putStringSet(KEY_EXCLUDED_APPS, emptySet()) }

    fun rememberSeenApp(ownPackage: String, pkg: String) {
        if (pkg.isEmpty() || pkg == ownPackage) return
        if (pkg in current.seenApps) return
        mutate { putStringSet(KEY_SEEN_APPS, current.seenApps + pkg) }
    }

    fun setShowAllApps(showAll: Boolean) = mutate { putBoolean(KEY_SHOW_ALL_APPS, showAll) }

    fun setAppRule(pkg: String, cfg: SeekLogic.Config) = mutate {
        putString("$RULE_PREFIX$pkg", AppRules.encode(cfg))
    }

    fun clearAppRule(pkg: String) = mutate {
        remove("$RULE_PREFIX$pkg")
    }

    fun setThemeMode(mode: ThemeMode) = mutate { putString(KEY_THEME_MODE, mode.key) }

    fun setDynamicColors(enabled: Boolean) = mutate { putBoolean(KEY_DYNAMIC_COLORS, enabled) }

    fun setSetupCompleted(completed: Boolean) = mutate {
        putBoolean(KEY_SETUP_COMPLETED, completed)
    }

    fun setSetupOffered(offered: Boolean) = mutate {
        putBoolean(KEY_SETUP_OFFERED, offered)
    }

    fun setNotificationsRequested(requested: Boolean) = mutate {
        putBoolean(KEY_NOTIFICATIONS_REQUESTED, requested)
    }

    fun setBatteryBannerDismissed(dismissed: Boolean) = mutate {
        putBoolean(KEY_BATTERY_BANNER_DISMISSED, dismissed)
    }

    fun setLastJump(title: String, atMs: Long) = mutate {
        putString(KEY_LAST_JUMP_TITLE, title)
        putLong(KEY_LAST_JUMP_AT_MS, atMs)
    }

    companion object {
        private const val FILE = "settings"
        private const val RULE_PREFIX = "appRule."
        private const val DEFAULT_MIN_DURATION_SEC = 90
        private const val DEFAULT_MAX_TARGET_PERCENT = 80

        private const val KEY_ENABLED = "enabled"
        private const val KEY_MODE = "mode"
        private const val KEY_ABSOLUTE_SECONDS = "absoluteSeconds"
        private const val KEY_RELATIVE_PERCENT = "relativePercent"
        private const val KEY_RANDOM_MIN = "randomMin"
        private const val KEY_RANDOM_MAX = "randomMax"
        private const val KEY_AUTO_NEXT = "seekOnAutoNext"
        private const val KEY_GUARDRAILS_ENABLED = "guardrailsEnabled"
        private const val KEY_MIN_DURATION = "minDurationSec"
        private const val KEY_MAX_TARGET = "maxTargetPercent"
        private const val KEY_APP_SCOPE = "appScope"
        private const val KEY_SELECTED_APPS = "selectedApps"
        private const val KEY_EXCLUDED_APPS = "excludedApps"
        private const val KEY_SEEN_APPS = "seenApps"
        private const val KEY_SHOW_ALL_APPS = "showAllApps"
        private const val KEY_THEME_MODE = "themeMode"
        private const val KEY_DYNAMIC_COLORS = "dynamicColors"
        private const val KEY_SETUP_COMPLETED = "setupCompleted"
        private const val KEY_SETUP_OFFERED = "setupOffered"
        private const val KEY_NOTIFICATIONS_REQUESTED = "notificationsRequested"
        private const val KEY_BATTERY_BANNER_DISMISSED = "batteryBannerDismissed"
        private const val KEY_LAST_JUMP_TITLE = "lastJumpTitle"
        private const val KEY_LAST_JUMP_AT_MS = "lastJumpAtMs"
    }
}
