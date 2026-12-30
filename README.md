# ting

> **Work in progress:** This project is under active early development.

Native Android push alert inbox for homelab and server monitoring. Pair it with [ting-server](https://github.com/dragosmiron/ting-server) to receive reliable alerts through your own Firebase project, with full alert history stored locally on your device.

## Why ting

- **Private and self-hosted:** You run your own free Firebase project. No developer-held keys or third-party relays sit in the middle.
- **Doze-reliable, near-zero battery:** Push delivery runs through Google Play Services instead of a persistent foreground service.
- **Full local inbox:** Complete alert bodies stay on your device, so tapping a notification opens the full message.

## Quick start

### 1. Create a Firebase project

1. Create a free project in [Firebase Console](https://console.firebase.google.com/).
2. Add an **Android app** with package name `work.miron.ting`.
3. Leave **SHA-1** blank. Multiple users can share `work.miron.ting` across separate Firebase projects as long as SHA-1 is omitted.
4. Download `google-services.json` for this app.
5. In **Project Settings → Service accounts**, generate a new private key for [ting-server](https://github.com/dragosmiron/ting-server).

### 2. Install the app

1. Download the latest `ting-*.apk` from [Releases](https://github.com/dragosmiron/ting-app/releases/latest) and install it on your device.
2. On first launch, import `google-services.json` (or enter the Firebase config fields manually). You can also restore a settings backup during onboarding.
3. Grant notification permission when prompted. If you deny it or a topic subscription fails, you can still open the inbox and fix it later from the recovery banner or Settings.

### 3. Configure topics

Open **Settings → FCM topics** to manage subscriptions (`alerts` is the default). Each topic shows its subscription status and lets you retry on failure.

## Features

### Notifications and priorities
- Five priority levels: `info` (silent, inbox only), `low`, `normal`, `high`, and `urgent`.
- Optional urgent-only insistent repeating sound and Quiet Hours / Do Not Disturb bypass.
- Notifications grouped by source with **Mark read**, **Snooze 1h**, and **Open URL** actions.
- HTTPS image previews, lock-screen redaction, and automatic deduplication or clearing of updated alerts.

### Inbox and alert details
- Material 3 light and dark theme with dynamic colors on Android 12+.
- Two-way read/unread sync with the notification tray, swipe actions with undo, and bulk multi-select triage.
- Search, unread/priority/source filters, and jump-to-newest.
- Detail view with selectable body text, auto-linked URLs, HTTPS image previews, sender token label, topic, and sent vs. received delivery delay.
- Quick actions to open the link, copy, share, or archive.

### Snooze, mute, and quiet hours
- Snooze individual alerts with a reminder notification.
- Mute a specific source temporarily or indefinitely while keeping its alerts in the inbox.
- Schedule daily Quiet Hours with an optional urgent-only bypass.

### Archiving and retention
- Archive alerts individually, in bulk via filtered **Archive all**, or from the detail view.
- Restore archived alerts as unread or delete them permanently from **Archived**.
- Automatic 30-day archive cleanup and configurable auto-prune for read alerts.

### Diagnostics, backup, and config management
- Health checklist for Firebase config, permissions, topic subscriptions, local test notifications, server heartbeat monitoring, and app/server compatibility warnings.
- Export alert history to JSON or CSV.
- Back up and restore app settings (optionally including your Firebase config).
- Swap Firebase projects at runtime while choosing whether to keep or clear existing alerts.

## Requirements

- Android 8.0+ (API 26) with Google Play Services (or microG) for push delivery.

## Development

Requires JDK 17 and `ANDROID_HOME` pointing at an installed Android SDK.

```bash
./gradlew ktlintCheck detekt testDebugUnitTest lintDebug --no-daemon
./gradlew assembleDebug --no-daemon
```
