package com.timewatch.app.ui.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.components.PickerField
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.shared.data.ItemRateEdit
import com.timewatch.shared.model.Overtime
import com.timewatch.shared.model.Rate
import com.timewatch.shared.model.RateMode
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.money.parseMoneyToCents

/**
 * The default rate of a client, project or task, edited the same way on all three:
 * on/off, then "From rates list" or "Set here" (both remembered), then the rate, then overtime.
 */
class ItemRateForm(mode: RateMode, listRateId: String?, private val own: Rate?) {
    var enabled by mutableStateOf(mode != RateMode.Off)
    /** Which source is shown; kept while the rate is off. */
    var useOwn by mutableStateOf(mode == RateMode.Own || (mode == RateMode.Off && own != null && listRateId == null))
    var listRateId by mutableStateOf(listRateId)
    var ownAmount by mutableStateOf(own?.let { formatMoney(it.hourlyCents, "").replace(",", "") }.orEmpty())
    var overtimeOn by mutableStateOf(own?.overtime?.isConfigured == true)
    var daily by mutableStateOf(own?.overtime?.dailyMinutes?.let(::hoursText) ?: if (own?.overtime?.isConfigured == true) "" else "8")
    var weekly by mutableStateOf(own?.overtime?.weeklyMinutes?.let(::hoursText) ?: if (own?.overtime?.isConfigured == true) "" else "40")
    var percent by mutableStateOf((own?.overtime?.percent ?: 150).toString())
    var applyToExisting by mutableStateOf(false)
    /** Copy the rate onto existing entries after saving (null: leave them). */
    var applyTo by mutableStateOf<com.timewatch.shared.data.ApplyRateTo?>(null)

    private val ownCents get() = parseMoneyToCents(ownAmount)
    private val dailyMinutes get() = parseHoursText(daily)
    private val weeklyMinutes get() = parseHoursText(weekly)
    private val percentValue get() = percent.trim().toIntOrNull()?.takeIf { it >= 100 }
    private val overtimeValid
        get() = !overtimeOn || (dailyMinutes.isSuccess && weeklyMinutes.isSuccess && percentValue != null &&
            (dailyMinutes.getOrNull() != null || weeklyMinutes.getOrNull() != null))

    val valid: Boolean
        get() = (ownAmount.isBlank() || ownCents != null) && (ownCents == null || overtimeValid) && when {
            !enabled -> true
            useOwn -> ownCents != null
            else -> listRateId != null
        }

    fun edit(): ItemRateEdit = ItemRateEdit(
        mode = if (!enabled) RateMode.Off else if (useOwn) RateMode.Own else RateMode.List,
        listRateId = listRateId,
        ownCents = ownCents,
        overtime = if (overtimeOn && overtimeValid) Overtime(dailyMinutes.getOrNull(), weeklyMinutes.getOrNull(), percentValue!!) else Overtime.NONE,
        applyToExisting = applyToExisting,
    )

    /** [listOptions]: rates to choose from; [fallback]: what is used when this is off, e.g. "the client's rate". */
    @Composable
    fun Content(listOptions: List<Rate>, currency: String, fallback: String?) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().toggleable(enabled, role = Role.Switch, onValueChange = { enabled = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Default rate", style = MaterialTheme.typography.titleSmall)
                    if (!enabled && fallback != null) Hint("Off: uses $fallback.")
                }
                Switch(checked = enabled, onCheckedChange = null)
            }
            // Greyed out (but still remembered) while the default rate is off.
            Column(Modifier.alpha(if (enabled) 1f else 0.38f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(false to "From rates list", true to "Set here").forEachIndexed { i, (own, label) ->
                        SegmentedButton(
                            selected = useOwn == own,
                            onClick = { useOwn = own },
                            enabled = enabled,
                            shape = SegmentedButtonDefaults.itemShape(i, 2, MaterialTheme.shapes.small),
                        ) { Text(label) }
                    }
                }
                if (!useOwn) {
                    PickerField(
                        label = "Rate",
                        options = listOptions.map { PickerOption(it.id, it.label(currency)) },
                        selectedLabel = listOptions.firstOrNull { it.id == listRateId }?.label(currency),
                        onSelect = { listRateId = it },
                        noneLabel = null,
                        enabled = enabled,
                    )
                    Hint("Overtime comes from the rate on the list.")
                } else {
                    OutlinedTextField(
                        ownAmount, { ownAmount = it },
                        label = { Text("Per hour ($currency)") },
                        singleLine = true,
                        enabled = enabled,
                        isError = enabled && ownAmount.isNotBlank() && ownCents == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier.fillMaxWidth().toggleable(overtimeOn, enabled = enabled, role = Role.Switch, onValueChange = { overtimeOn = it }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Overtime", modifier = Modifier.weight(1f))
                        Switch(checked = overtimeOn, onCheckedChange = null, enabled = enabled)
                    }
                    if (overtimeOn) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                daily, { daily = it }, label = { Text("After h/day") }, singleLine = true, enabled = enabled,
                                isError = dailyMinutes.isFailure, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                weekly, { weekly = it }, label = { Text("After h/week") }, singleLine = true, enabled = enabled,
                                isError = weeklyMinutes.isFailure, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        OutlinedTextField(
                            percent, { percent = it }, label = { Text("Overtime pay (% of rate)") }, singleLine = true, enabled = enabled,
                            isError = percentValue == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Hint("Only for this item and what's under it; not on the rates list.")
                }
            }
        }
    }
}

