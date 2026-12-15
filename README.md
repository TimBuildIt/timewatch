# Timewatch

Offline-first time tracking for contractors and small companies — the first module of a
self-hosted business management system.

Each company runs its own server; the app works fully offline and keeps its own local database.
The server and sync are planned for a later release.

## Features

| Area | What it does |
|---|---|
| **Home** | Punch in / out (or enter the time you actually started or stopped), punch out & edit, live timer, breaks, today / week / year totals, today's records by client with swipe actions; a notification with Pause and Stop while the timer runs |
| **Records** | Week, month and year calendars colored by paid, invoiced and not invoiced; any date range or all records; filters; long-press to select several entries and change status, client, project or rate, or delete them; future and overlapping entries (with a warning) |
| **Clients** | Hours, dollars, paid and unpaid invoices for every client, project and task; effective hourly rate and miles; hourly rates with optional overtime; mileage rates; tax rates |
| **Statistics** | Hours and dollars per period, effective hourly rate, paid and unpaid totals, client share rings, charts colored by paid (overtime in blue), invoiced and not invoiced |
| **Invoices** | Invoice history with paid status, check number and note; new invoices for all time or a date range, by client, project, task and status, with line items (quantity, price, markup, taxable) and tax; PDF preview; PDF and CSV export; printing |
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
