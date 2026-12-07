package com.xaepudin.midtrack

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.quicksettings.TileService
import android.util.Log
import android.widget.Toast
import com.xaepudin.midtrack.data.LiveSession
import com.xaepudin.midtrack.domain.AppScope
import com.xaepudin.midtrack.domain.JumpEvent
import com.xaepudin.midtrack.domain.SeekLogic
import com.xaepudin.midtrack.system.ServiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Watches active media sessions (via notification-access-gated
 * [MediaSessionManager.getActiveSessions]) and jumps playback to the configured
 * spot on track change.
 *
 * Kept in the root package `com.xaepudin.midtrack` so Android preserves
 * Notification Access across app updates.
 */
class MidtrackService : NotificationListenerService() {

    companion object {
        private const val TAG = "Midtrack"
        private const val SEEK_DELAY_MS = 300L
        private const val DEDUP_WINDOW_MS = 30_000L
        private const val PAST_MARGIN_MS = 5_000L

        /** In-process action: apply the rule to the track playing right now. */
        const val ACTION_JUMP_NOW = "com.xaepudin.midtrack.JUMP_NOW"

        /** In-process action: restart the current track from 0:00 without re-jumping. */
        const val ACTION_RESTART_TRACK = "com.xaepudin.midtrack.RESTART_TRACK"
    }

    private val app by lazy { MidtrackApp.from(this) }
    private val settings by lazy { app.settings }
    private val sessionStore by lazy { app.sessionStore }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var settingsJob: Job? = null