@Composable
fun rememberItemRateForm(key: String, mode: RateMode, listRateId: String?, own: Rate?): ItemRateForm =
    remember(key) { ItemRateForm(mode, listRateId, own) }

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

private fun hoursText(minutes: Int): String = if (minutes % 60 == 0) "${minutes / 60}" else "%.2f".format(minutes / 60.0).trimEnd('0')

private fun parseHoursText(text: String): Result<Int?> {
    val t = text.trim()
    if (t.isEmpty()) return Result.success(null)
    val minutes = if (':' in t) {
        val (h, m) = t.split(':', limit = 2)
        val hh = h.toIntOrNull()
        val mm = m.toIntOrNull()
        if (hh == null || mm == null || mm !in 0..59) null else hh * 60 + mm
    } else {
        t.replace(',', '.').toDoubleOrNull()?.let { (it * 60).toInt() }
    }
    return if (minutes == null || minutes < 0) Result.failure(IllegalArgumentException()) else Result.success(minutes)
}

/**
 * "Apply to existing entries": nothing, or the entries that are not invoiced, invoiced, or all of them.
 * Each choice is marked with its billing-status color (red, yellow, all three).
 */
@Composable
fun ApplyRatePicker(value: com.timewatch.shared.data.ApplyRateTo?, recursive: Boolean, onChange: (com.timewatch.shared.data.ApplyRateTo?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun colors(v: com.timewatch.shared.data.ApplyRateTo?): List<androidx.compose.ui.graphics.Color> = when (v) {
        null -> emptyList()
        com.timewatch.shared.data.ApplyRateTo.Uninvoiced -> listOf(com.timewatch.app.ui.theme.StatusColors.Unbilled)
        com.timewatch.shared.data.ApplyRateTo.Invoiced -> listOf(com.timewatch.app.ui.theme.StatusColors.Invoiced)
        com.timewatch.shared.data.ApplyRateTo.All -> listOf(
            com.timewatch.app.ui.theme.StatusColors.Unbilled, com.timewatch.app.ui.theme.StatusColors.Invoiced, com.timewatch.app.ui.theme.StatusColors.Paid,
        )
    }
    @Composable
    fun Swatches(v: com.timewatch.shared.data.ApplyRateTo?) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            colors(v).forEach { c -> androidx.compose.foundation.layout.Box(Modifier.padding(end = 2.dp).then(Modifier.size14()).background(c)) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Apply the rate to existing entries", style = MaterialTheme.typography.titleSmall)
        androidx.compose.foundation.layout.Box {
            androidx.compose.material3.OutlinedButton(
                onClick = { open = true },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Swatches(value)
                Text(value?.label ?: "Don't change existing entries", modifier = Modifier.weight(1f).padding(start = 8.dp))
                com.timewatch.app.ui.components.ExpandArrow(open)
            }
            androidx.compose.material3.DropdownMenu(open, onDismissRequest = { open = false }) {
                (listOf<com.timewatch.shared.data.ApplyRateTo?>(null) + com.timewatch.shared.data.ApplyRateTo.entries).forEach { v ->
                    androidx.compose.material3.DropdownMenuItem(
                        leadingIcon = { Swatches(v) },
                        text = { Text(v?.label ?: "Don't change existing entries") },
                        onClick = { onChange(v); open = false },
                    )
                }
            }
        }
        Text(
            if (recursive) "Applies to this item's entries, including those in the projects and tasks under it. Invoices already made keep their totals."
            else "Applies to entries recorded with this rate. Invoices already made keep their totals.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun Modifier.size14(): Modifier = this.then(Modifier.size(14.dp))
