# Changelog

## 2.0.0 — 2026-12-07

Complete UI/UX revamp and architecture overhaul.

- **Midtrack Studio theme**: Deep slate-navy, signal-mint, and warm amber
  playhead palette derived from the app icon, with System / Light / Dark modes
  and optional Android 12+ Material You dynamic colors.
- **Interactive waveform scrubber**: Custom Canvas `WaveformScrubberView` with
  draggable amber needle, dual-handle Random range scrubber, haptic ticks,
  quick preset chips, and tap-to-edit exact numeric entry.
- **Single-activity 3-tab navigation**: Streamlined **Jump**, **Apps**, and
  **Settings** tabs with modal bottom sheets for per-app rules and activity.
- **Live Now Playing controls**: Displays the active song/artist on the Jump tab
  with one-tap **Jump now** and **Restart (`0:00`)** buttons.
- **Blocklist scope (`Except`)**: Filter apps with **All**, **Only these**, or
  **Except** while keeping row order stable while toggling switches.
- **In-memory Activity Log**: Shows the last 20 jumps, restarts, and
  plain-English skip reasons without persisting listening history.
- **Pruned clutter**: Removed app pinning/starring, disabled per-app guardrail
  fields, `Select all / Clear all` header chrome, raw package names on rows,
  and the `Always show notification` re-pin hack.
- **Architecture & reliability**: Migrated to reactive `StateFlow` repositories
  (`SettingsRepository`, `SessionStateStore`, `InstalledAppsRepository`),
  extrapolated playback position for accurate natural track-end detection,
  fixed duplicate session-listener registration, and added multi-session handoff.

## 1.0.1 — 2026-11-01

New app icon.

- New brand mark: a mint waveform with an orange needle on a navy backdrop,
  replacing the old play head in a seek ring.
- Adaptive launcher icon with a dedicated monochrome layer for Android 13+
  themed icons.
- Notification icon simplified to a five-bar silhouette so it stays legible
  at 24dp.

## 1.0.0 — 2026-10-27

First public release.

- Jump modes: fixed time, percentage, and random percentage window.
- Optional guardrails (minimum length, maximum jump point); unknown-length
  tracks are never seeked.
- Per-app rules, app whitelist, ongoing notification controls, Quick Settings
  tile, and first-run setup checklist.
- Signed release APK and AAB built by GitHub Actions, no internet permission.