    private val actionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_JUMP_NOW -> jumpNow()
                ACTION_RESTART_TRACK -> restartTrack()
            }
        }
    }
    private var actionReceiverRegistered = false

    private val handler = Handler(Looper.getMainLooper())
    private var mediaSessionManager: MediaSessionManager? = null
    private var sessionsWatching = false
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener {
        attachBestSession()
    }
    private var controller: MediaController? = null

    private var running = false

    // Per-track tracking state
    private var lastMediaId: String? = null
    private var lastTitle: String? = null
    private var lastArtist: String? = null
    private var lastDurationMs = 0L
    private var lastPlaybackState: PlaybackState? = null
    private var lastSeekMediaId: String? = null
    private var lastSeekAtMs = 0L
    private var pendingSeek: Runnable? = null
    private var hasAttachedOnce = false
    private var posBeforeChangeMs = 0L
    private var attachBaselineAtMs = 0L
    private var attachBaselineTitle: String? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            if (metadata == null) return
            // Snapshot extrapolated position BEFORE the track change — belongs to the old track.
            val prevEstimatedPos = estimatedPositionMs(lastDurationMs)
            posBeforeChangeMs = prevEstimatedPos

            val durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
            val titleNow = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            val artistNow = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)

            if (durationMs <= 0L) {
                Log.d(TAG, "metadata without duration ($titleNow) — waiting")
                publishLiveSession(
                    title = titleNow ?: lastTitle ?: getString(R.string.song_fallback),
                    artist = artistNow,
                    durationMs = 0L,
                )
                return
            }
            val mediaId = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
                ?: titleNow
                ?: return
            if (mediaId == lastMediaId) {
                // Duration or artist may have arrived for the same track — keep live UI fresh.
                lastDurationMs = durationMs
                publishLiveSession(
                    title = titleNow ?: lastTitle ?: getString(R.string.song_fallback),
                    artist = artistNow ?: lastArtist,
                    durationMs = durationMs,
                )
                return
            }

            // Right after attach, apps often re-post metadata with a fuller mediaId.
            if (System.currentTimeMillis() - attachBaselineAtMs < 3000 &&
                titleNow != null && titleNow == attachBaselineTitle
            ) {
                Log.d(TAG, "same title right after attach — absorbing ($titleNow)")
                lastMediaId = mediaId
                lastTitle = titleNow
                lastArtist = artistNow
                lastDurationMs = durationMs
                publishLiveSession(titleNow, artistNow, durationMs)
                return
            }

            lastMediaId = mediaId
            lastTitle = titleNow ?: getString(R.string.song_fallback)
            lastArtist = artistNow
            val autoNext = SeekLogic.isAutoNext(prevEstimatedPos, lastDurationMs)
            lastDurationMs = durationMs
            publishLiveSession(lastTitle!!, lastArtist, durationMs)
            Notifications.repost(this@MidtrackService)
            Log.d(
                TAG,
                "track change: $lastTitle (dur ${durationMs / 1000}s, prevPos ${prevEstimatedPos / 1000}s, autoNext=$autoNext)",
            )
            scheduleSeek(mediaId, durationMs, autoNext)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (state == null) return
            val wasPlaying = lastPlaybackState?.state == PlaybackState.STATE_PLAYING
            lastPlaybackState = state
            val isNowPlaying = state.state == PlaybackState.STATE_PLAYING
            if (wasPlaying != isNowPlaying) {
                publishLiveSession(
                    title = lastTitle ?: getString(R.string.song_fallback),
                    artist = lastArtist,
                    durationMs = lastDurationMs,
                )
                // If this session paused/stopped, check whether another allowed session is playing.
                if (!isNowPlaying) {
                    handler.post { attachBestSession() }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startListening()
        return START_STICKY
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        startListening()
        Log.d(TAG, "listener connected — watching for media sessions")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.d(TAG, "listener disconnected — stopping")
        running = false
        stopObservingSettings()
        unregisterActionReceiver()
        teardown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        Log.d(TAG, "task removed — keeping listener alive")
        watchSessions()
    }

    override fun onDestroy() {
        running = false
        stopObservingSettings()
        unregisterActionReceiver()
        teardown()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startListening() {
        val alreadyRunning = running
        running = true
        if (!alreadyRunning) {
            startAsForeground()
        }
        observeSettings()
        watchSessions()
    }

    /**
     * Reactively responds to preference changes in-process (enabled, scope,
     * rules) without needing Activities to call startForegroundService() again.
     */
    private fun observeSettings() {
        if (settingsJob != null) return
        settingsJob = serviceScope.launch {
            settings.state
                .map { s ->
                    listOf(
                        s.enabled,
                        s.mode,
                        s.absoluteSeconds,
                        s.relativePercent,
                        s.randomMin,
                        s.randomMax,
                        s.scopeMode,
                        s.selectedApps,
                        s.excludedApps,
                        s.appRules,
                        s.guardrailsEnabled,
                    )
                }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    if (!running) return@collect
                    attachBestSession()
                    Notifications.repost(this@MidtrackService)
                    requestTileRefresh()
                }
        }
    }

    private fun stopObservingSettings() {
        settingsJob?.cancel()
        settingsJob = null
    }

    private fun teardown() {
        if (sessionsWatching) {
            try {
                mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (_: Exception) {
                // ignored
            }
            sessionsWatching = false
        }
        controller?.unregisterCallback(callback)
        controller = null
        lastPlaybackState = null
        pendingSeek?.let { handler.removeCallbacks(it) }
        pendingSeek = null
        hasAttachedOnce = false
        sessionStore.updateSession(null)
    }

    private fun startAsForeground() {
        try {
            startForeground(Notifications.NOTIF_ID, Notifications.build(this))
        } catch (e: Exception) {
            Log.w(TAG, "foreground start failed: ${e.message}")
        }
    }

    private fun registerActionReceiver() {
        if (actionReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_JUMP_NOW)
            addAction(ACTION_RESTART_TRACK)
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(actionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(actionReceiver, filter)
            }
            actionReceiverRegistered = true
        } catch (e: Exception) {
            Log.w(TAG, "action receiver not registered: ${e.message}")
        }
    }

    private fun unregisterActionReceiver() {
        if (!actionReceiverRegistered) return
        actionReceiverRegistered = false
        try {
            unregisterReceiver(actionReceiver)
        } catch (_: Exception) {
            // already gone with the process
        }
    }

    private fun watchSessions() {
        registerActionReceiver()
        try {
            val msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            mediaSessionManager = msm
            if (!sessionsWatching) {
                val comp = ComponentName(this, MidtrackService::class.java)
                msm.addOnActiveSessionsChangedListener(sessionsListener, comp, handler)
                sessionsWatching = true
            }
            attachBestSession()
        } catch (e: Exception) {
            Log.w(TAG, "watchSessions failed: ${e.message}")
        }
    }

    private fun attachBestSession() {
        try {
            val msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            val comp = ComponentName(this, MidtrackService::class.java)
            val sessions = msm.getActiveSessions(comp) ?: emptyList()
            val target = pickBestSession(sessions)
            if (target === controller) return
            val dropped = controller?.packageName
            controller?.unregisterCallback(callback)
            controller = target
            if (target != null) {
                val prevPos = estimatedPositionMs(lastDurationMs)
                val prevDur = lastDurationMs
                val wasAttached = hasAttachedOnce
                hasAttachedOnce = true

                target.registerCallback(callback, handler)
                val state = target.playbackState
                lastPlaybackState = state
                val pos = state?.position ?: 0L
                val meta = target.metadata
                if (meta != null) {
                    val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
                        ?: getString(R.string.song_fallback)
                    val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                        ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    val mediaId = meta.getString(MediaMetadata.METADATA_KEY_MEDIA_ID) ?: title
                    val dur = meta.getLong(MediaMetadata.METADATA_KEY_DURATION)
                    lastMediaId = mediaId
                    lastTitle = title
                    lastArtist = artist
                    lastDurationMs = dur
                    attachBaselineAtMs = System.currentTimeMillis()
                    attachBaselineTitle = title
                    publishLiveSession(title, artist, dur)
                    Notifications.repost(this)

                    val freshTrack = pos <= 5000L || (dur > 0L && pos > dur)
                    if (wasAttached && freshTrack && dur > 0L) {
                        val autoNext = SeekLogic.isAutoNext(prevPos, prevDur)
                        Log.d(TAG, "session recreated for fresh track ($title) — evaluating jump (autoNext=$autoNext)")
                        scheduleSeek(mediaId, dur, autoNext)
                    } else {
                        Log.d(TAG, "attached to media session (${target.packageName}) — current: $title (baseline)")
                    }
                } else {
                    lastTitle = null
                    lastArtist = null
                    lastDurationMs = 0L
                }
            } else {
                lastPlaybackState = null
                if (sessionStore.currentSession != null) {
                    sessionStore.updateSession(null)
                    Notifications.repost(this)
                }
                if (dropped != null) {
                    Log.d(TAG, "detached from $dropped — no allowed app is active")
                } else {
                    Log.d(TAG, "no media session right now")
                }
            }
        } catch (_: SecurityException) {
            Log.w(TAG, "notification access not granted — session watch blocked")
        } catch (e: Exception) {
            Log.w(TAG, "attach failed: ${e.message}")
        }
    }

    private fun pickBestSession(sessions: List<MediaController>): MediaController? {
        val snap = settings.current
        var best: MediaController? = null
        var bestScore = Long.MIN_VALUE
        var blockedPkg: String? = null
        for (c in sessions) {
            if (c.packageName == packageName) continue
            settings.rememberSeenApp(packageName, c.packageName)
            if (!AppScope.allows(snap.scopeMode, snap.selectedApps, snap.excludedApps, c.packageName)) {
                blockedPkg = c.packageName
                continue
            }
            val state = c.playbackState
            val meta = c.metadata
            if (state == null && meta == null) continue
            var score = 0L
            if (state?.state == PlaybackState.STATE_PLAYING) score += 1_000_000L
            if (meta != null) score += 100_000L
            score += state?.lastPositionUpdateTime ?: 0L
            if (score > bestScore) {
                bestScore = score
                best = c
            }
        }
        if (best == null && blockedPkg != null) {
            Log.d(TAG, "$blockedPkg is active but filtered out by app scope")
        }
        return best
    }

    private fun estimatedPositionMs(durationMs: Long): Long {
        val state = lastPlaybackState ?: return 0L
        return SeekLogic.estimatePositionMs(
            positionMs = state.position,
            playbackSpeed = state.playbackSpeed,
            lastUpdateElapsedMs = state.lastPositionUpdateTime,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            isPlaying = state.state == PlaybackState.STATE_PLAYING,
            durationMs = durationMs,
        )
    }

    private fun publishLiveSession(title: String, artist: String?, durationMs: Long) {
        val pkg = controller?.packageName ?: return
        val isPlaying = lastPlaybackState?.state == PlaybackState.STATE_PLAYING
        sessionStore.updateSession(
            LiveSession(
                pkg = pkg,
                appLabel = ServiceController.resolveAppLabel(this, pkg),
                title = title,
                artist = artist?.takeIf { it.isNotBlank() },
                durationMs = durationMs,
                isPlaying = isPlaying,
            )
        )
    }

    private fun controllerAllowed(): Boolean {
        val pkg = controller?.packageName ?: return false
        return settings.current.isAppAllowed(pkg)
    }

    private fun scheduleSeek(mediaId: String, durationMs: Long, autoNext: Boolean) {
        val snap = settings.current
        if (!snap.enabled) return
        val pkg = controller?.packageName ?: return
        val title = lastTitle ?: getString(R.string.song_fallback)
        val appName = ServiceController.resolveAppLabel(this, pkg)

        if (!snap.isAppAllowed(pkg)) {
            Log.d(TAG, "track change in $pkg — filtered out by app scope")
            recordSkip(pkg, appName, title, "App is not included in scope")
            return
        }
        val cfg = snap.configFor(pkg)
        if (!cfg.seekOnAutoNext && autoNext) {
            Log.d(TAG, "no jump: song ended naturally and auto-next seek is off")
            recordSkip(pkg, appName, title, "Ended naturally (auto-next jump is off)")
            return
        }
        SeekLogic.skipReason(durationMs, cfg)?.let { reason ->
            Log.d(TAG, "no jump: $reason")
            recordSkip(pkg, appName, title, reason)
            return
        }
        pendingSeek?.let { handler.removeCallbacks(it) }
        val runnable = Runnable { doSeek(mediaId, durationMs, autoNext, cfg) }
        pendingSeek = runnable
        handler.postDelayed(runnable, SEEK_DELAY_MS)
    }

    private fun doSeek(mediaId: String, durationMs: Long, autoNext: Boolean, cfg: SeekLogic.Config) {
        if (!controllerAllowed()) return
        val pkg = controller?.packageName ?: return
        val title = lastTitle ?: getString(R.string.song_fallback)
        val appName = ServiceController.resolveAppLabel(this, pkg)

        val target = SeekLogic.computeTarget(durationMs, cfg) ?: return
        if (mediaId == lastSeekMediaId && System.currentTimeMillis() - lastSeekAtMs < DEDUP_WINDOW_MS) {
            return
        }
        if (!autoNext) {
            val rawPos = controller?.playbackState?.position ?: 0L
            val stalePos = rawPos > durationMs || abs(rawPos - posBeforeChangeMs) <= 500L
            if (!stalePos && rawPos > target + PAST_MARGIN_MS) {
                val msg = "Already at ${SeekLogic.formatMs(rawPos)} (past ${SeekLogic.formatMs(target)})"
                Log.d(TAG, "skip: $msg")
                recordSkip(pkg, appName, title, msg)
                return
            }
        }
        controller?.transportControls?.seekTo(target)
        lastSeekMediaId = mediaId
        lastSeekAtMs = System.currentTimeMillis()
        settings.setLastJump(title, target)
        sessionStore.recordEvent(
            JumpEvent(
                timestampMs = System.currentTimeMillis(),
                pkg = pkg,
                appLabel = appName,
                trackTitle = title,
                targetMs = target,
            )
        )
        Log.d(TAG, "SEEK to ${target / 1000}.${(target % 1000) / 100}s (dur ${durationMs / 1000}s)")
    }

    private fun jumpNow() {
        val snap = settings.current
        if (!snap.enabled) {
            toast(getString(R.string.toast_disabled))
            return
        }
        val c = controller
        val meta = c?.metadata
        if (c == null || meta == null) {
            toast(getString(R.string.toast_nothing_playing))
            return
        }
        val appName = ServiceController.resolveAppLabel(this, c.packageName)
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: getString(R.string.song_fallback)
        if (!snap.isAppAllowed(c.packageName)) {
            val msg = getString(R.string.toast_app_not_selected, appName)
            toast(msg)
            recordSkip(c.packageName, appName, title, msg)
            return
        }
        val durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val cfg = snap.configFor(c.packageName).copy(minDurationSec = 0)
        val target = SeekLogic.computeTarget(durationMs, cfg)
        if (target == null) {
            val reason = SeekLogic.skipReason(durationMs, cfg)
                ?: getString(R.string.toast_nothing_to_jump)
            toast(reason)
            recordSkip(c.packageName, appName, title, reason)
            return
        }
        c.transportControls?.seekTo(target)
        lastSeekMediaId = meta.getString(MediaMetadata.METADATA_KEY_MEDIA_ID) ?: title
        lastSeekAtMs = System.currentTimeMillis()
        settings.setLastJump(title, target)
        sessionStore.recordEvent(
            JumpEvent(
                timestampMs = System.currentTimeMillis(),
                pkg = c.packageName,
                appLabel = appName,
                trackTitle = title,
                targetMs = target,
                isManual = true,
            )
        )
        Log.d(TAG, "SEEK (manual) to ${target / 1000}s (dur ${durationMs / 1000}s)")
    }

    private fun restartTrack() {
        val c = controller
        val meta = c?.metadata
        if (c == null || meta == null) {
            toast(getString(R.string.toast_nothing_playing))
            return
        }
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: getString(R.string.song_fallback)
        val appName = ServiceController.resolveAppLabel(this, c.packageName)
        c.transportControls?.seekTo(0L)
        lastSeekMediaId = meta.getString(MediaMetadata.METADATA_KEY_MEDIA_ID) ?: title
        lastSeekAtMs = System.currentTimeMillis()
        sessionStore.recordEvent(
            JumpEvent(
                timestampMs = System.currentTimeMillis(),
                pkg = c.packageName,
                appLabel = appName,
                trackTitle = title,
                targetMs = 0L,
                isManual = true,
                isRestart = true,
            )
        )
        Log.d(TAG, "RESTART (manual) to 0:00 ($title)")
    }

    private fun recordSkip(pkg: String, appLabel: String, title: String, reason: String) {
        sessionStore.recordEvent(
            JumpEvent(
                timestampMs = System.currentTimeMillis(),
                pkg = pkg,
                appLabel = appLabel,
                trackTitle = title,
                skipReason = reason,
            )
        )
    }

    private fun requestTileRefresh() {
        try {
            TileService.requestListeningState(this, ComponentName(this, SeekTileService::class.java))
        } catch (_: Exception) {
            // ignored on devices where tile isn't added
        }
    }

    private fun toast(msg: String) {
        Log.d(TAG, "manual action notice: $msg")
        try {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            // some builds suppress background toasts
        }
    }
}
