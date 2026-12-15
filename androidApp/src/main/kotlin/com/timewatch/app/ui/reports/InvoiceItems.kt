package com.timewatch.app.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.CatalogViewModel
import com.timewatch.app.ui.components.PickerField
import com.timewatch.app.ui.components.PickerOption
import com.timewatch.app.ui.theme.StatusColors
import com.timewatch.shared.model.Catalog
import com.timewatch.shared.model.InvoiceExtras
import com.timewatch.shared.model.InvoiceItem
import com.timewatch.shared.model.TaxInput
import com.timewatch.shared.model.formatPercent
import com.timewatch.shared.model.parsePercentToThousandths
import com.timewatch.shared.model.parseThousandths
import com.timewatch.shared.money.formatMoney
import com.timewatch.shared.money.parseMoneyToCents
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** A line item as typed, so half-typed numbers ("2.") survive until they are valid. */
private data class ItemDraft(
    val key: String,
    val description: String = "",
    val qty: String = "1",
    val price: String = "",
    val markup: String = "",
    val taxable: Boolean = true,
) {
    val q get() = parseThousandths(qty)?.takeIf { it > 0 }
    val p get() = parseMoneyToCents(price)
    val m get() = if (markup.isBlank()) 0L else parsePercentToThousandths(markup)

    /** Null while something is missing or invalid. */
    fun toItem(): InvoiceItem? {
        val q = q ?: return null
        val p = p ?: return null
        val m = m ?: return null
        if (description.isBlank()) return null
        return InvoiceItem(description.trim(), q, p, m, taxable)
    }
}

@OptIn(ExperimentalUuidApi::class)
private fun newKey() = Uuid.random().toString()

/**
 * Line items (parts, materials…) edited in place, and the tax rate, with the totals they add up to.
 * Swipe an item right to copy it, left to delete it. [workCents] is the time worked; tax is charged
 * on the items ticked taxable. Only complete items go into [onChange].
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
    val drafts = remember { mutableStateListOf<ItemDraft>() }
    val currentExtras by rememberUpdatedState(extras)
    fun publish() = onChange(currentExtras.copy(items = drafts.mapNotNull { it.toItem() }))
    fun update(i: Int, d: ItemDraft) { drafts[i] = d; publish() }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Line items", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { drafts += ItemDraft(newKey()) }, shape = MaterialTheme.shapes.small) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Add item")
                }
            }
            Text(
                if (drafts.isEmpty()) "Parts, materials or anything else to bill besides the time."
                else "Swipe an item right to copy it, left to delete it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            drafts.toList().forEachIndexed { i, d ->
                key(d.key) {
                    SwipeItem(
                        onCopy = { drafts.add(i + 1, d.copy(key = newKey())); publish() },
                        onDelete = { drafts.removeAll { it.key == d.key }; publish() },
                    ) { ItemEditor(d, currency) { update(drafts.indexOfFirst { it.key == d.key }, it) } }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
            }
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                onChange(currentExtras.copy(taxRateId = id, taxName = input.name, taxPercentThousandths = input.percentThousandths))
                            }
                        }
                    },
                    addLabel = { text -> TaxInput.parse(text)?.let { "Add tax ${it.name} ${formatPercent(it.percentThousandths)}".replace("  ", " ") } },
                    addHint = "Name and percent, e.g. Sales 6.25",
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
    }
}

/** One item in two short lines, like an entry: description and amount, then price, quantity, markup and tax. */
@Composable
private fun ItemEditor(d: ItemDraft, currency: String, onChange: (ItemDraft) -> Unit) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Dense(
                d.description, "Description", error = d.description.isBlank() && d.price.isNotBlank(), modifier = Modifier.weight(1f),
                alignEnd = false, keyboardType = KeyboardType.Text,
            ) { onChange(d.copy(description = it)) }
            Text(
                d.toItem()?.let { formatMoney(it.amountCents, currency) } ?: "—",
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 64.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Dense(d.price, "Price", d.price.isNotBlank() && d.p == null, Modifier.weight(1.1f), prefix = currency) { onChange(d.copy(price = it)) }
            Dense(d.qty, "Qty", d.q == null, Modifier.weight(0.8f), prefix = "×") { onChange(d.copy(qty = it)) }
            Dense(d.markup, "Markup", d.m == null, Modifier.weight(0.9f), prefix = "+", suffix = "%") { onChange(d.copy(markup = it)) }
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                Row(
                    Modifier.height(36.dp).toggleable(d.taxable, role = Role.Checkbox, onValueChange = { onChange(d.copy(taxable = it)) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = d.taxable, onCheckedChange = null, modifier = Modifier.size(28.dp))
                    Text("Tax", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** A small boxed text field (36 dp) with an optional prefix/suffix; [placeholder] shows while empty. */
@Composable
private fun Dense(
    value: String,
    placeholder: String,
    error: Boolean,
    modifier: Modifier,
    prefix: String? = null,
    suffix: String? = null,
    alignEnd: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Decimal,
    onChange: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val align = if (alignEnd) TextAlign.End else TextAlign.Start
    BasicTextField(
        value, onChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface, textAlign = align),
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            capitalization = if (keyboardType == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
        ),
        cursorBrush = SolidColor(colors.primary),
        modifier = modifier.height(36.dp).border(1.dp, if (error) colors.error else colors.outline, RectangleShape),
        decorationBox = { inner ->
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (prefix != null && value.isNotEmpty()) Text(prefix, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Box(Modifier.weight(1f), contentAlignment = if (alignEnd) Alignment.CenterEnd else Alignment.CenterStart) {
                    if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    inner()
                }
                if (suffix != null && value.isNotEmpty()) Text(suffix, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        },
    )
}

/** Swipe right to copy, left to delete; the row springs back. */
@Composable
private fun SwipeItem(onCopy: () -> Unit, onDelete: () -> Unit, content: @Composable () -> Unit) {
    val copy by rememberUpdatedState(onCopy)
    val delete by rememberUpdatedState(onDelete)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> copy()
                SwipeToDismissBoxValue.EndToStart -> delete()
                SwipeToDismissBoxValue.Settled -> Unit
            }
            false
        },
        positionalThreshold = { it * 0.35f },
    )
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            val toRight = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            if (state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                Row(
                    Modifier.fillMaxSize().background(if (toRight) StatusColors.PaidOvertime else MaterialTheme.colorScheme.error).padding(horizontal = 20.dp),
                    horizontalArrangement = if (toRight) Arrangement.Start else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (toRight) Icons.Filled.ContentCopy else Icons.Filled.Delete, contentDescription = null, tint = Color.Black)
                    Spacer(Modifier.width(8.dp))
                    Text(if (toRight) "Copy" else "Delete", color = Color.Black, fontWeight = FontWeight.SemiBold)
                }
            }
        },
    ) { Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest) { content() } }
}

@Composable
private fun Total(label: String, cents: Long, currency: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else null, color = if (bold) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(formatMoney(cents, currency), fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold)
    }
}
