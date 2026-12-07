package com.xaepudin.midtrack.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.util.LruCache
import androidx.core.net.toUri
import com.xaepudin.midtrack.MidtrackService
import com.xaepudin.midtrack.domain.ScopeMode
import com.xaepudin.midtrack.domain.SeekLogic
import com.xaepudin.midtrack.system.ServiceController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** One display row in the Apps tab. */
data class AppRowItem(
    val pkg: String,
    val label: String,
    val duplicateLabel: Boolean,
    val isPlaying: Boolean,
    val isPlayer: Boolean,
    val hasCustomRule: Boolean,
    val ruleBadge: String,
    val scopeMode: ScopeMode,
    val isToggled: Boolean,
    val rank: Int,
)

/** Cached result of PackageManager + live session discovery. */
data class AppDiscoverySnapshot(
    val sessionPackages: Set<String>,
    val playingPackages: Set<String>,
    val declaredMusic: Set<String>,
    val allCandidatePackages: Set<String>,
    val labels: Map<String, String?>,
)

/**
 * Separates slower PackageManager discovery (cached on Dispatchers.IO) from
 * instant in-memory search filtering, ranking, and icon caching.
 */
class InstalledAppsRepository(context: Context) {

    private val appContext = context.applicationContext
    private val pm = appContext.packageManager
    private val ownPackage = appContext.packageName

    private val iconCache = LruCache<String, Drawable>(120)
    private val labelCache = ConcurrentHashMap<String, String>()

    @Volatile private var declaredMusicCache: Set<String>? = null
    @Volatile private var mediaBrowserCache: Set<String>? = null
    @Volatile private var audioHandlersCache: Set<String>? = null
    @Volatile private var launcherAppsCache: Set<String>? = null

    fun getIcon(pkg: String): Drawable? {
        iconCache.get(pkg)?.let { return it }
        val loaded = ServiceController.resolveAppIcon(appContext, pkg) ?: return null
        iconCache.put(pkg, loaded)
        return loaded
    }

    suspend fun discover(settings: AppSettings, forceRefreshPackages: Boolean = false): AppDiscoverySnapshot =
        withContext(Dispatchers.IO) {
            if (forceRefreshPackages) {
                declaredMusicCache = null
                mediaBrowserCache = null
                audioHandlersCache = null
                launcherAppsCache = null
            }
            val (sessionPkgs, playingPkgs) = queryActiveSessions()
            val declaredMusic = declaredMusicPackages()

            val packages = LinkedHashSet<String>()
            packages += sessionPkgs
            packages += settings.selectedApps
            packages += settings.excludedApps
            packages += settings.appRules.keys
            packages += declaredMusic
            packages += settings.seenApps
            if (settings.showAllApps) {
                packages += mediaBrowserPackages()
                packages += audioHandlerPackages()
                packages += launcherAppPackages()
            }
            packages.remove(ownPackage)

            val labels = HashMap<String, String?>(packages.size)
            for (pkg in packages) {
                labels[pkg] = resolveLabelCached(pkg)
            }
            AppDiscoverySnapshot(
                sessionPackages = sessionPkgs,
                playingPackages = playingPkgs,
                declaredMusic = declaredMusic,
                allCandidatePackages = packages,
                labels = labels,
            )
        }

