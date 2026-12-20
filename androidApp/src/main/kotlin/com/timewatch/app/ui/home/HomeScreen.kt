package com.timewatch.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.components.swipePages
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.EditTarget
import com.timewatch.app.ui.components.EntryEditor
import com.timewatch.app.ui.components.EntryRow
import com.timewatch.app.ui.components.StatTile
import com.timewatch.app.ui.components.SwipeActionsRow
import com.timewatch.app.SwipeAction
import com.timewatch.shared.model.BillingStatus
import com.timewatch.shared.model.TimeEntry
import com.timewatch.app.ui.components.TimePickerDialogFor
import com.timewatch.app.ui.components.WorkSelectors
import com.timewatch.shared.time.formatHm
import com.timewatch.shared.time.formatHoursMinutes
import com.timewatch.shared.money.formatMoney
import androidx.compose.foundation.background
import com.timewatch.shared.time.formatHms
import kotlinx.datetime.Clock
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

private enum class PickFor { StartedAt, StoppedAt }

@Composable
fun HomeScreen() {
    val vm = appViewModel { HomeViewModel(it) }
    val entriesVm = appViewModel { EntriesViewModel(it) }
    val catalogVm = appViewModel { CatalogViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val catalog by catalogVm.active.collectAsStateWithLifecycle()
    val settings by entriesVm.settings.collectAsStateWithLifecycle()
    var pickFor by remember { mutableStateOf<PickFor?>(null) }
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var confirmDeleteOf by remember { mutableStateOf<TimeEntry?>(null) }
    val container = (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.timewatch.app.TimewatchApp).container
    val editRequest by container.editRequests.collectAsState()
    LaunchedEffect(editRequest) {
        val id = editRequest ?: return@LaunchedEffect
        container.timeEntries.entry(id)?.let { editing = EditTarget.Existing(it) }
        container.editRequests.value = null
    }
    // "Punch out" only stops the timer; "Punch out & edit" also opens the finished entry.
    fun stop(time: kotlinx.datetime.LocalTime?) = vm.punchOut(time)
    fun stopAndEdit() = vm.punchOut(null) { stopped -> editing = EditTarget.Existing(stopped) }
    fun swipe(entry: TimeEntry, action: SwipeAction) = when (action) {
        SwipeAction.None -> Unit
        SwipeAction.Delete -> confirmDeleteOf = entry
        SwipeAction.Resume -> vm.resume(entry)
        SwipeAction.MarkPaid -> entriesVm.setBillingStatus(listOf(entry.id), BillingStatus.Paid)
        SwipeAction.MarkUnbilled -> entriesVm.setBillingStatus(listOf(entry.id), BillingStatus.Unbilled)
        SwipeAction.MarkInvoiced -> entriesVm.setBillingStatus(listOf(entry.id), BillingStatus.Invoiced)
    }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    LazyColumn(
        // Room at the bottom so the + button never covers the last entry.
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { com.timewatch.app.ui.components.ActiveCompanyChip(timerRunning = state.running != null) }
        item { TimerCard(state) }
        item { WorkSelectors(catalog, state.work, settings.currency, catalogVm, onChange = vm::setWork, accountId = container.accountId, hideArchived = true) }
        item {
            Controls(
                state = state,
                onPunchIn = vm::punchIn,
                onStartedAt = { pickFor = PickFor.StartedAt },
                onPunchOut = { stop(null) },
                onStoppedAt = { pickFor = PickFor.StoppedAt },
                onTogglePause = vm::togglePause,
                onPunchOutAndEdit = ::stopAndEdit,
            )
        }
        item {
            // Swipe sideways to step back (and forward again) a day, a week and a year at a time; tap a box to come back to now.
            val shift by vm.shift.collectAsStateWithLifecycle()
            val past by vm.shifted.collectAsStateWithLifecycle()
            androidx.compose.foundation.layout.Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Each box swipes through its own periods.
                    @androidx.compose.runtime.Composable fun Modifier.box(i: Int) = weight(1f)
                        .swipePages(onPrevious = { vm.shiftBy(i, -1) }, onNext = { vm.shiftBy(i, 1) })
                        .clickable(enabled = shift[i] != 0, onClickLabel = "Back to now") { vm.shiftBy(i, -shift[i]) }
                    val p = past
                    StatTile(if (shift[0] != 0 && p != null) Fmt.dayShort(p.day) else "Today", if (shift[0] != 0 && p != null) p.dayWorked else state.today, Modifier.box(0))
                    StatTile(if (shift[1] != 0 && p != null) "Week of ${Fmt.monthDay(p.weekStart)}" else "This week", if (shift[1] != 0 && p != null) p.weekWorked else state.week, Modifier.box(1))
                    StatTile(if (shift[2] != 0 && p != null) "${p.year}" else "This year", if (shift[2] != 0 && p != null) p.yearWorked else state.year, Modifier.box(2))
                }
            }
        }
        item {
            Text(
                "Today's records",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (state.loaded && state.todayEntries.isEmpty()) {
            item {
                Text("No entries yet today.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        state.todayGroups.forEach { group ->
            item(key = "g-${group.clientId}") {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        catalog.client(group.clientId)?.name ?: "No client",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    group.amountCents?.let {
                        Text(formatMoney(it, settings.currency), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 12.dp))
                    }
                    Text(group.worked.formatHoursMinutes(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
            }
            items(group.items, key = { it.entry.id }) { item ->
                SwipeActionsRow(settings.swipeLeft, settings.swipeRight, { swipe(item.entry, it) }) {
                    EntryRow(item, state.timeZone, catalog, settings.currency, onClick = { editing = EditTarget.Existing(item.entry) })
                }
            }
        }
    }
    // Add an entry by hand (wearing the Santa hat at Christmas), as on Records.
    com.timewatch.app.ui.components.AddFab("Add entry", Modifier.align(Alignment.BottomEnd).padding(16.dp), onClick = { editing = EditTarget.New })
    }

    pickFor?.let { mode ->
        val nowTime = Clock.System.now().toLocalDateTime(state.timeZone).time
        TimePickerDialogFor(
            title = if (mode == PickFor.StartedAt) "Started at" else "Stopped at",
            initial = nowTime,
            onPick = { if (mode == PickFor.StartedAt) vm.punchInAt(it) else stop(it) },
            onDismiss = { pickFor = null },
        )
    }
    confirmDeleteOf?.let { entry ->
        com.timewatch.app.ui.components.ConfirmDeleteDialog(
            title = "Delete this entry?",
            text = "${Fmt.time(entry.start, state.timeZone)} – ${entry.end?.let { Fmt.time(it, state.timeZone) } ?: "now"}" +
                if (entry.billingStatus != com.timewatch.shared.model.BillingStatus.Unbilled) "\nIt is ${entry.billingStatus.label.lowercase()}." else "",
            onConfirm = { confirmDeleteOf = null; entriesVm.delete(entry.id) {} },
            onDismiss = { confirmDeleteOf = null },
        )
    }
    editing?.let { EntryEditor(it, entriesVm, catalogVm, catalog, settings.currency, state.timeZone, onClose = { editing = null }, newAccountId = container.accountId) }
}

@Composable
private fun TimerCard(state: HomeUiState) {
    val running = state.running
    val paused = running?.isPaused == true
    val colors = when {
        paused -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
        running != null -> CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else -> CardDefaults.cardColors()
    }
    Card(colors = colors, modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                when {
                    paused -> "On break"
                    running != null -> "Working since ${Fmt.time(running.start, state.timeZone)}"
                    else -> "Not punched in"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                state.currentWorked.formatHms(),
                fontSize = 56.sp,
                fontWeight = FontWeight.Light,
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"),
            )
            if (paused) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "Break ${state.currentPause.formatHms()}",
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    )
                }
            }
            if (state.currentBreaks > Duration.ZERO) {
                Text(
                    "Total breaks ${state.currentBreaks.formatHm()}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Controls(
    state: HomeUiState,
    onPunchIn: () -> Unit,
    onStartedAt: () -> Unit,
    onPunchOut: () -> Unit,
    onStoppedAt: () -> Unit,
    onTogglePause: () -> Unit,
    onPunchOutAndEdit: () -> Unit,
) {
    val running = state.running
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running == null) {
                Box(Modifier.weight(1f)) {
                    Button(
                        onClick = onPunchIn,
                        enabled = state.loaded,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) { ButtonContent(Icons.Filled.PlayArrow, "Punch in") }
                    if (com.timewatch.app.ui.theme.LocalHoliday.current == com.timewatch.app.ui.theme.Holiday.Christmas) {
                        com.timewatch.app.ui.theme.SantaHat(
                            androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.TopEnd)
                                .offset(x = 10.dp, y = (-29).dp).rotate(16f),
                        )
                    }
                }
                OutlinedButton(
                    onClick = onStartedAt,
                    enabled = state.loaded,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f).height(56.dp),
                ) { ButtonContent(Icons.Filled.Schedule, "Started at…") }
            } else {
                Button(
                    onClick = onPunchOut,
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f).height(56.dp),
                ) { ButtonContent(Icons.Filled.Stop, "Punch out") }
                OutlinedButton(
                    onClick = onStoppedAt,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.weight(1f).height(56.dp),
                ) { ButtonContent(Icons.Filled.Schedule, "Stopped at…") }
            }
        }
        if (running != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPunchOutAndEdit,
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { ButtonContent(Icons.Filled.EditNote, "Punch out & edit") }
                Button(
                    onClick = onTogglePause,
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (running.isPaused) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                    ),
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    if (running.isPaused) ButtonContent(Icons.Filled.PlayArrow, "Resume")
                    else ButtonContent(Icons.Filled.Pause, "Pause")
                }
            }
        }
    }
}

@Composable
private fun ButtonContent(icon: ImageVector, text: String) {
    Icon(icon, contentDescription = null)
    Spacer(Modifier.width(8.dp))
    Text(text)
}
