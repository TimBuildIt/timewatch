# Timewatch

Self-hosted business management, starting with offline-first time tracking.
See [CLAUDE.md](CLAUDE.md) for goals and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for design decisions.

## Current status (v0.1.0)

Android app, fully offline, no server yet:

- **Home** – Punch in / *Started at…* (punch in at an earlier time), live elapsed counter,
  Pause / Resume (break time is subtracted from worked time), Punch out / *Stopped at…*,
  totals for today / this week / this year, and today's records.
- **Records** – entries by month, grouped by day; tap to edit or delete, **+** to add a missed entry.
- **Calendar** – month grid with hours per day; tap a day to see its entries.
- **Statistics** – week / month / year totals, last 7 days, last 12 weeks, year by month.
- **Invoices** – timesheet for this/last week, this/last month, this year or a custom range;
  export as **PDF** or **CSV** via the Android share sheet.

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
