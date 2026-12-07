# Privacy Policy — Midtrack

**Last updated: 7 December 2026**

Midtrack is an offline Android app that jumps to a chosen point whenever a new
song starts. This policy explains what the app accesses and stores.

## Summary

- Midtrack does **not** collect, sell, share, or transmit any personal data.
- The app declares **no `INTERNET` permission** — nothing can leave your phone.
- There are no ads, analytics, crash-reporting SDKs, or accounts.
- Notification access is used solely to unlock Android's media-session API; the
  app never reads notification content.

## What the App Accesses

### Notification Access
Android restricts `MediaSessionManager.getActiveSessions()` to approved
notification listeners. Midtrack requests notification access only to read the
**active media session** of your music player:

- track title and artist;
- track duration;
- playback position and playing state;
- package name of the active player.

Midtrack never reads, parses, stores, or transmits the contents of your
notifications. An in-app disclosure states this before opening the system
permission screen.

### Notifications & Foreground Service
On Android 13+, Midtrack requests `POST_NOTIFICATIONS` to display playback
controls while running its `specialUse` foreground service so Android keeps the
media-session listener attached in the background. You can deny notifications
and still use automatic seeking.

### Battery Optimization
Midtrack checks whether it is exempt from battery optimization and links to
Android's standard battery settings screen. It does not request the restricted
`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` permission.

## What Is Stored Locally

One private `SharedPreferences` file (`settings`) stays strictly on-device:

- your jump mode, values, auto-next preference, and guardrails;
- app scope (`All`, `Only these`, or `Except`), scoped package lists, per-app
  rules, and previously seen player packages;
- theme and appearance preferences;
- title and target timestamp of the most recent jump.

Active playback metadata and the **Recent Activity** log (up to 20 jump/skip
events) are held **in memory (RAM) only** and cleared when the process exits.

Local preferences are excluded from Android cloud backup and device transfer via
`res/xml/data_extraction_rules.xml` and `res/xml/backup_rules.xml`. Uninstalling
Midtrack deletes everything.

## Security & Third Parties

No data leaves the device, and no third-party tracking or ad SDKs are included.
Release builds are signed; the certificate fingerprint is documented in
[docs/development.md](docs/development.md). Downloading releases from GitHub is
governed by GitHub's own privacy policy.

## Contact

Developed by Asep Saepudin. For privacy questions, open an issue at
<https://github.com/xaepudin/midtrack/issues> (without including personal
information).
