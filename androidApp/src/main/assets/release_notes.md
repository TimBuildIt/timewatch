## 1.2.0
- Invoices: each company has its own invoice template (name, address, phone, email, logo and columns). Pick the company in Settings › Invoices. Your current details are copied to every company you have, so check each one
- Invoice templates are now part of backups, so they come along to a new phone

## 1.1.1
- Invoices: a running timer no longer adds its pay to a new invoice, and an entry that runs past midnight is billed in full
- Invoices: the PDF always shows the invoice's own total. If its entries were edited since, the opened invoice says so and Edit offers the new amount. Weekly overtime no longer drops off a saved invoice's PDF, and the PDF made while editing prints the invoice date
- Invoices: typed line items, tax and discount stay when the phone is turned. Search also finds payment check numbers and notes. A tax rate added while editing goes to that invoice's company
- Timer: you can punch in when there are entries planned for later, reopening the app from recent apps never stops a running timer, and punching out on a break works after the start time was changed
- Timer: an entry marked paid while it runs gets its full pay when it stops. A company can't be hidden while its timer runs
- Just after midnight, "Stopped at" 11 PM means last night
- Combining or converting clients, projects and tasks keeps their default rates and archived state. Home no longer offers a deleted or combined client for new time
- Statistics takes invoice discounts into account, and the Clients tab counts part payments as paid
- Settings › Backup & restore lists the safety copies made before an import, restore or wipe, and can restore them. The newest 10 are kept
- Fixed: Wipe database failed when a project or task had its own rate; a new rate could be missing from the list; Save is greyed out for a blank name or an entry that ends before it starts

## 1.1.0
- Invoices can be edited: tap Edit on an opened invoice to change its entries, line items, tax, note, date or number
- Discount: a Discount % box and the Invoice total box update each other, so you can take a percentage off or type a round total. The PDF shows it as a discount line
- Payments: record each payment with its amount, date, check number and note. All fills in what is still owed. An invoice is marked paid only once its payments add up to the total, and shows what is due until then
- Each invoice has its own note, separate from payment notes, which can be set when it is made
- An opened invoice folds its PDF preview and its entries under headings, PDF first
- Invoices already marked paid keep their date and check number as one payment

## 1.0.2
- Punching out while on a break ends the entry when the break started, so a break left running overnight no longer adds hours of break

## 1.0.1
- Clients tab: the small arrow under a name points down while that row's details are open; the arrow at the end of the row points down while its projects or tasks are showing. Tasks get the small arrow too

## 1.0.0
- Timewatch 1.0: offline time tracking with clients, projects, tasks and rates, a calendar of your hours, statistics and invoices, all kept on your phone
- Picking a date range on the calendar folds that range's phone calendar events under a "Calendar · N events" heading; tap it to open them (a single day still shows them)
- Christmas: the snow on the tab bar and the hats builds up more slowly (about 20 minutes) and no longer flickers while it's thin

## 1.0.0-rc5
- Calendar events that last several days show as one continuous bar across their days
- The calendar slides smoothly after you let go even when the phone has animations turned off
- The first visit to the calendar offers to show your phone's calendar events
- Home has the + button for adding an entry by hand
- Christmas: the snow on the tab bar builds up slowly while the app is open, and a little settles on the Santa hats

## 1.0.0-rc4
- Phone calendar events on the calendar: each shows as a bar in its calendar's color, with "+N" when a day has more than fit. Tap the calendar icon beside Status to turn it on and pick which calendars show. Selected days list their events in full. Events are only read, never saved or sent anywhere
- Calendar swiping: a quick flick moves on even if it was short, a slow swipe that doesn't go far enough glides back, and quick swipes in a row each count
- Records: sort by Amount
- Statistics: outlined boxes on the plain background instead of lighter cards
- Ultra black: a checkbox under Appearance › Theme for true black dark mode (works with Follow phone)
- Christmas: a little snow, with some piled along the bottom of the tab bar

