# AlarmClock

A feature-rich Android alarm clock app with Chinese holiday awareness.

*[中文版](README.md)*

## Repository Layout

```
AlarmClock/
├── Android/     Android version (Kotlin + Compose, working)
└── HarmonyOS/   HarmonyOS NEXT version (project skeleton only)
```

## Tech Stack

- Kotlin + Jetpack Compose + Material 3
- Room Database + KSP
- MVVM Architecture

## Features

- Create / edit / delete alarms, with an optional "delete after ringing"
- Flexible multi-condition repeat rules (workday, holiday, N days before holiday, day of week, shift work, with ring/not-ring and AND/OR logic)
- Chinese holiday awareness (online sync + weekend fallback)
- Pre-alarm notification 30 minutes ahead, with a "cancel this alarm" action
- Ringing screen: quick snooze (1/5/10/20 min plus the alarm's own length), volume-key snooze, auto-snooze when the countdown expires, auto-dismiss after 3 snoozes
- Gradual volume increase (toggleable)
- Snooze (configurable duration, per alarm)
- Vibration toggle
- Theme switching (System / Light / Dark)
- Batch enable / disable all alarms
- Auto-restore schedules on boot, on app update, and at every app launch

## Permissions

| Permission | Purpose |
|---|---|
| Exact Alarm `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` | Trigger alarms precisely, without system power-saving delays |
| Notifications `POST_NOTIFICATIONS` | Ringing, pre-alarm and snooze alerts; heads-up must be allowed to show on the lock screen |
| Full-screen intent `USE_FULL_SCREEN_INTENT` | Bring up the ringing screen directly |
| Foreground service `FOREGROUND_SERVICE(_SPECIAL_USE)` | Keep the ringtone playing while the alarm rings |
| Vibration `VIBRATE` | Vibrate while ringing |
| Boot Completed `RECEIVE_BOOT_COMPLETED` | Restore alarm schedules after reboot or app update |
| Wake lock `WAKE_LOCK` | Keep the screen awake while ringing |
| Ignore battery optimizations `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Prompt the user to whitelist the app so OEM background cleaners cannot silently kill alarms |
| Network `INTERNET` | Sync holiday data |

## Holiday Data Sources

Holiday data is synced from online APIs. The app automatically checks data integrity on startup, and users can also manually trigger sync from Settings.

### Sync Strategy

```
App startup / Manual trigger
    │
    ├── 1. holiday-cn (jsDelivr CDN)
    │      https://cdn.jsdelivr.net/gh/NateScarlet/holiday-cn@master/{year}.json
    │      Format: { days: [{ date, isOffDay, name }] }
    │
    └── 2. apisbo.com (fallback)
           https://api.apisbo.com/holidays/year/{year}
           Format: { code, msg, data: [{ date, name, type }] }
```

### Sync Scope

Each sync fetches data for the current year and the following year.

### Fallback

When all APIs are unavailable, the app falls back to a weekend-based heuristic:
- Monday to Friday → workday
- Saturday, Sunday → rest day

> **Note**: The fallback mode cannot identify statutory holiday adjustments (e.g., makeup workdays on weekends, weekday holidays).

### Data Source Attribution

- [holiday-cn](https://github.com/NateScarlet/holiday-cn): Open-source Chinese holiday dataset, data sourced from State Council announcements
- [apisbo.com](https://apisbo.com/docs/holidays/year/): Free API service platform

Holiday data is obtained from third-party public APIs. Accuracy depends on each source's update timeliness. This app does not store, cache, or modify any third-party data.

**If there is any infringement, please contact me for removal.**

## Disclaimer

The holiday information and holiday-based alarm scheduling features provided by this app are for reference only. Holiday schedules are subject to official announcements by the State Council. The developer assumes no responsibility for alarms failing to trigger or triggering incorrectly due to inaccurate holiday data, API unavailability, network failures, or other reasons. Do not rely on this app as your sole reminder tool — for important schedules, set multiple alarms or use other confirmation methods.

## Build

| Requirement | Version |
|---|---|
| JDK | 17 |
| Android SDK | compileSdk 35 |
| Minimum runtime | Android 8.0 (API 26) |

```bash
cd Android
./gradlew assembleDebug
```

APK output: `Android/app/build/outputs/apk/debug/`. A timestamped copy named `AlarmClock_debug_<yyyyMMdd_HHmmss>.apk` is placed alongside it so builds stay distinguishable.

The HarmonyOS version requires DevEco Studio — see [`HarmonyOS/README.md`](HarmonyOS/README.md).

## License

This project is open-sourced under the [MIT License](LICENSE).
