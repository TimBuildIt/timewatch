# Timewatch

Offline-first time tracking for contractors and small companies — the first module of a
self-hosted business management system.

Each company runs its own server; the app works fully offline and keeps its own local database.
The server and sync are planned for a later release.

## Features

| Area | What it does |
|---|---|
| **Home** | Punch in / out (or enter the time you actually started or stopped), live timer, breaks, today / week / year totals, today's records by client |
| **Records** | Week, month and year calendars; any date range; filters; long-press to select several entries and change status, client, project or rate, or delete them |
| **Clients** | Each client's hours, earnings, invoices and effective hourly rate, with its projects and tasks; hourly rates with optional overtime |
| **Statistics** | Totals and charts by day, week and month, colored by paid, invoiced and not invoiced |
| **Invoices** | Invoice history with paid status; new invoices for any period and client, with or without amounts or notes; PDF preview; PDF and CSV export |
| **Settings** | Theme and colors, units and formats, timer behaviour, backup and restore, import from Time Tracker, wipe |

## Install

Download the latest `timewatch-<version>.apk` from
[Releases](https://github.com/TimBuildIt/timewatch/releases) on your Android phone (Android 8.0 or newer) and open it.
Updates install over the previous version and keep your data.

## Development

| Module | Contents |
|---|---|
| `shared/` | Kotlin Multiplatform: domain model, time and pay calculations, SQLite schema and migrations (SQLDelight), repositories, reports |
| `androidApp/` | Jetpack Compose Android app |

Requirements: JDK 17 and the Android SDK (platform 35).

```
./gradlew :shared:jvmTest              # unit and database tests
./gradlew :androidApp:assembleDebug    # debug APK
```

Design decisions are recorded in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## License

MIT — see [LICENSE](LICENSE).
