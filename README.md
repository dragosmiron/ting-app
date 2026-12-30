![ting](.github/banner.png)

# ting-app

Native Android push Alert inbox for homelab and server monitoring, built with Kotlin, Jetpack Compose, Room, and **Bring-Your-Own-Firebase (BYOF)**—you create your own free Firebase project so pushes go straight through your credentials, with no central server or developer-held keys.

Pair with one or more [ting-server](https://github.com/dragosmiron/ting-server) instances to receive reliable, near-zero-battery push Alerts from **Gatus**, **ntfy**, **Gotify**, `curl`, and cron jobs that survive Android Doze mode without disabling battery optimization, while keeping full Alert history locally on your device.

## Why Ting

- **Private & self-hosted:** You create your own free Firebase project and import `google-services.json` at runtime—no developer-held keys or third-party notification relays.
- **Doze-reliable, ~0% battery:** Uses `data`-only, high-priority FCM pushes via Google Play Services instead of a persistent WebSocket foreground service.
- **Full local inbox:** Stores complete Alert bodies in Room (SQLite) so tapping an OS notification opens the full, scrollable Alert Detail view.
- **Multi-server ready:** Connect multiple `ting-server` instances (for example, homelab and VPS) to the same Firebase project with independent per-`server_id` heartbeat monitoring.

## Architecture

```text
Gatus / ntfy / Gotify / curl / cron  ──►  ting-server (Go)  ──►  FCM HTTP v1  ──►  ting (Android)
```

- **Protocol compatibility:** [ting-server](https://github.com/dragosmiron/ting-server) accepts native `POST /notify`, Gotify-compatible `POST /gotify/message`, and ntfy-compatible `POST`/`PUT /ntfy` (`/ntfy/{topic}`) webhooks.
- **Multiple servers:** Run multiple `ting-server` instances against one Firebase project by setting a distinct `TING_SERVER_ID` on each host.
- **Scoped auth & zero inbound ports:** Each caller uses its own bearer Token mapped to an explicit Source and Topic allowlist. Servers only need outbound HTTPS to `oauth2.googleapis.com` and `fcm.googleapis.com`—no public ingress or TLS cert is required on LAN.
- **Delivery model:** `ting-server` signs RS256 OAuth2 JWTs from your Firebase Service Account and publishes `data`-only FCM HTTP v1 payloads with `android.priority: "high"` (or `"normal"` for silent `info` Alerts).

## Firebase Setup (BYOF)

1. Create a free project in [Firebase Console](https://console.firebase.google.com/).
2. Add an **Android app** with package name `work.miron.ting`.
3. **Leave SHA-1 blank.** Multiple users can share `work.miron.ting` across separate Firebase projects as long as SHA-1 is omitted.
4. Download `google-services.json`.
5. In the same Firebase project, go to **Project Settings → Service accounts → Generate new private key** for `ting-server`.
6. Download the latest `ting-*.apk` from [Releases](https://github.com/dragosmiron/ting-app/releases/latest) and install it on your device.

## Features

- **Onboarding & Recovery:** Import `google-services.json` (or enter fields manually) or restore a Settings Backup on first launch. Requests `POST_NOTIFICATIONS` on Android 13+ after config save, enters the Inbox non-blockingly if permission is denied or `alerts` `Topic` subscription fails, and shows recovery banners with automatic foreground retry.
- **Material 3 Adaptive UI:** Light/Dark + Dynamic Color on Android 12+ (neutral fallback on older Android), semantic `Priority` accents (`urgent`, `high`, `normal`, `low`, `info`), and monospace metadata (`Source`, `Token`, `Topic`, timestamps). A dedicated `urgent` notification channel has its own vibration pattern and optional **Insistent** repeating sound and Do Not Disturb bypass.
- **Scannable Inbox & Archive:** Compact rows with `Read`/`Unread` tracking, unread count pill, search, unread/priority/`Source` filter chips, multi-select bulk triage, swipe actions with 4-second **Undo**, **Mark all read**, filtered **Archive all**, scroll preservation with **"Jump to newest"**, and OS notification tray synchronization. Alerts moved to **Archived** can be restored (as unread) or permanently deleted, with automatic 30-day archive cleanup and configurable read-only auto-prune.
- **Rich Notifications & Actions:** Grouped by `Source` with **Mark read**, **Snooze 1h**, and **Open URL** shade actions, HTTPS image previews (`BigPictureStyle`), and lock-screen redaction.
- **Quiet Hours, Mute & Snooze:** Schedule daily **Quiet Hours** (with an optional bypass for `urgent` Priority Alerts only), **Mute** a specific `Source` (temporarily or indefinitely), or **Snooze** an individual Alert with exact-alarm reminders while keeping incoming Alerts in the inbox.
- **Dedupe Key & Timestamps:** Incoming pushes with a matching `dedupe_key` update the existing Alert in place (or dismiss its notification and mark it read when `clear` is set). Alert Detail attributes **Received** (device clock, authoritative for ordering/retention), **Sent** (FCM/caller timestamp), and delivery delay.
- **Alert Detail & Deep-Linking:** Tapping an OS notification opens directly to that Alert's Detail view with selectable body, auto-linked URLs, HTTPS image previews, `Token` and `Topic` metadata, **Open URL**, **Copy**, **Share**, and **Archive**.
- **Runtime Config Swap, Backup & Watchdog:** Settings shows active `project_id`, multi-`Topic` subscriptions (`alerts` by default) with status and retry, JSON/CSV alert history export, settings backup/restore (optionally including Firebase Config), and **Setup & Health Checklist** (per-`server_id` `ting_heartbeat` watchdog status with Forget action, plus `schema_version` compatibility warnings). You can replace `Firebase Config` (keeping or clearing existing Alerts) or open system **Notification Channels**.

## Requirements

- Android 8.0+ (API 26) with Google Play Services (or microG) for FCM.

## Development & Verification

Requires JDK 17 and `ANDROID_HOME` pointing at an installed Android SDK.

```bash
./gradlew ktlintCheck detekt testDebugUnitTest lintDebug --no-daemon
./gradlew assembleDebug --no-daemon
```
