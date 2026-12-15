# Architecture decisions

## 1. Shared Kotlin Multiplatform module, native Compose UI on Android (v0.1)
Business logic (time math, validation, persistence, reports) lives in `shared/commonMain` with no
Android dependencies. The Android UI uses Jetpack Compose. When desktop/iOS work starts, screens can
move into a Compose Multiplatform module; the ViewModels are thin and only call shared code.

## 2. SQLDelight for SQLite
Type-safe SQL that works on Android, JVM desktop and iOS. Schema lives in
`shared/src/commonMain/sqldelight`. After v1 ships, schema changes **must** be `.sqm` migration files
(never edit the `CREATE TABLE` in place without a migration) so existing user data is preserved.

## 3. Data model ready for sync
- Client-generated UUID primary keys.
- All timestamps are UTC epoch milliseconds; local time is only used for display and period boundaries.
- `created_at`, `updated_at`, `deleted_at` (soft delete / tombstone) on every table.
- `pending_sync = 1` on every local write; the future sync engine uploads these and clears the flag.
- Every `time_entry` belongs to a `server_account`. Today there is a single local-only account
  ("This device", `server_url` NULL). Connecting to a company server will link that account, so
  existing entries don't move. Additional companies get additional accounts.

## 4. Entries and breaks
`time_entry` (start, nullable end while running) + `time_pause` (breaks inside an entry).
Worked time = entry span − breaks, clipped to any period, so overnight shifts split correctly across
days and DST days are 23/25 hours. Writes are validated in a transaction: no future times, end ≥ start,
no overlapping entries, at most one running entry per account.

## 5. Battery
The 1-second ticker runs only while the Home screen is visible (`WhileSubscribed`). Nothing runs in
the background; a running entry is just a row with no end time.

## 6. Reports
`ReportBuilder` + `CsvExporter` are shared. PDF uses Android's built-in `PdfDocument` (no extra
dependency). Files are written to app cache and shared with a `FileProvider`.

## 7. Clients, projects, tasks, rates (schema v2, app 0.2.0)
- `client`, `project` (optional `client_id`), `task` (shared across projects) and `rate` tables,
  all per `server_account`, soft-deleted like everything else.
- `time_entry` gained `client_id`, `project_id`, `task_id`, `rate_id` and `hourly_rate_cents`.
  The cents value is a **snapshot** taken when the rate is chosen, so editing a rate later never
  changes what past work is worth. Money is always integer cents; the currency symbol is display only.
- Selection rules live in `WorkSelection` (shared): choosing a project fills in its client and its
  default rate (project default → client default → keep current).
- Migration `migrations/1.sqm` upgrades 0.1.0 databases. `CatalogTest.migratesVersion1DatabaseWithoutLosingEntries`
  builds a v1 database from `jvmTest/resources/schema_v1.sql`, migrates it and checks it matches a fresh
  install column for column. Keep a `schema_vN.sql` snapshot for each released schema.

## 8. Device settings
Look-and-feel settings and the last-used selector values are per-device, so they are stored in
Android SharedPreferences (`SettingsStore`), not in the synced database.

## 9. Squared UI
`SquareShapes` (2 dp corners) is the Material theme's shape scale. Buttons, the FAB and segmented
buttons are given `shapes.small` explicitly because Material defaults them to pills. The bottom bar
is a small custom composable because `NavigationBar` forces a pill-shaped indicator.

## 10. Project tasks, overtime and billing status (schema v3, app 0.3.0)

Migration `2.sqm` only adds columns, so existing data is kept:

- `task.project_id`: a task now belongs to one project. Older tasks keep `NULL` and show as "Tasks for all projects". Picking a task also picks its project. Deleting a project or client soft-deletes its tasks.
- `rate.overtime_daily_minutes`, `rate.overtime_weekly_minutes`, `rate.overtime_percent`: optional overtime per rate. Either limit can be left empty. The percent defaults to 150.
- `time_entry.billing_status`: `unbilled`, `invoiced` or `paid`. The Invoices tab marks the shown entries in bulk, and the entry editor changes one entry.

Overtime is calculated when totals are shown; it is not stored. Changing a rate's overtime rules therefore also changes totals for past work. The hourly amount stays snapshotted on each entry.

## 11. Timesheet: one place for worked time and money

`shared/pay/Timesheet` turns entries into per-day pieces and works out:

- worked time, overtime and amounts
- daily and weekly overtime, counted per rate
- amounts rounded once per piece

Home, Records, Statistics and Invoices all use it, so their totals match. Weekly overtime needs the whole week, so callers load entries from the start of the week.

Two settings change how days are counted (`Periods`):

- **Start day at:** work before this time counts toward the previous day. This helps with night shifts.
- **Day split:** time is either split at the day boundary or kept on the day the timer started.

The week can start on any weekday.

## 12. Backup and restore

- **Export** copies the SQLite file to a place the user picks. It checkpoints the WAL first.
- **Import:**
  1. The chosen file is copied into the app and checked: SQLite header, required tables, and a schema version this app knows.
  2. The current database is saved to `files/backups/before-import-<time>.db`.
  3. The database is closed and the new file is moved into place.
  4. The app restarts, and older backups are migrated on open.

  If any check fails, nothing is replaced.