## 1.0.0-rc3
- Calendar (trial): the month view always shows 6 weeks, with faded days from the months either side, and each week's number, hours and amount on the left
- Year view: each month's hours and amount beside its name
- Calendar: letting go mid-swipe glides the rest of the way, and the title changes as the next period slides in
- Sort chips: tap the arrow to flip between ascending and descending, tap the rest of the chip to pick what to sort by
- Filter chips are narrower (no side arrows). A chip row that's wider than the screen scrolls; swiping a chip to change it only works when its row fits
- Clients tab: the Status menu says Normal / Archived; Totals shows YTD or Lifetime

## 1.0.0-rc2
- Calendar: the next or previous week, month or year is already there beside the current one and slides in with your finger
- Scroll slider: moves evenly (no more jumps near the top) and doesn't show on lists that barely scroll
- Clients tab: Not archived / Archived moved into a Status menu; Totals start on This year and the button just switches, without lighting up
- Applying a rate to existing entries: Not invoiced, Invoiced and Paid are three boxes side by side, filled in with their color when picked

## 1.0.0-rc1
- First release candidate for 1.0
- Every long list has a scroll slider at the right edge while you scroll. Hold it and it grows and shows where you are, in the list's sort (a date, a name, an amount); drag it to jump through the list
- The calendar slides to the next or previous week, month or year as you swipe, following your finger
- Selection pencil on the Clients tab: Delete, with a confirmation
- Clients tab: the big arrow at the end of each row is back, next to the small one under the name
- Clients tab: pull down for a Totals button that switches the figures between lifetime and this year. This year still includes anything unpaid from earlier years
- Clients tab: the Archived filter is two checkboxes, Not archived (on) and Archived (off)
- Invoices tab: Project and Task filters
- Home: tap a box you swiped back to return it to today (the "Back to today" link is gone)
- Backup: "Supported apps" is a small link under the Import button. Importing skips entries that are already here, so nothing is duplicated
- Applying a changed rate to existing entries: checkboxes for Not invoiced, Invoiced and Paid, each written in its color
- Save always closes its window; when something typed can't be saved, Save is greyed out
- Filters only offer what is in view: on the calendar, the clients, projects, tasks and statuses of the entries in the days shown; on Invoices, those of the invoices in the date range. Each filter also narrows the ones to its right

## 0.15.0
- Default rates on clients, projects and tasks: a "Default rate" switch, then "From rates list" or "Set here". Both choices are kept, and the most specific one wins (task, then project, then client)
- A rate set on a client, project or task stays with it and doesn't appear on the Rates tab
- Filters with a list to pick from (Client, Project, Task, …) have a search box at the top
- When a rate changes, you can apply it to existing entries: not invoiced, invoiced, or all (color coded). From a client or project, this includes everything under it
- Every list: pull it down for search and filter chips; long-press to select (left side picks one, right side picks a range)
- Invoices tab: chips for date range, sort, company, client, status and type; select invoices to mark them paid or delete them
- Calendar: a search icon next to Sort. Select entries and tap the Invoice button to make an invoice from them (you are warned if any are already invoiced)
- Clients tab: a small arrow under each name. Tap the left side of a row for its details, the right side for its projects or tasks. Swipe sideways to switch tabs
- Home: swipe the Today / This week / This year boxes to see earlier days, weeks and years
- Backup: Export all, or Export company (pick companies, one file or separate files); one Import button works out which app a backup came from
- The app icon is green, and red with a Santa hat at Christmas. The Santa hats sit better on the buttons

## 0.14.0
- Invoices tab: Sort (newest, oldest, number, client, amount, unpaid first) and Show (all, unpaid, paid, invoices only, reports only, or one client) dropdowns
- Reports (no dollar amounts) now get a number too and print as "Report 0003"; the list marks them "Report"
- Each invoice has a note you can add or edit with the pencil, paid or not; marking unpaid keeps it
- Clients tab: Rates, Mileage and Tax now add with the + button, like clients
- Combining projects adds their tasks together (Framing + Roofing and Framing + Trim give Framing, Roofing and Trim); the wording now says so
- Christmas: a manger on the Home tab, Santa hats on Punch in and the + buttons, and red boxes around the days you select on the calendar

## 0.13.1
- Christmas theme: red, green and gold colors with a string of lights over the bottom bar, from the 4th Sunday before Christmas through Dec 31
- Turn it off under Settings → Appearance → Holiday themes

