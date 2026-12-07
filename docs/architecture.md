# Architecture

Midtrack is a single-module, offline-only Android app with no backend and no
`INTERNET` permission. Its job is to notice a track change in another app and
call `seekTo()` on that app's active media session.

## Package Layout

Manifest-registered entry points (`MainActivity`, `SetupActivity`,
`MidtrackService`, `MidtrackActionReceiver`, `SeekTileService`) remain in the
root package `com.xaepudin.midtrack` so Android preserves granted Notification
Access, launcher shortcuts, and pinned Quick Settings tiles across app updates.

| Package / Component | Responsibility |
| --- | --- |
| `com.xaepudin.midtrack` | `MidtrackApp`, `MainActivity` (3-tab `AppCompatActivity` host), `SetupActivity` (guided onboarding), `MidtrackService`, `Notifications`, `MidtrackActionReceiver`, `SeekTileService`. |
| `domain/` | Pure Kotlin (zero Android imports, 100% JVM unit-tested): `JumpMode`, `ScopeMode`, `ThemeMode`, `JumpEvent`, `SeekLogic`, `AppRules`, `AppScope`. |
| `data/` | Process-wide reactive `StateFlow` repositories: `SettingsRepository` (`SharedPreferences` `"settings"`), `SessionStateStore` (live media session + in-memory 20-event activity ring buffer), `InstalledAppsRepository` (`Dispatchers.IO` discovery + `LruCache` icon cache). |
| `system/` | `Permissions` (Play-compliant prominent disclosure + runtime notification checks), `DeviceSettings` (battery optimization screen), `ServiceController` (shared service start, app metadata, theme application). |
| `ui/` | ViewBinding + Material 3 Fragments and Modal Bottom Sheets: `JumpFragment`, `ActivityLogBottomSheet`, `AppsFragment`, `AppListAdapter`, `AppRuleBottomSheet`, `SettingsFragment`, and the custom Canvas `WaveformScrubberView`. |

```text
MainActivity (BottomNav: Jump · Apps · Settings)
   │   observes StateFlow
   ▼
SettingsRepository ◄──── MidtrackActionReceiver / SeekTileService
   │   observed reactively in-process
   ▼
MidtrackService ────► SessionStateStore (LiveSession + JumpEvent ring buffer)
   │                         ▲
   └─► Notifications         └──── JumpFragment & ActivityLogBottomSheet
```

## Reactive State & Service Sync

- `SettingsRepository` owns the `"settings"` `SharedPreferences` file (preserving
  all 1.x keys and `v1` per-app rule strings) and publishes immutable
  `AppSettings` snapshots via `StateFlow`.
- `MidtrackService` observes `SettingsRepository.state` in-process, immediately
  re-evaluating active sessions and updating the notification and Quick Settings
  tile whenever toggles, scopes, or rules change—without broadcast spaghetti or
  repeated `startForegroundService()` calls.
- `SessionStateStore` publishes the live attached track (`LiveSession`) and an
  in-memory ring buffer of the last 20 jumps/restarts/skip reasons (`JumpEvent`),
  which never touches disk or backups.

## Session Selection & Track-Change Detection

`pickBestSession()` scores every active `MediaController`:

1. `STATE_PLAYING` adds `1_000_000`.
2. Having metadata adds `100_000`.
3. `lastPositionUpdateTime` breaks ties.

Sessions filtered out by `AppScope` (`ALL`, `SELECTED`, or `EXCLUDED`) are
skipped; every package seen holding a session is remembered for the Apps tab.
When the attached session pauses or stops, `MidtrackService` re-evaluates active
sessions to hand off cleanly to another playing app.

Track changes are handled across three layers:

- **Metadata callback** — extrapolates the outgoing track's true position via
  `SeekLogic.estimatePositionMs()` (`position + elapsed * playbackSpeed` when
  playing) so natural track endings are detected accurately even on players that
  do not emit per-second `PlaybackState` updates.
- **Session recreation** — handles players that recreate sessions at track
  boundaries while absorbing baseline attach re-posts within 3 seconds.
- **Manual controls** — supports in-process `ACTION_JUMP_NOW` (bypasses min
  duration and past-target guards) and `ACTION_RESTART_TRACK` (seeks to `0:00`
  and updates dedup timestamps so auto-jump does not immediately re-seek).

## Target Computation & Guardrails

`SeekLogic.computeTarget(durationMs, cfg)`:

1. Refuses tracks whose duration is unknown (`<= 1s`) — live streams, ads, and
   players omitting `METADATA_KEY_DURATION` are always left untouched.
2. Applies optional global guardrails (`minDurationSec`, `maxTargetPercent`)
   when `guardrailsEnabled` is on.
3. Computes `ABSOLUTE` (seconds), `RELATIVE` (percent), or `RANDOM` (range %)
   and clamps safely to `[0.5s, duration - 2s]`.

## Apps Discovery & Per-App Rules

`InstalledAppsRepository` runs declared `PackageManager` queries (`CATEGORY_APP_MUSIC`,
`CATEGORY_LAUNCHER`, `audio/*`, `MediaBrowserService`) on `Dispatchers.IO` and
caches icons in an `LruCache`, while search filtering and smart ranking
(*Playing → Scoped/Custom → Detected Music Player → Other*) execute in memory
with `ListAdapter` + `DiffUtil`. Per-app rules open in `AppRuleBottomSheet`
using the same `WaveformScrubberView` as the Jump tab.

## Storage, Privacy & Platform Compliance

- **Offline-only**: Zero `INTERNET` permission, zero analytics, zero accounts.
- **Local storage**: Persisted preferences stay in `"settings"` and are excluded
  from cloud backups via `res/xml/data_extraction_rules.xml` and
  `res/xml/backup_rules.xml`. The Activity Log ring buffer lives strictly in RAM
  and clears on process exit.
- **Notification access**: `MidtrackService` extends `NotificationListenerService`
  solely as the Android gate for `MediaSessionManager.getActiveSessions()`.
  `Permissions.showNotificationAccessDisclosure()` presents a prominent in-app
  disclosure before opening the system screen.
- **Foreground service**: Declares `android:foregroundServiceType="specialUse"`
  with subtype `media_session_control` and `FOREGROUND_SERVICE_SPECIAL_USE` to
  keep the media-session listener alive while music plays without playing audio
  itself.
