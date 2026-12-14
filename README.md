# Timewatch

Self-hosted business management, starting with offline-first time tracking.
See [CLAUDE.md](CLAUDE.md) for goals and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for design decisions.

## Current status (v0.2.0)

Android app, fully offline, no server yet:

- **Home** – Punch in / *Started at…*, live counter, Pause / Resume (break time is subtracted),
  Punch out / *Stopped at…*, today / week / year totals, today's records, and **Client, Project, Task and
  Rate selectors**. Type into any selector to add a new item on the spot (for rates type e.g. `Overtime 85`).
- **Records** – calendar at the top with **Week / Month / Year** views. Tap a day, then another day, to
  select a range (highlighted on the calendar). Filter by client / project / task and sort below it.
  Tap an entry to edit or delete it, **+** to add a missed one.
- **Projects** – manage clients, projects, tasks and rates; set default rates on clients and projects.
- **Statistics** – week / month / year totals, last 7 days, last 12 weeks, year by month.
- **Invoices** – timesheet for a period and optionally one client, with amounts; export as **PDF** or **CSV**.
- **Settings** – Timewatch colors or match the phone (Material You), light / dark, first day of week,
  currency symbol.

## Install

Download `timewatch-<version>.apk` from the GitHub **Releases** page on your phone and open it.
Android will ask you to allow installing from that source the first time.

## Project layout

| Module | Contents |
|---|---|
| `shared/` | Kotlin Multiplatform: domain model, time calculations, SQLite schema (SQLDelight), repositories, report building. Android + JVM targets; iOS to follow. |
| `androidApp/` | Jetpack Compose UI for Android. |

## Building

Requirements: JDK 17 and the Android SDK (platform 35). Put `sdk.dir=...` in `local.properties`.

```
./gradlew :shared:jvmTest              # unit + database tests
./gradlew :androidApp:assembleDebug    # debug APK
./gradlew :androidApp:assembleRelease  # signed release APK (needs keystore.properties)
```

### Release signing

Release builds are signed with the key referenced by `keystore.properties` (git-ignored):

```
storeFile=keystore/timewatch-release.jks
storePassword=...
keyAlias=timewatch
keyPassword=...
```

**Back up `keystore/` and `keystore.properties` somewhere safe.** Android only installs an update
if it is signed with the same key; losing it means users must uninstall (and lose local data) to upgrade.
