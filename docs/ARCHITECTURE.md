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

Overtime is calculated when totals are shown, from the copy of the rule stored on each entry (schema v4, see section 13).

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

## 13. Schema v4: rates are copied onto entries, paid work is locked

Migration `3.sqm`, additive only.

- **Rate copies.** An entry stores a copy of its rate: the hourly amount and the overtime rule (`overtime_*` columns). Editing a rate changes new work only. The rate dialog can also apply the change to existing entries ("Also apply to existing entries"). Even then, paid entries are skipped. The migration copied each rate's current overtime rule onto its existing entries, so nothing changes on upgrade.
- **Paid amounts are locked.** When an entry is marked paid, its amount at that moment (with overtime) is stored in `locked_amount_cents`. `Timesheet` uses the stored amount for paid entries, so later edits elsewhere in the week cannot change what paid work is worth. Marking the entry anything other than paid clears the lock. Editing a paid entry on purpose re-locks it at its new value.
- **Break time.** `break_minutes` is break time typed into the editor. It adds to the timer breaks (`time_pause`). Worked time subtracts both. Saving a different total break in the editor replaces the timer breaks with the typed value. Over several days, the typed break is spread over the entry by time.
- **Invoices.** The `invoice` table keeps the invoice history: number, client, date, period, hours, total and status (invoiced or paid). Entries point at their invoice with `time_entry.invoice_id`.
  - Creating an invoice marks its entries invoiced.
  - Marking it paid marks its entries paid and locks their amounts.
  - Deleting it is a soft delete. Its unpaid entries go back to not invoiced.
- **Import keys.** `import_key` on entries and invoices records where an imported row came from, so importing the same file twice adds nothing.

## 14. Importing Time Tracker backups

`shared/importer` reads backups of the "Time Tracker" Android app (`timetracker_*.db`, an SQLite file with `TIMES`, `CLIENT`, `PROJECT` and `INVOICE` tables).

Mapping:

| Time Tracker | Timewatch |
|---|---|
| `CLIENT` | Client, matched by name |
| `PROJECT` | Project under its client, matched by name |
| `PROJECT.price` | Default rate, matched by amount |
| `TIMES.date1` / `date2` | Start and end; local times in the phone's time zone |
| `TIMES.breaks` | `break_minutes` |
| `TIMES.notes` + `remark` | Note |
| `TIMES.amountPerhour` | Rate copy |
| `TIMES.status` | 0 means not invoiced, 3 means paid, other values mean invoiced |
| `INVOICE` + `INVOICE_TIME` | Invoices and their entries |

An invoice counts as paid when its payments cover its total. Its entries are then paid, with their stored amount locked.

Before the import, the app saves the current database to `files/backups`. The whole import runs in one transaction.

Not imported: expenses, mileage, tags and overtime tables (the sample file has none), and invoice tax and discount fields. The invoice keeps its stored total.

## 15. Wipe

Settings › Backup › Wipe database asks twice. It then saves a copy to `files/backups/before-wipe-<time>.db`, hard-deletes every record (accounts stay) and restarts the app. This is the one place rows are hard-deleted. There is no server yet, so no tombstones are needed for sync.

## 16. Schema v5: mileage and invoice payments (app 0.5.0)

Migration `4.sqm` is additive:

- **`mileage_rate` table:** name and `mills_per_mile`. A mill is a tenth of a cent, so the IRS rate of 72.5¢ is stored exactly as 725.
- **`time_entry` columns:**
  - `mileage_tenths`: miles in tenths of a mile.
  - `mileage_rate_id`: the mileage rate chosen.
  - `mills_per_mile`: a copy of that rate.

  Mileage rates follow the same rule as hourly rates: a change applies to new entries only, unless the user ticks "Also apply to existing entries", and paid entries never change.
- **`invoice` columns:** `check_number`, `paid_note` and `paid_on`. They are filled in when an invoice is marked paid and cleared when it is marked not paid.

`Timesheet` adds an entry's mileage to the amount of its first working day. Totals, invoices and locked paid amounts therefore include mileage without a separate code path.

## 17. Schema v6: line items and tax (app 0.6.0)

Migration `5.sqm` is additive:

