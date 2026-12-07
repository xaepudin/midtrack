# Midtrack

**Skip to the good part — automatically.**

Midtrack is an offline Android utility that jumps to a chosen spot whenever a
new song starts. It works with the music player you already use — YouTube Music,
Spotify, Musicolet, local players, or any app that exposes Android media controls.

No ads, no account, no `INTERNET` permission, no tracking. Everything stays on
your phone.

**Download:** [latest APK](https://github.com/xaepudin/midtrack/releases/latest) ·
[Privacy](PRIVACY.md) · [Changelog](CHANGELOG.md) · [Issues](https://github.com/xaepudin/midtrack/issues)

<p align="center">
  <img src="docs/screenshots/jump.png" width="260" alt="Midtrack Jump tab with interactive waveform scrubber and live Now Playing controls">
  <img src="docs/screenshots/apps.png" width="260" alt="Midtrack Apps tab with All, Only these, and Except scope selector">
  <img src="docs/screenshots/settings.png" width="260" alt="Midtrack Settings tab with guardrails, appearance, and permissions">
</p>

---

## Features

- **Interactive waveform scrubber** — drag the playhead needle directly across
  a stylized audio waveform, pick a quick preset chip, or tap the readout to
  enter an exact value.
- **Three jump modes** — fixed **Time** (`1:00`), **Percent** of the song
  (`20%`), or a **Random** range (`15–60%`) with dual range handles.
- **Live Now Playing controls** — see the active track right on the Jump tab,
  trigger **Jump now** immediately, or tap **`0:00`** to restart a track from
  the intro without re-jumping.
- **Flexible app scope** — seek in **All** music apps, **Only these**
  (allowlist), or **Except** (blocklist — e.g. jump in all music players except
  YouTube or podcasts).
- **Per-app rules** — customize jump mode, target, and auto-next behavior for
  individual players via a bottom sheet.
- **Optional guardrails** — skip short tracks (interludes/skits) and cap the
  maximum jump point away from the outro. Live streams and tracks without a
  known duration are always left untouched.
- **In-memory Activity Log** — inspect the last 20 jumps, manual restarts, and
  plain-English skip reasons without touching `logcat` (RAM-only; never written
  to disk).
- **System controls** — pause/resume, cycle mode, or **Jump now** from the
  notification shade or Quick Settings tile.
- **Midtrack Studio theme** — System, Light, and Dark modes plus optional
  Android 12+ Material You dynamic colors.

---

## Install & Setup

Requires **Android 8.0 (API 26)** or newer.

1. Download and install the signed APK from
   [Releases](https://github.com/xaepudin/midtrack/releases/latest).
2. Open **Midtrack** and follow the setup guide:
   - **Notification access** *(required)* — unlocks Android's active
     media-session API. Midtrack reads only the active track's title, artist,
     duration, and playback position; it never reads notification content.
   - **Notifications** *(recommended)* — shows quick playback controls.
   - **Background reliability** *(recommended)* — set Midtrack to
     **Unrestricted** in Android battery settings so jumps keep working with the
     screen off.
3. Play a song in your music app. The first track is adopted as a baseline and
   plays normally; every next track jumps automatically.

---

## Troubleshooting

| Symptom | Cause & Fix |
| --- | --- |
| **Nothing happened on a track** | Tap the history icon in the top-right corner of the **Jump** tab to open the **Activity Log** — every skipped track includes a plain-English reason (too short, unknown duration, app filtered out, or already past target). |
| **First song didn't jump** | Intentional: the track already playing when Midtrack attaches is treated as a baseline. Tap **Jump now** to seek it manually. |
| **Jumps stop when screen is off** | Open **Settings → Background reliability** and choose **Unrestricted** for Midtrack. |
| **My player isn't listed in Apps** | Enable the **Show all apps** filter chip on the **Apps** tab, or play a track in the player once and return to the tab. |
| **A live stream or ad wasn't seeked** | Tracks without duration metadata are always skipped so Midtrack never lands on an invalid timestamp. |

---

## Privacy

Midtrack has **no internet permission**, no ads, no analytics, and no accounts.
Settings stay on-device and are excluded from cloud backups; the Activity Log
exists only in memory. See [PRIVACY.md](PRIVACY.md).

## Developers & License

- Architecture overview: [docs/architecture.md](docs/architecture.md)
- Building, testing, and releasing: [docs/development.md](docs/development.md)

Midtrack is free software licensed under the **GNU General Public License v3.0**
([LICENSE](LICENSE)). Not affiliated with Google, YouTube, YouTube Music,
Spotify, or any other music service.
