package com.timewatch.app.ui.reports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.components.DialogButtonRow
import com.timewatch.app.ui.components.PickerField
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.InvoiceExtras
import com.timewatch.shared.model.InvoiceItem
import com.timewatch.shared.model.TaxInput
import com.timewatch.shared.model.formatPercent
import com.timewatch.shared.model.formatThousandths
import com.timewatch.shared.model.itemAmount
import com.timewatch.shared.model.parsePercentToThousandths
import com.timewatch.shared.model.parseThousandths
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.money.parseMoneyToCents

/**
 * Line items (parts, materials…) and the tax rate of a new invoice, with the totals they add up to.
 * [workCents] is the time worked; tax is charged on the items ticked taxable.
 */
@Composable
fun InvoiceItemsCard(
    extras: InvoiceExtras,
    workCents: Long,
    catalog: Catalog,
    catalogVm: CatalogViewModel,
    currency: String,
    onChange: (InvoiceExtras) -> Unit,
) {
    // Index of the item being edited; -1 adds a new one.
    var editing by remember { mutableStateOf<Int?>(null) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Line items", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { editing = -1 }, shape = MaterialTheme.shapes.small) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Add item")
                }
            }
            if (extras.items.isEmpty()) {
                Text(
                    "Parts, materials or anything else to bill besides the time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            extras.items.forEachIndexed { i, item ->
                Row(Modifier.fillMaxWidth().clickable { editing = i }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.description, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            buildString {
                                append("${formatThousandths(item.quantityThousandths)} × ${formatMoney(item.unitCents, currency)}")
                                if (item.markupThousandths > 0) append(" + ${formatPercent(item.markupThousandths)} markup")
                                if (item.taxable) append(" · taxable")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(formatMoney(item.amountCents, currency), fontWeight = FontWeight.SemiBold)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
            PickerField(
                label = "Tax",
                options = catalog.activeTaxRates.map { PickerOption(it.id, it.label()) },
                selectedLabel = catalog.taxRate(extras.taxRateId)?.label(),
                selectedId = extras.taxRateId,
                onSelect = { id ->
                    val rate = catalog.taxRate(id)
                    onChange(extras.copy(taxRateId = rate?.id, taxName = rate?.name.orEmpty(), taxPercentThousandths = rate?.percentThousandths))
                },
                noneLabel = "No tax",
                onAdd = { text ->
                    TaxInput.parse(text)?.let { input ->
                        catalogVm.addTaxRate(input) { id ->
                            onChange(extras.copy(taxRateId = id, taxName = input.name, taxPercentThousandths = input.percentThousandths))
                        }
                    }
                },
                addLabel = { text -> TaxInput.parse(text)?.let { "Add tax ${it.name} ${formatPercent(it.percentThousandths)}".replace("  ", " ") } },
                addHint = "Type a name and percent, e.g. Sales 6.25",
                modifier = Modifier.fillMaxWidth(),
            )
            Total("Time", workCents, currency)
            if (extras.items.isNotEmpty()) Total("Items", extras.itemsCents, currency)
            if (extras.taxPercentThousandths != null) {
                Total("${extras.taxLabel()} on ${formatMoney(extras.taxableCents, currency)}", extras.taxCents, currency)
            }
            Total("Invoice total", workCents + extras.itemsCents + extras.taxCents, currency, bold = true)
        }
    }

    editing?.let { index ->
        ItemDialog(
            item = extras.items.getOrNull(index),
            currency = currency,
            onSave = { item ->
                val list = extras.items.toMutableList()
                if (index in list.indices) list[index] = item else list += item
                onChange(extras.copy(items = list))
                editing = null
            },
            onDelete = if (index >= 0) ({ onChange(extras.copy(items = extras.items.filterIndexed { i, _ -> i != index })); editing = null }) else null,
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun Total(label: String, cents: Long, currency: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else null, color = if (bold) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(formatMoney(cents, currency), fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold)
    }
}

@Composable
private fun ItemDialog(item: InvoiceItem?, currency: String, onSave: (InvoiceItem) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var description by remember { mutableStateOf(item?.description.orEmpty()) }
    var qty by remember { mutableStateOf(item?.let { formatThousandths(it.quantityThousandths) } ?: "1") }
    var price by remember { mutableStateOf(item?.let { formatMoney(it.unitCents, "").replace(",", "") }.orEmpty()) }
    var markup by remember { mutableStateOf(item?.markupThousandths?.takeIf { it > 0 }?.let(::formatThousandths).orEmpty()) }
    var taxable by remember { mutableStateOf(item?.taxable ?: true) }
    val q = parseThousandths(qty)?.takeIf { it > 0 }
    val p = parseMoneyToCents(price)
    val m = if (markup.isBlank()) 0L else parsePercentToThousandths(markup)
    val valid = description.isNotBlank() && q != null && p != null && m != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item == null) "Add line item" else "Edit line item") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(description, { description = it }, label = { Text("Description") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        qty, { qty = it }, label = { Text("Qty") }, singleLine = true, isError = q == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(0.8f),
                    )
                    OutlinedTextField(
                        price, { price = it }, label = { Text("Unit price") }, singleLine = true, isError = price.isNotBlank() && p == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1.2f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        markup, { markup = it }, label = { Text("Markup") }, suffix = { Text("%") }, singleLine = true, isError = m == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f),
                    )
                    Row(
                        Modifier.weight(1f).toggleable(taxable, role = Role.Checkbox, onValueChange = { taxable = it }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = taxable, onCheckedChange = null)
                        Text("Taxable", modifier = Modifier.padding(start = 8.dp))
                    }
                }
                if (q != null && p != null && m != null) {
                    Text("Amount ${formatMoney(itemAmount(q, p, m), currency)}", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            DialogButtonRow(onDelete = onDelete) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(enabled = valid, onClick = { onSave(InvoiceItem(description.trim(), q!!, p!!, m!!, taxable)) }) { Text("Save") }
            }
        },
    )
}