- **`tax_rate` table:** name and `percent_thousandths` (6.25% is 6250, so rates like 6.875% are exact).
- **`invoice_item` table:** extra invoice lines such as parts and materials. Each has a description, `quantity_thousandths`, `unit_cents`, `markup_thousandths`, a taxable flag and the `amount_cents` it came to. Amount = quantity × unit price, rounded to the cent, plus the markup, rounded once more.
- **`invoice` columns:** `items_cents`, `tax_rate_id`, `tax_percent_thousandths` (a copy of the rate when the invoice was made) and `tax_cents`. `total_cents` now includes items and tax. Old invoices have none, so their totals don't change.

Tax is charged only on line items ticked taxable. Changing or deleting a tax rate never changes invoices already made.

Other changes in 0.6.0, with no schema change:

- **Entry times:** entries may be in the future (planned work); only a running timer can't start in the future. Overlapping entries can be saved after a warning. The repository still refuses overlaps unless the caller passes `allowOverlap`.
- **Billing status:** it is no longer set from the entry editor; it comes from invoices. The Records selection menu, swipe actions and the "modify all / not invoiced only" prompt still allow bulk changes.
- **Running-timer notification:** `TimerNotifier` watches the running entry (`observeRunning`) and only reposts the notification when the entry changes. The system's chronometer counts the time worked, so the app isn't woken every second.

## 18. Schema v7: client contact details and invoice settings (app 0.7.0)

Migration `6.sqm` adds `address`, `phone`, `email` and `notes` to `client` (all default to empty text, so nothing existing changes). The shared model holds them as `ContactInfo`. Address, phone and email print under "Bill to" on invoices.

(Until 1.2.0; the template now belongs to each company, see section 31.) Invoice settings live in app settings, not the database, because they belong to this install rather than to a company's synced data:

- **Columns:** `InvoiceColumn` (shared `report` package) lists every column the PDF can print. Settings store the order and visibility as one string such as `Date,Time,-Client,…` ("-" means hidden), so new columns can be added later without losing the user's order. `ExportOptions.shownColumns` drops money columns when amounts are hidden. Notes print on a line under each entry instead of in a column.
- **Business details and logo:** name, address, phone and email are settings. The logo is copied into app storage (`files/invoice_logo.png`), shrunk to 400 px, so the invoice doesn't depend on the original picture staying where it was.
- An entry that ends on a later day shows its end time as `02:00 (17)`, with the day of the month, in lists and on invoices.

Other changes in 0.7.0, with no schema change: line items are edited in place (swipe right to copy, left to delete); half-typed items are kept in the screen until they are complete and only complete items go on the invoice. The notification uses a custom layout with icon buttons for Pause/Resume, Stop and Stop & edit. Stop & edit opens `MainActivity` with `ACTION_STOP_EDIT`, which stops the timer and opens the entry editor. Pickers start with a search box and a + button instead of an "Add new" entry. Statistics has All and Custom periods.

## 19. Companies (app 0.8.0, no schema change)

A company is a `server_account` row. Every client, project, task, rate, entry and invoice already carried its `account_id`, so companies needed no new tables. They are not separate database files: one file keeps backups, restores and the existing migrations simple, and the account id already keeps the data apart (the future sync sends each account's rows only to that account's server).

- **Active company** (chosen on Home, stored in settings): where the timer and new entries on Home go. Switching is refused while a timer runs, so there is never more than one running entry. The notification and its buttons still look across every company.
- **Shown companies:** a company can be hidden (a device setting) and then appears nowhere. At least one stays visible.
- **Company filter** (Records, Statistics, Invoices, Clients, New invoice): one shared setting. "All companies" combines the shown companies on the screens that only read (Records, Statistics, the invoice list). Their catalogs are merged with `mergeCatalogs` only for looking things up by id, which is safe because ids are UUIDs. Overtime is counted per rate, and rates belong to one company, so combining entries doesn't change overtime.
- **Working company** (the filter, or the active company when the filter is All): screens that change one company's data use it (Clients, New invoice, new entries on Records). An existing entry is always edited with its own company's clients, projects and rates. Bulk edits of client, project or rate need all the chosen entries to be from one company.
- **Removing a company** marks the account deleted (a tombstone). Its rows stay in the file and in backups. The last company, or one with a running timer, can't be removed.

