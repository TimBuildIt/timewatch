package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import com.timewatch.app.ui.rememberNow
import com.timewatch.shared.data.Mileage
import com.timewatch.shared.model.formatMiles
import com.timewatch.shared.model.formatMills
import com.timewatch.shared.model.mileageAmount
import com.timewatch.shared.money.MileageInput
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.money.parseMilesToTenths
import com.timewatch.shared.time.formatHoursMinutes
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import com.timewatch.shared.model.BillingStatus
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.padding
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.Fmt
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.TimeEntry
import com.timewatch.shared.model.WorkSelection
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.hours

/** What the entry editor is open for. */
sealed interface EditTarget {
    data object New : EditTarget
    data class Existing(val entry: TimeEntry) : EditTarget
}

/** Add/edit/delete dialog wired to [EntriesViewModel]. Closes itself only when the save succeeded. */
@Composable
fun EntryEditor(
    target: EditTarget,
    vm: EntriesViewModel,
    catalogVm: CatalogViewModel,
    catalog: Catalog,
    currency: String,
    timeZone: TimeZone,
    onClose: () -> Unit,
    newWork: WorkSelection = WorkSelection.NONE,
    /** Company a new entry goes to; null = the working company. */
    newAccountId: String? = null,
) {
    val existing = (target as? EditTarget.Existing)?.entry
    // An entry only ever uses its own company's clients, projects and rates.
    val accountId = remember { existing?.accountId ?: newAccountId ?: vm.workingAccountId }
    val catalogs by catalogVm.catalogs.collectAsStateWithLifecycle()
    @Suppress("NAME_SHADOWING")
    val catalog = catalogs[accountId] ?: catalog
    val initialStart: LocalDateTime
    val initialEnd: LocalDateTime?
    if (existing != null) {
        initialStart = existing.start.toLocalDateTime(timeZone)
        initialEnd = existing.end?.toLocalDateTime(timeZone)
    } else {
        val now = Clock.System.now().toLocalDateTime(timeZone)
        val end = LocalDateTime(now.date, kotlinx.datetime.LocalTime(now.hour, now.minute))
        initialEnd = end
        initialStart = end.toInstant(timeZone).minus(1.hours).toLocalDateTime(timeZone)
    }

    var start by remember { mutableStateOf(initialStart) }
    var end by remember { mutableStateOf(initialEnd) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    val initialBreak = existing?.let { e -> e.breakMinutes + e.pauses.filter { it.end != null }.sumOf { (it.end!! - it.start).inWholeMinutes }.toInt() } ?: 0
    var breakMinutes by remember { mutableStateOf(initialBreak) }
    var work by remember { mutableStateOf(existing?.work ?: newWork) }
    var milesText by remember { mutableStateOf(existing?.mileageTenths?.takeIf { it > 0 }?.let(::formatMiles) ?: "") }
    val mileageTenths = parseMilesToTenths(milesText)
    var mileageRateId by remember { mutableStateOf(existing?.mileageRateId ?: catalog.activeMileageRates.singleOrNull()?.id) }
    val now = rememberNow(1.seconds).value
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmLocked by remember { mutableStateOf(false) }
    var overlapWith by remember { mutableStateOf<TimeEntry?>(null) }
    var invoiceNumber by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(existing?.invoiceId) { invoiceNumber = existing?.invoiceId?.let { vm.invoice(it)?.number } }
    val locked = existing != null && existing.billingStatus != BillingStatus.Unbilled
    // The same rules the save checks: ends after it starts, and the break fits in it.
    val timesValid = run {
        val from = start.toInstant(timeZone)
        val to = end?.toInstant(timeZone)
        if (to == null) from <= now else to >= from && to - from >= breakMinutes.minutes
    }
    fun save(allowOverlap: Boolean) = vm.save(
        accountId, existing?.id, start.toInstant(timeZone), end?.toInstant(timeZone), note, work, breakMinutes,
        Mileage(mileageTenths ?: 0, mileageRateId), allowOverlap, onOverlap = { overlapWith = it }, onSaved = onClose,
    )

    AlertDialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        title = { Text(if (existing == null) "Add entry" else "Edit entry") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                DateTimeRow("Start", start) { start = it }
                val currentEnd = end
                if (currentEnd != null) {
                    DateTimeRow("End", currentEnd) { end = it }
                } else {
                    Text("End: still running", style = MaterialTheme.typography.bodyMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DurationBox("Break", breakMinutes, { breakMinutes = it }, Modifier.weight(1.15f))
                    // Worked time as it will be saved: the span minus the break (and a running timer break).
                    val endInstant = end?.toInstant(timeZone) ?: now
                    val span = (endInstant - start.toInstant(timeZone)).coerceAtLeast(Duration.ZERO)
                    val running = existing?.activePause?.let { (now - it.start).coerceAtLeast(Duration.ZERO) } ?: Duration.ZERO
                    val total = (span - breakMinutes.minutes - running).coerceAtLeast(Duration.ZERO)
                    LabeledBox("Total worked", Modifier.weight(1f)) {
                        Text(
                            total.formatHoursMinutes(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (span < breakMinutes.minutes) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (!timesValid) {
                    Text(
                        when {
                            currentEnd == null -> "It can't start in the future."
                            currentEnd.toInstant(timeZone) < start.toInstant(timeZone) -> "The end is before the start."
                            else -> "The break is longer than the entry."
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    OutlinedTextField(
                        value = milesText,
                        onValueChange = { milesText = it.filter { c -> c.isDigit() || c == '.' }.take(8) },
                        label = { Text("Miles") },
                        singleLine = true,
                        isError = mileageTenths == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.7f),
                    )
                    PickerField(
                        label = "Mileage rate",
                        options = catalog.activeMileageRates.map { PickerOption(it.id, it.label(currency)) },
                        selectedLabel = catalog.mileageRate(mileageRateId)?.label(currency),
                        selectedId = mileageRateId,
                        onSelect = { mileageRateId = it },
                        noneLabel = "No rate",
                        onAdd = { text -> MileageInput.parse(text)?.let { input -> catalogVm.addMileageRate(input, account = accountId) { id -> mileageRateId = id } } },
                        addLabel = { text -> MileageInput.parse(text)?.let { "Add rate ${it.name.ifBlank { "" }} ${formatMills(it.millsPerMile, currency)}/mi".replace("  ", " ") } },
                        addHint = "Type a name and amount, e.g. IRS 0.725",
                        modifier = Modifier.weight(1.3f),
                    )
                }
                val milesCents = mileageAmount(mileageTenths ?: 0, catalog.mileageRate(mileageRateId)?.millsPerMile)
                if (milesCents != null) {
                    Text("Mileage ${formatMoney(milesCents, currency)} (added to the entry's amount)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                WorkSelectors(catalog, work, currency, catalogVm, onChange = { work = it }, twoColumns = false, accountId = accountId)
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    modifier = Modifier.fillMaxWidth(),
                )
                // Status comes from invoices: making an invoice marks its entries invoiced, paying it marks them paid.
                val status = existing?.billingStatus ?: BillingStatus.Unbilled
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).background(status.color()))
                    Text(
                        when {
                            status == BillingStatus.Unbilled -> "Not invoiced"
                            invoiceNumber != null -> "${status.label} on invoice $invoiceNumber"
                            else -> status.label
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        },
        // One full-width row so Delete sits on the left, away from Save.
        confirmButton = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (existing != null) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Cancel") }
                TextButton(enabled = mileageTenths != null && timesValid, onClick = { if (locked) confirmLocked = true else save(false) }) { Text("Save") }
            }
        },
    )

    if (confirmDelete && existing != null) {
        ConfirmDeleteDialog(
            title = "Delete this entry?",
            text = "${Fmt.dayLong(initialStart.date)}, ${Fmt.time(initialStart.time)}" +
                if (locked) "\nIt is ${existing.billingStatus.label.lowercase()}${invoiceNumber?.let { " on invoice $it" }.orEmpty()}." else "",
            onConfirm = { confirmDelete = false; vm.delete(existing.id, onDeleted = onClose) },
            onDismiss = { confirmDelete = false },
        )
    }
    if (confirmLocked && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmLocked = false },
            title = { Text("Edit ${existing.billingStatus.label.lowercase()} entry?") },
            text = {
                Text(
                    "This entry is ${existing.billingStatus.label.lowercase()}${invoiceNumber?.let { " on invoice $it" }.orEmpty()}. " +
                        if (existing.billingStatus == BillingStatus.Paid) "Saving changes what it was paid at to match the new times." else "The saved invoice total won't change.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmLocked = false; save(false) }) { Text("Save anyway") } },
            dismissButton = { TextButton(onClick = { confirmLocked = false }) { Text("Cancel") } },
        )
    }
    overlapWith?.let { other ->
        AlertDialog(
            onDismissRequest = { overlapWith = null },
            title = { Text("Overlapping entry") },
            text = {
                Text(
                    "This overlaps ${Fmt.dayShort(other.start.toLocalDateTime(timeZone).date)} ${Fmt.time(other.start, timeZone)} – " +
                        "${other.end?.let { Fmt.time(it, timeZone) } ?: "now"}${catalog.client(other.work.clientId)?.let { " (${it.name})" }.orEmpty()}. " +
                        "Overlapping time is counted twice in totals.",
                )
            },
            confirmButton = { TextButton(onClick = { overlapWith = null; save(true) }) { Text("Save anyway") } },
            dismissButton = { TextButton(onClick = { overlapWith = null }) { Text("Go back") } },
        )
    }
}

@Composable
private fun DateTimeRow(label: String, value: LocalDateTime, onChange: (LocalDateTime) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateBox("$label date", value.date, { onChange(LocalDateTime(it, value.time)) }, Modifier.weight(1.1f))
        TimeBox("$label time", value.time, { onChange(LocalDateTime(value.date, it)) }, Modifier.weight(1f))
    }
}
