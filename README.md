# Timewatch

Offline-first time tracking for contractors and small companies — the first module of a
self-hosted business management system.

Each company runs its own server; the app works fully offline and keeps its own local database.
The server and sync are planned for a later release.

## Features

| Area | What it does |
|---|---|
| **Home** | Punch in / out (or enter the time you actually started or stopped), live timer, breaks, today / week / year totals, client · project · task · rate selectors |
| **Records** | Week, month and year calendars; select any date range; filter by client, project, task and billing status; sort; edit or add entries |
| **Projects** | Clients with their projects and tasks in one tree; hourly rates with optional overtime |
| **Statistics** | Totals and charts by day, week and month |
| **Invoices** | Timesheets for any period and client, with or without amounts; PDF preview; PDF and CSV export; mark entries invoiced or paid |
| **Settings** | Theme and colors, units and formats, timer behaviour, database backup and restore |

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
