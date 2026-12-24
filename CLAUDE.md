# CLAUDE.md

## Project Overview

Build a long-term, self-hosted business management system, starting with a time-tracking application.

The architecture should support future expansion into features such as:
- Employees, companies, customers, and projects
- Time tracking and timesheets
- Expenses, receipts, and invoicing
- Equipment, materials, and weight tickets
- Financial reporting and document management

Do not build all these features upfront. Build a solid foundation and expand incrementally.

## Technology Direction

Preferred stack:

| Component | Technology |
|---|---|
| Shared application logic | Kotlin Multiplatform |
| Mobile UI | Compose Multiplatform |
| Desktop UI | Compose Multiplatform |
| Web UI | Evaluate Compose Web or React/TypeScript |
| Local database | SQLite |
| Backend | Kotlin/Ktor preferred |
| Server database | PostgreSQL |
| API | REST |

Android is the initial development priority, but the architecture must support Android, iOS, Windows, and web.

Do not force every component to use Kotlin if another technology is a better fit. Keep the backend and frontend independent.

## Architecture

Use a modular, API-first, offline-first architecture.

- Keep business logic separate from UI and platform-specific code.
- Use shared Kotlin modules for domain logic, data models, validation, and synchronization.
- All clients communicate with the backend through a documented API.
- Each client maintains its own local database.
- Each company operates an independent server installation.
- The system must be self-hostable using Docker on Linux/TrueNAS.

## Offline-First Requirements

Offline operation is fundamental.

- Core functionality must work without an internet connection.
- Use local SQLite storage as the normal source for client reads and writes.
- Time tracking must work completely offline.
- Retain historical data locally for a configurable amount of time probably the current year and a specified number of previous years
- Queue changes for synchronization when connectivity returns.
- Failed synchronization must never lose data.
- Retrying synchronization must not create duplicates.
-syncronization must be optimized to avoid draining battery when there is no internet or connection to the server

Use UUIDs generated on the client for record IDs.

Include appropriate creation, modification, and deletion metadata. Use UTC timestamps internally.

Use soft deletion/tombstones so deletions can synchronize across devices.

Plan for synchronization conflicts rather than blindly overwriting records.

## Multiple Companies and Servers

A single application installation must support multiple independent company servers.

For example, one user may work for three companies, each with its own server and database.

- Support multiple server accounts in one client.
- Each account stores its server URL, employee identity, and authentication information.
- Store credentials securely using platform facilities such as Android Keystore and iOS Keychain.
- Every local record must be associated with the correct server account.
- Data must never accidentally synchronize to another company's server.
- Allow local combined views across companies without merging their underlying data.
- Each company must be able to operate independently without a central cloud service.

## Data Design

Use a conventional relational data model with clear relationships.

Initial entities will likely include:

- ServerAccount
- Employee
- Customer
- Project
- Task
- TimeEntry

Use UUID primary keys, foreign keys, timestamps, and appropriate constraints.

Design for future expansion, but avoid premature abstractions or overly generic data models.

Important business and financial records should eventually support audit history.

## Backend

Use a versioned REST API backed by PostgreSQL.

The backend must handle:
- Authentication and authorization
- Company data isolation
- Data validation
- Synchronization
- Database migrations
- Multiple client devices

The server must independently enforce access permissions. Never rely on the client for data isolation.

The backend must be independently deployable by each company using Docker, with persistent storage and documented backup/restore procedures.

## Cross-Platform Considerations

- Prioritize Android initially.
- Keep shared logic platform-independent.
- Plan for iOS and Windows desktop support.
- Evaluate Compose Multiplatform for desktop.
- Use a separate React/TypeScript web frontend if Compose Web is not sufficiently mature.
- All platforms must use the same backend API.

A browser application may initially be sufficient for Windows access.

## Development Priorities

Build incrementally:

1. Establish the Kotlin Multiplatform project and shared architecture.
2. Implement local SQLite storage.
3. Build functional offline time tracking.
4. Add multiple server accounts and company isolation.
5. Implement the backend and PostgreSQL.
6. Implement synchronization.
7. Expand to iOS, desktop, and web.
8. Add further business management features.