## 0.13.0
- Invoices: a "Group by" dropdown (day, week, month, client, project or task) splits the PDF into sections, each with its own subtotal
- Clients tab: long-press to select clients, projects or tasks, then the pencil archives them, combines them into one, or turns them into another type (e.g. a project into a task, a task into a client); entries move with them
- Archive clients, projects and tasks (checkbox when editing) to keep them off the Home screen's pickers; they stay in records, totals and reports
- Changing several entries at once can now add a new client, project, task or rate right from its field
- Calendar: picking a range with quick taps in the year view no longer loses a tap (especially with filters on)

## 0.12.0
- Deleting an invoice puts all its entries back to not invoiced, paid ones too
- A paid invoice's check number, date and note can be edited with the pencil next to them
- Statistics: color the bar charts by Status, Client hrs or Client $ (each client's share of the day's hours or dollars), with the same colors as the client rings
- Statistics: the first bar chart shows this week (swipe for earlier weeks) instead of the last 7 days
- Calendar: a dropdown by the left arrow colors days the same three ways, with a client legend under the calendar
- Clients tab: + button for new clients. The arrow opens projects or tasks; tapping a name shows its details (address, phone, email, rates, notes, totals), with a pencil to edit
- Update check: a clearer message when Timewatch isn't allowed to use the network, with a button to its app settings
- Clients tab: long details (like the client rate) no longer squeeze their label

## 0.11.0
- Invoice PDFs: columns are sized to what they hold, so totals and amounts are no longer cut off; long client, project and task names wrap
- Printing draws the invoice for the printer's paper size, so it is centred on the page (Letter in the US)
- The date shows only on the first entry of each day
- The dollar-amounts switch now picks Invoice or Report; a report has no "Bill to:"
- Tax moved next to the invoice switches, with a new "Tax applies to time" switch
- Clients can have their own rate with overtime, set on the client, kept off the rates list, with a Default switch
- Optional daily check for updates when the app opens (Settings › About)
- About: release notes open in place at the bottom of the page

## 0.10.1
- Statistics: totals in one card. First row: Total, Hourly, Days worked (with average) and Overtime (hours and dollars). Second row: Paid, Invoiced and Not invoiced.
- Line items: the Description placeholder is no longer red.
- Home: the Today, This week and This year tiles stay on one line.

## 0.10.0
- Invoice line items: tighter rows, bigger text, a total for each item, "%" instead of "markup", and no color bar.
- Line items always count in the invoice total, also without a description; the summary at the top of New invoice includes them.
- Statistics counts invoice line items (on the invoice date) in dollars, paid/unpaid, client shares and the bars.
- Statistics: new Invoiced, Awaiting payment and Not invoiced row above the circle graphs.
- Statistics: swipe a bar chart right to see earlier weeks, months or years; "Now" jumps back.
- Records: Sort sits next to All.
- Invoice settings: room below the last setting.

## 0.9.0
- Hours show as 7h 05m everywhere (and on invoices), so they can't be mistaken for decimal hours. CSV exports keep 7:05 for spreadsheets.
- Invoice line items look like time entries: no boxes, type straight into the text. Tap Taxed / No tax to switch.
- Phone numbers are tidied to +1 555-123-4567 (clients, your business, invoices).
- Invoices say "Created" with the date the invoice was made.
- Each tab remembers where you were (scroll, selections, a half-built invoice) when you switch tabs.
- Records: picking a filter with few or no entries no longer jumps the list back to the top.
- This screen: what's new after each update. Also in Settings › About.

## 0.8.0
- Companies: each keeps its own clients, projects, rates, entries and invoices. Pick the active one on Home; manage them in Backup & restore; filter by company on Records, Statistics, Clients and Invoices.
- Your details print at the top right of invoices, with the logo left, right or above them; checkbox to print the logo or not.
- Swipe the calendar to change week, month or year; swipe Week / Month / Year in Statistics.
- Tap the left of an entry to select it, the right to select a range.
- Dropdown search brings up the keyboard; the "Started at" clock follows swipes.