## 20. App 0.9.0 notes

- **Durations** show as `7h 05m` in the app and PDF. CSV keeps `7:05` (`formatClockHm`) because spreadsheets read it as a time.
- **Tabs** stay composed once opened and are only hidden (measured, not placed), so each keeps its plain `remember` state. Back handlers inside a tab check `LocalTabShown`.
- **Release notes** live in `androidApp/src/main/assets/release_notes.md` (newest first, `## version` then `- ` lines). Add the new version's section with each release. The app shows it once after an update. A fresh install only records the version, and an update from before 0.9.0 is detected by the package's install and update times.

## 21. 0.11.0: client rates, tax on time, PDF layout, update check

Migration `7.sqm` is additive:

- **Client rates.** `rate.client_id` marks a client's own rate. It is a normal rate row, so entries copy it and overtime is counted the same way. It is edited in the client dialog, and `Catalog.activeRates` (the rates list) leaves it out. `Catalog.ratesFor(clientId)` offers it first in pickers for that client's work. Its Default switch makes it the client's `default_rate_id`.
- **Tax on time.** `invoice.tax_on_time`. When it is set, `InvoiceExtras.taxableCents` includes `timeCents`, the time amount. `InvoiceRepository.create` sets `timeCents` from the invoice's own total, so the stored tax can't drift from it.
- **PDF.** Number and date columns are measured to fit their widest value. Client, project and task share the rest and wrap to 3 lines. If the columns can't fit, the text shrinks (to 55% at least). Exports use Letter in US-style locales and A4 elsewhere. Printing redraws the PDF for the printer's media size in `onLayout`. With amounts hidden, the document is titled "Report" and has no "Bill to:".
- **Update check.** `UpdateCheck` reads GitHub's `releases/latest` when the app opens, at most once a day. It runs only while the setting is on, and nothing is retried in the background. This is the only network use, and the reason for the `INTERNET` permission.

## 22. 0.12.0: invoice deletion, chart coloring (no schema change)