    /**
     * Instant in-memory filtering and stable smart sorting — zero PackageManager I/O.
     *
     * Pass [frozenTopPackages] (captured when entering the Apps tab or switching scope)
     * so toggling switches on/off keeps rows stable in place instead of teleporting
     * under the user's finger.
     */
    fun buildRows(
        snapshot: AppDiscoverySnapshot,
        settings: AppSettings,
        query: String,
        frozenTopPackages: Set<String>? = null,
    ): List<AppRowItem> {
        val needle = query.trim().lowercase()
        val scope = settings.scopeMode
        val selected = settings.selectedApps
        val excluded = settings.excludedApps
        val topSet = frozenTopPackages ?: when (scope) {
            ScopeMode.SELECTED -> selected
            ScopeMode.EXCLUDED -> excluded
            ScopeMode.ALL -> emptySet()
        }

        val rawCandidates = ArrayList<Pair<String, String>>(snapshot.allCandidatePackages.size)
        for (pkg in snapshot.allCandidatePackages) {
            if (pkg == ownPackage) continue
            val label = snapshot.labels[pkg]
            val keepUninstalled = pkg in selected || pkg in excluded ||
                pkg in topSet || pkg in snapshot.sessionPackages || settings.hasAppRule(pkg)
            if (label == null && !keepUninstalled) continue
            val displayName = label ?: pkg
            if (needle.isNotEmpty() &&
                !displayName.lowercase().contains(needle) &&
                !pkg.lowercase().contains(needle)
            ) continue
            rawCandidates += pkg to displayName
        }

        // Only disambiguate with package name if two visible apps share an identical display name.
        val labelCounts = HashMap<String, Int>(rawCandidates.size)
        for ((_, name) in rawCandidates) {
            val key = name.lowercase()
            labelCounts[key] = (labelCounts[key] ?: 0) + 1
        }

        val rows = ArrayList<AppRowItem>(rawCandidates.size)
        for ((pkg, displayName) in rawCandidates) {
            val isPlaying = pkg in snapshot.playingPackages
            val isPlayer = pkg in snapshot.declaredMusic ||
                pkg in settings.seenApps ||
                pkg in snapshot.sessionPackages ||
                pkg in topSet
            val hasCustom = settings.hasAppRule(pkg)
            val isToggled = when (scope) {
                ScopeMode.ALL -> true
                ScopeMode.SELECTED -> pkg in selected
                ScopeMode.EXCLUDED -> pkg in excluded
            }
            val rank = when {
                isPlaying -> 0
                pkg in topSet || hasCustom -> 1
                isPlayer -> 2
                else -> 3
            }
            val effectiveCfg = settings.configFor(pkg)
            rows += AppRowItem(
                pkg = pkg,
                label = displayName,
                duplicateLabel = (labelCounts[displayName.lowercase()] ?: 0) > 1,
                isPlaying = isPlaying,
                isPlayer = isPlayer,
                hasCustomRule = hasCustom,
                ruleBadge = SeekLogic.compactModeLabel(effectiveCfg),
                scopeMode = scope,
                isToggled = isToggled,
                rank = rank,
            )
        }
        rows.sortWith(compareBy<AppRowItem> { it.rank }.thenBy { it.label.lowercase() })
        return rows
    }

    private fun resolveLabelCached(pkg: String): String? {
        labelCache[pkg]?.let { return it }
        val resolved = ServiceController.resolveAppLabelOrNull(appContext, pkg) ?: return null
        labelCache[pkg] = resolved
        return resolved
    }

    private fun queryActiveSessions(): Pair<Set<String>, Set<String>> {
        return try {
            val msm = appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(appContext, MidtrackService::class.java)
            val sessions = msm.getActiveSessions(comp).orEmpty()
                .filter { it.packageName != ownPackage }
            val all = sessions.map { it.packageName }.toSet()
            val playing = sessions
                .filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                .map { it.packageName }
                .toSet()
            all to playing
        } catch (_: Exception) {
            emptySet<String>() to emptySet()
        }
    }

    private fun declaredMusicPackages(): Set<String> {
        declaredMusicCache?.let { return it }
        val result = LinkedHashSet<String>()
        try {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
                0,
            ).forEach { result += it.activityInfo.packageName }
        } catch (_: Exception) {
            // visibility restrictions — other queries still apply
        }
        result.remove(ownPackage)
        declaredMusicCache = result
        return result
    }

    private fun mediaBrowserPackages(): Set<String> {
        mediaBrowserCache?.let { return it }
        val result = LinkedHashSet<String>()
        try {
            pm.queryIntentServices(Intent(MEDIA_BROWSER_SERVICE), 0)
                .forEach { result += it.serviceInfo.packageName }
        } catch (_: Exception) {
            // ignored
        }
        result.remove(ownPackage)
        mediaBrowserCache = result
        return result
    }

    private fun audioHandlerPackages(): Set<String> {
        audioHandlersCache?.let { return it }
        val result = LinkedHashSet<String>()
        try {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType("content://media/external/audio/media".toUri(), "audio/*"),
                0,
            ).forEach { result += it.activityInfo.packageName }
        } catch (_: Exception) {
            // ignored
        }
        result.remove(ownPackage)
        audioHandlersCache = result
        return result
    }

    private fun launcherAppPackages(): Set<String> {
        launcherAppsCache?.let { return it }
        val result = LinkedHashSet<String>()
        try {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                0,
            ).forEach { result += it.activityInfo.packageName }
        } catch (_: Exception) {
            // ignored
        }
        result.remove(ownPackage)
        launcherAppsCache = result
        return result
    }

    companion object {
        private const val MEDIA_BROWSER_SERVICE = "android.media.browse.MediaBrowserService"
    }
}
