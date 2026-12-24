package com.timewatch.app.ui.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.AppContainer
import com.timewatch.app.AppSettings
import com.timewatch.app.ClockFormat
import com.timewatch.app.ColorSource
import com.timewatch.app.DarkMode
import com.timewatch.app.SettingsStore
import com.timewatch.app.SwipeAction
import com.timewatch.app.TimewatchApp
import com.timewatch.app.ui.components.TimeBox
import com.timewatch.app.ui.components.ExpandArrow
import com.timewatch.app.ui.components.swipeAdjust
import com.timewatch.app.ui.runAction
import com.timewatch.app.ui.theme.dynamicColorAvailable
import com.timewatch.shared.time.DaySplit
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.toLocalDateTime
import java.time.format.TextStyle
import java.util.Locale

private enum class Category(val title: String, val summary: String, val icon: ImageVector) {
    Appearance("Appearance", "Light / dark, colors, language", Icons.Filled.Palette),
    Units("Units & formats", "Currency, week start, day start, 12/24-hour", Icons.Filled.Straighten),
    Timer("Timer & entries", "Stopping the timer, swipe actions", Icons.Filled.Timer),
    Invoices("Invoices", "Your business, logo, columns and their order", Icons.Filled.Receipt),
    Notifications("Notifications", "Running-timer notification", Icons.Filled.Notifications),
    Backup("Backup & restore", "Companies, export, import, Time Tracker import, wipe", Icons.Filled.Backup),
    About("About", "Version, updates, what's new", Icons.Filled.Info),
}

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val container = (context.applicationContext as TimewatchApp).container
    val store = container.settings
    val settings by store.settings.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf<Category?>(null) }

    val category = open
    if (category == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text("Settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
            Category.entries.forEach { c ->
                ListItem(
                    leadingContent = { Icon(c.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(c.title) },
                    supportingContent = { Text(c.summary) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    modifier = Modifier.clickable { open = c },
                )
                HorizontalDivider()
            }
        }
        return
    }

    BackHandler { open = null }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { open = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Text(category.title, style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (category) {
                Category.Appearance -> AppearancePage(settings, store)
                Category.Units -> UnitsPage(settings, store)
                Category.Timer -> TimerPage(settings, store)
                Category.Invoices -> com.timewatch.app.ui.reports.InvoiceSettingsContent(settings, store)
                Category.Notifications -> SwitchRow(
                    "Timer notification",
                    "While the timer runs: client, project, task, time worked, start and break, with Pause, Stop and Stop & edit",
                    settings.timerNotification,
                ) { v -> store.update { it.copy(timerNotification = v) } }
                Category.Backup -> BackupPage(container)
                Category.About -> AboutPage(settings, store)
            }
        }
    }
}

@Composable
private fun AppearancePage(settings: AppSettings, store: SettingsStore) {
    Section("Theme")
    Choice(DarkMode.entries, settings.darkMode, { it.label }) { mode -> store.update { it.copy(darkMode = mode) } }
    CheckRow(
        "Ultra black",
        "Dark mode uses true black backgrounds, which look deeper and save battery on OLED screens. Works with Follow phone too.",
        settings.pureBlack,
    ) { v -> store.update { it.copy(pureBlack = v) } }
    Section("Colors")
    ColorSource.entries.forEach { source ->
        val enabled = source != ColorSource.Phone || dynamicColorAvailable
        RadioRow(
            label = source.label,
            detail = if (!enabled) "Needs Android 12 or newer" else null,
            selected = settings.colors == source,
            enabled = enabled,
        ) { store.update { it.copy(colors = source) } }
    }
    Section("Holidays")
    SwitchRow(
        "Holiday themes",
        "Christmas colors and lights from the 4th Sunday before Christmas through Dec 31. Overrides the colors above while it's on.",
        settings.holidayThemes,
    ) { v -> store.update { it.copy(holidayThemes = v) } }
    Section("Language")
    Text("English")
    Hint("More languages will be added later.")
}

@Composable
private fun UnitsPage(settings: AppSettings, store: SettingsStore) {
    Section("Currency symbol")
    OutlinedTextField(
        value = settings.currency,
        onValueChange = { value -> store.update { it.copy(currency = value.take(4)) } },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Section("Start week on")
    val days = DayOfWeek.entries
    DropdownSetting(days, settings.firstDayOfWeek, { it.getDisplayName(TextStyle.FULL, Locale.getDefault()) }) { day ->
        store.update { it.copy(firstDayOfWeek = day) }
    }
    Section("Start day at")
    TimeBox("Working day begins", settings.dayStart, { t -> store.update { it.copy(dayStart = t) } }, Modifier.fillMaxWidth())
    Hint("Work before this time counts toward the previous day. Useful for night shifts.")
    Section("Time past the end of the day")
    RadioRow("Split it between the days it was worked", null, settings.daySplit == DaySplit.AtBoundary, true) {
        store.update { it.copy(daySplit = DaySplit.AtBoundary) }
    }
    RadioRow("Keep it all on the day the timer started", null, settings.daySplit == DaySplit.StartDay, true) {
        store.update { it.copy(daySplit = DaySplit.StartDay) }
    }
    Section("Clock")
    Choice(ClockFormat.entries, settings.clock, { it.label }) { c -> store.update { it.copy(clock = c) } }
}

@Composable
private fun TimerPage(settings: AppSettings, store: SettingsStore) {
    Hint("\"Punch out\" just stops the timer. \"Punch out & edit\" (next to Pause) stops it and opens the entry.")
    Section("Swipe an entry on Home to the left")
    DropdownSetting(SwipeAction.entries, settings.swipeLeft, { it.label }) { a -> store.update { it.copy(swipeLeft = a) } }
    Section("Swipe an entry on Home to the right")
    DropdownSetting(SwipeAction.entries, settings.swipeRight, { it.label }) { a -> store.update { it.copy(swipeRight = a) } }
    Hint("Deleting asks first. Resume starts the timer again on the same client, project, task and rate.")
}

@Composable
private fun BackupPage(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            if (container.runAction { container.backup.exportTo(uri) }) container.showMessage("Backup saved")
        }
    }
    // Export company: the companies picked in the dialog, to one file or one file each (in a folder).
    var companyDialog by remember { mutableStateOf(false) }
    var exportIds by remember { mutableStateOf(listOf<String>()) }
    val companyFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val ids = exportIds
        if (uri != null && ids.isNotEmpty()) scope.launch {
            if (container.runAction { container.backup.exportCompaniesTo(uri, ids) }) container.showMessage("Saved ${ids.size} ${if (ids.size == 1) "company" else "companies"}")
        }
    }
    val companyFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val ids = exportIds
        if (tree != null && ids.isNotEmpty()) scope.launch {
            if (container.runAction { container.backup.exportCompaniesSeparately(tree, ids) }) container.showMessage("Saved ${ids.size} ${if (ids.size == 1) "file" else "files"}")
        }
    }
    // One Import button: the file's kind is detected, then the matching import runs.
    var importInfo by remember { mutableStateOf(false) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            var kind: com.timewatch.app.ImportKind? = null
            container.runAction { kind = container.backup.detect(uri) }
            when (kind) {
                com.timewatch.app.ImportKind.Timewatch -> pendingImport = uri
                com.timewatch.app.ImportKind.Timetracker -> {
                    var summary: String? = null
                    container.runAction { summary = container.backup.importTimetracker(uri).describe() }
                    summary?.let(container::showMessage)
                }
                null -> Unit
            }
        }
    }
    var wipeStep by remember { mutableStateOf(0) }

    Section("Companies")
    CompaniesSection(container)
    HorizontalDivider()
    Section("Export")
    Hint("Export all saves every company's records, clients, projects and rates to one file. Export company saves only the companies you pick. Keep the files somewhere safe, like cloud storage or a computer.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { exportLauncher.launch(container.backup.suggestedFileName()) }, shape = MaterialTheme.shapes.small) {
            Icon(Icons.Filled.Download, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Export all")
        }
        OutlinedButton(onClick = { companyDialog = true }, shape = MaterialTheme.shapes.small) {
            Icon(Icons.Filled.Download, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Export company")
        }
    }
    HorizontalDivider()
    Section("Import")
    Hint("Pick a backup file. Timewatch works out which app it came from and imports it the right way. Entries that are already here aren't imported again.")
    Button(onClick = { importLauncher.launch(arrayOf("*/*")) }, shape = MaterialTheme.shapes.small) {
        Icon(Icons.Filled.Upload, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Import")
    }
    // A small link under the button, so it doesn't look like a second button.
    Text(
        "Supported apps ›",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable { importInfo = true }.padding(vertical = 6.dp),
    )
    com.timewatch.app.ImportKind.entries.forEach { k ->
        Text("• ${k.app}: ${k.file}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider()
    SafetyCopies(container)
    HorizontalDivider()
    Section("Wipe database")
    Hint("Erases every record, client, project, rate and invoice on this phone. A copy is kept under Safety copies just in case. Settings stay.")
    Button(
        onClick = { wipeStep = 1 },
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
    ) {
        Icon(Icons.Filled.DeleteForever, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Wipe database")
    }

    when (wipeStep) {
        1 -> AlertDialog(
            onDismissRequest = { wipeStep = 0 },
            title = { Text("Wipe all data?") },
            text = { Text("Every entry, client, project, rate and invoice on this phone will be erased. Export a backup first if you might want it back.") },
            confirmButton = {
                com.timewatch.app.ui.components.DialogButtonRow(onDelete = { wipeStep = 2 }, deleteLabel = "Continue") {
                    TextButton(onClick = { wipeStep = 0 }) { Text("Cancel") }
                }
            },
        )
        2 -> AlertDialog(
            onDismissRequest = { wipeStep = 0 },
            title = { Text("Are you really sure?") },
            text = { Text("This is the last step. All data will be erased and the app will restart.") },
            confirmButton = {
                com.timewatch.app.ui.components.DialogButtonRow(
                    onDelete = { wipeStep = 0; scope.launch { container.runAction { container.backup.wipe() } } },
                    deleteLabel = "Erase everything",
                ) { TextButton(onClick = { wipeStep = 0 }) { Text("Keep my data") } }
            },
        )
    }

    if (companyDialog) {
        val companies by container.companies.collectAsStateWithLifecycle()
        var picked by remember { mutableStateOf(listOf(container.workingAccountId.value)) }
        var separate by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { companyDialog = false },
            title = { Text("Export company") },
            text = {
                Column {
                    companies.forEach { c ->
                        Row(
                            Modifier.fillMaxWidth().toggleable(c.id in picked, role = androidx.compose.ui.semantics.Role.Checkbox) { on ->
                                picked = if (on) picked + c.id else picked - c.id
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.Checkbox(c.id in picked, onCheckedChange = null)
                            Text(c.displayName, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Separate files")
                            Text(
                                if (separate) "One file per company, in a folder you pick." else "All picked companies in one file.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.Switch(separate, { separate = it })
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = picked.isNotEmpty(), onClick = {
                    companyDialog = false
                    exportIds = picked
                    if (separate) companyFolderLauncher.launch(null)
                    else companyFileLauncher.launch(container.backup.suggestedFileName(picked.singleOrNull()?.let(container::companyName)))
                }) { Text("Export") }
            },
            dismissButton = { TextButton(onClick = { companyDialog = false }) { Text("Cancel") } },
        )
    }
    if (importInfo) {
        AlertDialog(
            onDismissRequest = { importInfo = false },
            title = { Text("Supported apps") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    com.timewatch.app.ImportKind.entries.forEach { k ->
                        Column {
                            Text(k.app, style = MaterialTheme.typography.titleSmall)
                            Text("File: ${k.file}", style = MaterialTheme.typography.bodySmall)
                            Text(k.effect, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(
                        "Entries that are already here aren't imported again, so importing the same file twice won't make duplicates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { importInfo = false }) { Text("Close") } },
        )
    }
    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Replace all data?") },
            text = { Text("Everything on this phone will be replaced by the backup. A copy of the current data is kept under Safety copies. The app will restart.") },
            confirmButton = {
                com.timewatch.app.ui.components.DialogButtonRow(
                    onDelete = { pendingImport = null; scope.launch { container.runAction { container.backup.importFrom(uri) } } },
                    deleteLabel = "Replace",
                ) { TextButton(onClick = { pendingImport = null }) { Text("Cancel") } }
            },
        )
    }
}

/** The copies made before each import, restore and wipe: tap one to go back to it. */
@Composable
private fun SafetyCopies(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    val copies by androidx.compose.runtime.produceState(emptyList<com.timewatch.app.SafetyCopy>(), version) { value = container.backup.safetyCopies() }
    var restoring by remember { mutableStateOf<com.timewatch.app.SafetyCopy?>(null) }
    var deleting by remember { mutableStateOf<com.timewatch.app.SafetyCopy?>(null) }
    fun whenSaved(c: com.timewatch.app.SafetyCopy) = c.savedAt.toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault()).let { "${com.timewatch.app.ui.Fmt.date(it.date)}, ${com.timewatch.app.ui.Fmt.time(it.time)}" }
    Section("Safety copies")
    Hint("Made by itself before an import, restore or wipe. The newest ${com.timewatch.app.MAX_COPIES} are kept. They are inside the app, so uninstalling it removes them.")
    if (copies.isEmpty()) Text("None yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    copies.forEach { c ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(whenSaved(c))
                Hint("${c.reason} · ${maxOf(1, c.bytes / 1024)} KB")
            }
            TextButton(onClick = { restoring = c }) { Text("Restore") }
            androidx.compose.material3.IconButton(onClick = { deleting = c }) {
                Icon(Icons.Filled.DeleteForever, contentDescription = "Delete this copy", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
    restoring?.let { c ->
        com.timewatch.app.ui.components.ConfirmDeleteDialog(
            title = "Restore this copy?",
            text = "Everything on this phone goes back to how it was on ${whenSaved(c)}. A copy of the current data is kept first. The app will restart.",
            deleteLabel = "Restore",
            onConfirm = { restoring = null; scope.launch { container.runAction { container.backup.restore(c) } } },
            onDismiss = { restoring = null },
        )
    }
    deleting?.let { c ->
        com.timewatch.app.ui.components.ConfirmDeleteDialog(
            title = "Delete this copy?",
            text = "The copy from ${whenSaved(c)} is erased and can't be brought back. Your current data isn't touched.",
            onConfirm = { deleting = null; scope.launch { container.runAction { container.backup.deleteCopy(c) }; version++ } },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun AboutPage(settings: AppSettings, store: SettingsStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val version = remember(context) { com.timewatch.app.ui.WhatsNew.currentVersion(context) }
    Text("Timewatch $version", style = MaterialTheme.typography.titleMedium)
    Hint("All data is stored on this phone. Connecting to a company server comes in a later version.")

    HorizontalDivider()
    Section("Updates", plain = true)
    SwitchRow(
        "Check for updates daily",
        "When the app opens, at most once a day. Only asks GitHub for the latest version; none of your data is sent.",
        settings.checkUpdates,
    ) { v -> store.update { it.copy(checkUpdates = v) } }
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<com.timewatch.app.ui.AppRelease?>(null) }
    var failed by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = {
                checking = true
                status = null
                failed = false
                scope.launch {
                    status = try {
                        val release = com.timewatch.app.ui.UpdateCheck.latest()
                        com.timewatch.app.ui.UpdateCheck.markChecked(context)
                        if (com.timewatch.app.ui.UpdateCheck.isNewer(release.version, version)) { found = release; "Version ${release.version} is available." }
                        else "You have the latest version."
                    } catch (e: java.io.IOException) {
                        failed = true
                        com.timewatch.app.ui.UpdateCheck.failureMessage(context, e)
                    }
                    checking = false
                }
            },
            enabled = !checking,
            shape = MaterialTheme.shapes.small,
        ) { Text(if (checking) "Checking…" else "Check now") }
        if (failed) {
            TextButton(onClick = { com.timewatch.app.ui.UpdateCheck.openAppSettings(context) }) { Text("App settings") }
        }
    }
    status?.let { Hint(it) }
    found?.let { com.timewatch.app.ui.UpdateDialog(it) { found = null } }

    HorizontalDivider()
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    Section("Links", plain = true)
    LinkRow("Report a problem or ask for a feature", "https://github.com/TimBuildIt/timewatch/issues") { uri.openUri(it) }
    LinkRow("Source code", "https://github.com/TimBuildIt/timewatch") { uri.openUri(it) }

    // Release notes of every version this app knows about, newest first, each opening in place.
    val allNotes = remember(context) { com.timewatch.app.ui.WhatsNew.all(context) }
    if (allNotes.isNotEmpty()) {
        HorizontalDivider()
        Section("What's new", plain = true)
        var open by rememberSaveable { mutableStateOf(allNotes.first().version) }
        Column {
            allNotes.forEach { n ->
                val expanded = open == n.version
                Row(
                    Modifier.fillMaxWidth().clickable { open = if (expanded) "" else n.version }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Version ${n.version}" + if (n.version == version) "  (this version)" else "",
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    ExpandArrow(expanded)
                }
                if (expanded) {
                    Column(Modifier.padding(start = 4.dp, bottom = 8.dp)) {
                        n.items.forEach { item ->
                            Row(Modifier.padding(vertical = 3.dp)) {
                                Text("•", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(16.dp))
                                Text(item, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }
}

@Composable
private fun LinkRow(label: String, url: String, open: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().clickable { open(url) }.padding(vertical = 10.dp)) {
        Text(label, color = MaterialTheme.colorScheme.primary, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        Text(url.removePrefix("https://"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---- Building blocks

@Composable
/** [plain]: a heading in the normal text color, for pages where colored text means a link. */
private fun Section(title: String, plain: Boolean = false) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = if (plain) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RadioRow(label: String, detail: String?, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.padding(start = 12.dp)) {
            Text(label, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            if (detail != null) Hint(detail)
        }
    }
}

@Composable
private fun CheckRow(label: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Checkbox(checked = checked, onCheckedChange = null)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(label)
            if (detail != null) Hint(detail)
        }
    }
}

@Composable
private fun SwitchRow(label: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label)
            if (detail != null) Hint(detail)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size, MaterialTheme.shapes.small),
            ) { Text(label(option), maxLines = 1) }
        }
    }
}

@Composable
private fun <T> DropdownSetting(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().swipeAdjust(options.indexOf(selected).coerceAtLeast(0), 40.dp, { i, n -> Math.floorMod(i + n, options.size) }) { onSelect(options[it]) }) {
            Text(label(selected), modifier = Modifier.weight(1f))
            ExpandArrow(expanded)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(label(option)) }, onClick = { onSelect(option); expanded = false })
            }
        }
    }
}

