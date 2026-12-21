# ting-app

> **Work in progress:** This project is under active early development.

Native Android push Alert inbox for homelab and server monitoring, built with Kotlin, Jetpack Compose, Room, and **Bring-Your-Own-Firebase (BYOF)**.

Pair with [ting-server](https://github.com/dragosmiron/ting-server) to receive reliable, near-zero-battery push Alerts that survive Android Doze mode without disabling battery optimization, while keeping full Alert history locally on your device.

## Why Ting

- **Private & self-hosted:** You create your own free Firebase project and import `google-services.json` at runtime—no developer-held keys or third-party notification relays.
- **Doze-reliable, ~0% battery:** Uses `data`-only, high-priority FCM pushes via Google Play Services instead of a persistent WebSocket foreground service.
- **Full local inbox:** Stores complete Alert bodies in Room (SQLite) so tapping an OS notification opens the full, scrollable Alert Detail view.

## Firebase Setup (BYOF)

1. Create a free project in [Firebase Console](https://console.firebase.google.com/).
2. Add an **Android app** with package name `work.miron.ting`.
3. **Leave SHA-1 blank.** Multiple users can share `work.miron.ting` across separate Firebase projects as long as SHA-1 is omitted.
4. Download `google-services.json`.
5. In the same Firebase project, go to **Project Settings → Service accounts → Generate new private key** for `ting-server`.

## Features

- **Onboarding & Recovery:** Import `google-services.json` (or enter fields manually) on first launch. Requests `POST_NOTIFICATIONS` on Android 13+ after config save, enters the Inbox non-blockingly if permission is denied or `alerts` `Topic` subscription fails, and shows recovery banners with automatic foreground retry.
- **Material 3 Adaptive UI:** Light/Dark + Dynamic Color on Android 12+ (neutral fallback on older Android), semantic `Priority` accents (`urgent`, `high`, `normal`, `low`, `info`), and monospace metadata (`Source`, `Token`, `Topic`, timestamps). A dedicated `urgent` notification channel has its own vibration pattern and optional **Insistent** repeating sound.
- **Scannable Inbox & Archive:** Compact rows with `Read`/`Unread` tracking, unread count pill, `Source` filter chips, swipe-to-delete with 4-second **Undo**, **Mark all read**, **Clear all** confirmation, scroll preservation with **"Jump to newest"**, and OS notification tray synchronization. Alerts moved to **Archived** can be restored (as unread) or permanently deleted from the Archived screen.
- **Quiet Hours, Mute & Snooze:** Schedule daily **Quiet Hours** (with an optional bypass for `urgent` Priority Alerts only), **Mute** a specific `Source`, or **Snooze** an individual Alert while keeping incoming Alerts in the inbox.
- **Dedupe Key & Timestamps:** Incoming pushes with a matching `dedupe_key` update the existing Alert in place (or dismiss its notification and mark it read when `clear` is set). Alert Detail attributes **Received** (device clock, authoritative for ordering/retention) and **Sent** (FCM/caller timestamp).
- **Alert Detail & Deep-Linking:** Tapping an OS notification opens directly to that Alert's Detail view with selectable body, `Token` and `Topic` metadata, **Open URL**, **Copy**, **Share**, and **Delete**.
- **Runtime Config Swap & Watchdog:** Settings shows active `project_id`, multi-`Topic` subscriptions (`alerts` by default), retention/export controls, and **Setup & Health Checklist** (per-`server_id` `ting_heartbeat` watchdog status). You can replace `Firebase Config` (keeping or clearing existing Alerts), open system **Notification Channels**, or clear the inbox.

## Requirements

- Android 8.0+ (API 26) with Google Play Services (or microG) for FCM.

## Development & Verification

Requires JDK 17 and `ANDROID_HOME` pointing at an installed Android SDK.

```bash
gradle ktlintCheck detekt testDebugUnitTest lintDebug --no-daemon
gradle assembleDebug --no-daemon
```
*(Or `./gradlew` once the Gradle wrapper is generated.)*