- **Deleting an invoice** now sends every entry on it back to unbilled, paid ones too, and unlocks their amounts. A deleted invoice can't be the record of a payment. Its paid details (check number, date, note) can be changed afterwards with `InvoiceRepository.updatePayment`, which leaves the entries alone.
- **Per-client totals.** `Timesheet.clientTotals` and `dayClientTotals` add up worked time and money per client from the same pieces as the status totals, so overtime and locked amounts match. `chartParts` (app) turns them into a bar's or a calendar day's colored parts. The parts are split by hours or by dollars, and the dollar split includes invoice line items on the statistics bars. Colors come from `ClientPalette.assign`, in order of hours. On Statistics that order is the period's client rings, then other clients in the charts. On the calendar it is the visible period.
- **Network blocked.** Android and some ROMs (e.g. GrapheneOS's Network permission) can keep an app off the network, and that looks like being offline. `UpdateCheck.failureMessage` uses `ACCESS_NETWORK_STATE` to see whether the phone itself is online. When it is and the lookup still fails, or the error says permission denied, it says the app isn't allowed and offers the app settings page.

## 23. 0.13.0: archive, combine / convert, invoice sections

Migration `8.sqm` is additive. It adds `archived` to client, project and task, and `group_by` to invoice.

- **Archive.** Archived items stay in the catalog, records, totals and reports. Only the Home screen's pickers leave them out (`WorkSelectors(hideArchived = true)`).
- **Combine / convert** (`CatalogRepository.combine` / `convert`, one transaction each). Everything works through one helper, `Reshape.relocate(item, placement)`. It takes the names *below* the item for each of its own projects / tasks and for each of its entries, e.g. `[project, task]` for a client. A `Placement` then turns those names into (client, project, task) at the new spot, creating or reusing items by name. Converting up or down one level moves everything with it. A level that no longer fits is kept in the task name, joined with " – " (e.g. "Kitchen – Framing"). Entries move with `moveWork`, which leaves their rate, amounts, billing status and invoice alone. A combined client's invoices move to the kept client. The kept client takes the folded client's own rate (and default) only if it has none. The old items are soft-deleted, so the change syncs like any other edit.
- **Invoice sections.** `ExportOptions.groupBy` and `TimeReport.groups()` split the rows by day / week (using the work-week start) / month / client / project / task. The PDF draws a heading and a subtotal line for each group. The choice is saved on the invoice so reprinting it matches. CSV export is unchanged.

## 24. 0.13.1: seasonal themes

`Seasons.christmasStart(year)` (shared) gives the first Sunday of Advent, the 4th Sunday before Dec 25. `isChristmas(date)` is true from then through Dec 31. `TimewatchTheme` checks the local date when it composes. If the `holidayThemes` setting is on (the default), it swaps in the Christmas color scheme, which overrides app or phone colors. It also provides `LocalHoliday`, so `BottomBar` can draw `ChristmasLights`. The lights are a static Canvas, so there's no animation cost.

## 25. 0.14.0: reports numbered, invoice note, list sort and filter

- **Reports** are still invoices with `showAmounts = false`. They share the invoice number series, and the PDF heading and file name call them "Report".
- **Invoice note** (`paid_note`) belongs to the invoice whether it's paid or not. `InvoiceRepository.setNote` edits it, and un-paying keeps it. No schema change.
- **Invoices tab sort and filter** are UI-only (`InvoiceSort`, `InvoiceFilter` in InvoicesScreen) and are not saved.
- **Christmas extras** read `LocalHoliday`: `MangerIcon`, `SantaHat` (used by `AddFab` and Punch in), and a red selection box in the calendar with a white inner line so it shows on red days. Every "+" button now goes through `components/AddFab`.

## 26. 0.15.0: rates on every level, one list layout, export by company

- **Item rates (migration 9).** Client, project and task each have `rate_mode` (Off / List / Own), `list_rate_id` and `default_rate_id`. Own rates live in `rate` with `client_id` / `project_id` / `task_id` set, so they stay off the Rates list. Both choices are kept, and the mode only says which one applies. `default_rate_id` stays the effective rate, so older code and synced data still read it. The most specific rate wins: task, then project, then client (`Catalog.defaultRateFor`).
- **Applying a rate to existing entries** goes by billing status (not invoiced / invoiced / all). From a client or project it reaches the entries in the projects and tasks under it (`CatalogRepository.applyItemRate`). Invoices that already exist keep their stored totals.
- **Lists.** `ListTools.kt` provides `ListSelection` (left side picks one row, right side picks a range over the order shown), `sideClickable`, `pullToReveal` (a nested-scroll connection that shows the search panel when the list is pulled down at its top) and `ListToolsPanel`. The rules are in CLAUDE.md › Lists.
- **Invoice from selected entries.** `AppContainer.invoiceRequests` carries the picked entry ids to the Invoices tab, which opens the builder limited to them. If the entries belong to another company, that company becomes the working one first. Entries from more than one company are refused.
- **Export company** copies the database, deletes every other company's rows (by `account_id`; pauses through their entries), then vacuums. The result is an ordinary Timewatch backup. **Import** detects the file type: a Timewatch backup replaces the data, and a Time Tracker backup is merged. Android gives apps no way to search the phone for other apps' files, so the user picks the file.
- **Launcher icon.** Two activity-aliases (`LauncherDefault` green, `LauncherChristmas` red with a hat) target MainActivity. `LauncherIcon.update` enables one when the app goes to the background. Some launchers drop a home-screen shortcut when its alias changes.

## 27. 1.0.0-rc1: fast scroll, sliding calendar, year-to-date client totals

- **Fast scroll.** `components/FastScroller` sits over a `LazyColumn` in the same Box and reads its `LazyListState`. Positions go by pixels: it remembers the height of each line it has seen and uses the average for the rest, so a tall header doesn't make the thumb jump. It shows while the list scrolls (when the content is at least 1.5 screens tall) and fades 1.5 s after. Holding the strip at the right edge enlarges the thumb and moves the list with `scrollToItem`. The popup text comes from a per-list function from item key to label, built from the list's current sort. Lines without a label (headers, the search panel) are skipped.
- **Calendar paging.** The calendar is a `HorizontalPager` with a large page count that always rests on its middle page. The neighbouring periods are composed and loaded, so they slide in with the finger. When a swipe settles on another page, the anchor date moves by that many periods and the pager jumps back to the middle; that page shows the same period, so nothing visibly changes. The pager uses a soft, non-bouncy spring (stiffness 100) for the release, so letting go glides into place, and the title follows `currentPage` rather than the settled page.
- **Chip rows** (`ChipRow`) scroll sideways when too wide. A chip's swipe-to-change (`swipeAdjust` in `FilterMenuChip`) is turned off through `LocalChipRowScrolls` while its row has to scroll, so a sideways drag there always scrolls the row. Clients' chips were shortened ("Status", "Totals: YTD") so that row fits on a normal phone.
- **Sort = type + direction.** Each list's sort enum is just the type (Records: Date, Length, Client; Invoices: Date, Number, Client, Amount, Status; Clients: Name, Hours, Billed, Unpaid; rates: Amount, Name), each with the direction it starts in, plus a saved `descending` flag. `SortChip` shows the arrow and flips the flag; picking a type resets the flag to that type's starting direction. Filter chips lost their trailing arrows to save width.
- **Month view is always six weeks** (trial), so months don't change height while paging. Days of the neighbouring months are faded. A left column shows each week's number (ISO rule: the week its Thursday falls in, so it works with any first day of the week) and its hours and amount. **Year view** shows each month's hours and amount beside its name.
- **Year-to-date totals** on the Clients tab (`rememberCatalogStats(yearToDate = true)`) count this year's entries and invoices plus anything still unpaid from earlier years. Overtime is still worked out over all entries, so a week that spans New Year keeps its overtime.
- **Archived filter** is a Status menu with two checkboxes, Normal (on by default) and Archived. **Totals** default to this year. Archived items are hidden by default.
- **Version comparison** for the update check orders pre-releases before their release: 1.0.0-rc1 < 1.0.0-rc2 < 1.0.0.

## 28. After 1.0.0-rc3: calendar release, ultra black, snow

- **Calendar release** (`rememberPeriodFling`). The pager uses its own fling: a flick faster than 150 dp/s moves one period in its direction however short it was; a slow release moves on once it is a fifth of the way over and otherwise goes back. Either way it glides there with a spring that starts at the finger's speed, so nothing snaps. A swipe that cuts a glide short counts from where that glide was headed, so quick swipes in a row each move one period. Recentering (moving the anchor and jumping back to the middle page) waits until no swipe or glide is under way, and is done in one step with `requestScrollToPage`, so it can never cancel a swipe or show a frame of the wrong month. The title follows the pager from the header line only, so a swipe doesn't recompose the whole screen.
- **Records sort** has Amount (largest first).
- **Statistics** boxes are outlined and square on the page background instead of lighter filled cards.
- **Ultra black** (Appearance › Theme): a checkbox that puts dark mode, including Follow phone and the Christmas and Material You colors, on true black. Raised surfaces are only just lifted off black.
- **Snow** at Christmas: a dozen small flakes drift over the whole app, tab bar included (drawn only, never touchable, paused in the background), and a low drift of snow sits along the bottom of the tab bar.
- **Phone calendar events** (`PhoneCalendar.kt`). Read-only from Android's shared calendar store (`CalendarContract.Instances`, so repeating events come out as one row per occurrence), with the `READ_CALENDAR` permission asked for only when the user turns it on from the calendar icon beside Status. The first visit to the calendar opens that icon's menu once on its own (`calendarOffered`), so people find it; after that it only opens when tapped. Nothing is copied into Timewatch's database or synced to a company server. The icon's menu ticks which calendars show; the unticked ones are kept in settings by the phone's calendar id, so new calendars show by default. Each day cell shows one bar per event in the calendar's color with as much of the name as fits, as many as fit under the day's hours, then "+N"; the year view's tiny cells only get a colored line. Tapping still selects days; the selected days' events are listed in full (name, time, calendar, place) above their entries. For a range they start folded under a "Calendar · N events" heading (the entries are usually what matters then); a single day starts open. The calendar reloads when the phone's calendar changes.
- **Multi-day events** keep one row ("lane") for the whole week on every day they cover, so their bars join into one continuous bar across the gaps between days; the name shows at the start and again at the start of each week row. A day too short for all the week's rows stacks its own events instead.
- **The calendar's glide ignores the phone's animation setting** (`NormalSpeed`, a `MotionDurationScale` of 1, around the release glide and the arrow buttons). With Remove animations on, Compose finishes every animation instantly, so the calendar jumped to the next period the moment the finger lifted. The glide finishes the user's own swipe, so it isn't the kind of decoration that setting is meant to remove. Every other animation still follows the setting.
- **Snow piles up** (`SnowPile`): the tab bar's drift and a lumpy cap on each Santa hat grow from nothing to full over about 20 minutes of the app being on screen, in 100 whole steps (and whole pixels) so a thin pile doesn't shimmer from being redrawn at a slightly different fraction of a pixel every frame. The amount lives only in memory, so it starts again from nothing when the app is cleared from recent apps.

## 29. 1.1.0: invoice editing, discounts and payments

- **Schema v11** (`migrations/10.sqm`): `invoice.adjust_cents` and the `invoice_payment` table (UUID, account, invoice, date, amount, check number, note, soft delete). The migration gives every invoice already marked paid one payment for its whole total (keeping its date and check number), and moves the note kept in `paid_note` to the invoice's own `note`.
- **Paid is derived from payments.** `InvoiceRepository.refreshPaid` marks an invoice paid once it has a payment and the payments reach `total_cents`; when that flips, its entries follow (paid and locked, or back to invoiced). `status` stays on the row so older code and sync keep working. Bulk Mark paid records one payment for what is still owed; Mark unpaid removes the payments (with a confirmation).
- **Editing** reuses the invoice builder (`InvoiceEdit`): it starts with the invoice's own entries ("Only the N entries on this invoice"), items, tax, discount, note and date, in the invoice's own company. Entries taken off go back to not invoiced; entries added follow the invoice's status. While the entries are unchanged the saved time amount is kept, because imported invoices can have entries without rates; changing them works the amount out again.
- **Discount**: stored as cents in `adjust_cents` (negative takes off) and included in `total_cents`. The editor shows a Discount % box and the Invoice total box tied together; whichever is typed last is kept as items change. PDF, CSV and the details show "Discount 0.25%" (an increase shows as "Adjustment"). The PDF and CSV take the time amount from `InvoiceExtras.timeCents`, the invoice's own, not from the entries' rates.
- Opened invoices fold their PDF preview and entries under headings (PDF first), closed by default.

## 30. 1.1.1: audit fixes

- **Invoices bill whole entries.** `ReportBuilder.build(wholeEntries = true)` puts an entry on the day it starts and counts all of it, because linking an entry marks the whole entry invoiced. Statistics and the calendar still split work at midnight. Running entries are filtered out before the total is added up.
- **A saved invoice's time amount wins** (`Invoice.timeCents`). Its PDF rows are worked out from the entries together with the rest of their weeks (for weekly overtime), but the total is the saved one. When the two differ the invoice says so, and the editor offers the recalculated amount; it never changes by itself.
- **Combining and converting** (`Reshape.carrySettings`): an item created for the move takes over the default rate, own rate (`rate.moveOwner`) and archived state of the item it replaces. An item that was already there keeps its own.
- **Overlap checks for a running entry** go up to now rather than forever, so planned entries don't block the timer.
- **Safety copies** (`files/backups`) are listed under Backup & restore, trimmed to the newest 10 after each new one is written, and left out of Android's cloud backup (25 MB limit).
- **Replayed intents.** `MainActivity` ignores its launch intent when Android recreates it or opens it from recent apps, so an old Stop & edit can't stop a newer timer.

## 31. 1.2.0: an invoice template per company

- **Schema v12** (`migrations/11.sqm`): `invoice_template`, one row per company (its key is the account id, so two devices can't make two). It holds the name, address, phone, email, logo (a PNG of at most 400 px, in the row itself), logo position and columns. It is company data: it is in backups, only the exported companies' templates go into a company export, and it can sync with its company later. Wipe keeps it, as it keeps companies.
- **Companies from before** shared one template in app settings, which SQL can't read. `InvoiceTemplateRepository.fillMissing` runs when the app starts and copies it to every company without a template (also after restoring an older backup), so nobody's invoices change until edited. The old settings are kept and no longer written. A new company starts with only its own name.
- A PDF always uses the template of the invoice's own company. Changing a template also changes how older invoices of that company print, as before.
- "Ask before creating an invoice" is still a device setting.