Do not build the backend or complex synchronization before the basic local application works.

## Development Guidelines

- Prioritize data integrity, offline reliability, and maintainability.
- Avoid unnecessary dependencies and abstractions.
- Keep business logic out of UI components.
- Use database migrations; never casually destroy existing user data.
- Handle errors explicitly and never silently discard data.
- Document significant architectural decisions.
- Discuss major technology or architecture changes before implementing them.
- Do not overengineer hypothetical future features, but avoid choices that unnecessarily restrict future expansion.


## Saving Tokens

Use cheaper models for simpler work automatically, without being asked. This is standing permission to start subagents for it.

- **Haiku:** searching and reading many files, running builds or tests and summarizing the output, simple lookups.
- **Sonnet:** routine, well-described edits, clicking through the app on the emulator, writing docs or release notes.
- **Main model:** anything touching money, saved data, migrations or sync, hard bugs, design decisions, and the final check of what a subagent did.
- Only hand work off when it saves tokens. A subagent starts without this conversation, so do small jobs (a few tool calls) directly, and give it a short, complete brief.

## UI Rules

-Prioritize squared off elements
-Use brighter colors for buttons and things i don't like pastels
-Support material colors and things

### Lists

Every list of items (clients, rates, invoices, entries, …) follows the same layout:

- **Search and filters:** pulling the list down at its top reveals a search bar with filter/sort chips under it. The chips are styled like the calendar (Records) page's: date range, Sort, Company and multi-select chips such as Client, Project, Task and Status, with an X to clear. Each list uses the chips that make sense for it. A filter menu that lists things to pick from (clients, projects, tasks, …) has its own search box at the top; short fixed lists like Status don't. Filter menus only offer options that occur in the items being filtered (e.g. with a date range picked on the calendar, only the clients with entries in that range), narrowed by the filters before them; anything already picked stays listed so it can be unpicked. A chip row that is wider than the screen scrolls sideways; swiping a chip sideways steps through its choices only while its row fits on screen. Chips have no side arrows. The Sort chip shows the sort type and an up/down arrow: tapping the arrow flips ascending/descending, tapping the rest of the chip picks the sort type (each type starts in its usual direction, e.g. Date newest first, Name A–Z).
- **Exceptions:** Home has no search bar. On the calendar tab the search bar would sit above the calendar, so a search icon beside the Sort chip opens it instead.
- **Selection:** a long press starts selecting. Then tapping the left side of a row picks or unpicks that row, and the right side picks every row from the last one tapped to this one. A bar at the top shows the count, Select all and the list's actions. When time entries are selected, that bar also has an Invoice button.
- **Adding:** the square + button at the bottom right (FAB). It wears the Santa hat at Christmas.
- **Trees** (clients › projects › tasks): a small arrow sits right after the row's counts text, under its name, and points down while the row's details are showing; the arrow at the end of the row points down while its children are showing. Tapping the left side of a row opens its details, and the right side opens its children.
- **Tabs:** wherever a page has tabs across the top, swiping sideways also moves between them.
- **Swipeable totals:** summary boxes for a period (Statistics, Home's Today / This week / This year) can be swiped sideways to step through periods.
- **Fast scroll:** a long list shows a slider at its right edge while it scrolls. Holding it makes it bigger and shows a popup of where the top of the view is, following the list's sort (a date when sorted by date, a name, an amount); dragging it jumps through the list.
- **Paging animation:** swiping between periods (calendar weeks, months, years) works like a pager: as the current period slides away, the next one is already there sliding in with the finger. Letting go never snaps: a quick flick moves on even if it was short, a slow release moves on past a fifth of the way and otherwise glides back, and quick swipes in a row each count. This glide plays even when the phone has animations turned off. The title changes as soon as the next period is more than halfway in.
- **Delete:** every selection bar's pencil (or bar) offers Delete, always with a confirmation.
- **Dialogs:** Save always closes the dialog. If what is typed can't be saved, Save is greyed out rather than doing nothing.

**Core priorities:** Reliable data, offline operation, independent company servers, self-hosting, cross-platform support, and long-term maintainability.
