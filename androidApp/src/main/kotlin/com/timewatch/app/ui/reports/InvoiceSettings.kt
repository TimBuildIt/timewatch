package com.timewatch.app.ui.reports

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.timewatch.app.AppSettings
import com.timewatch.app.AppContainer
import com.timewatch.shared.model.ContactInfo
import com.timewatch.shared.model.InvoiceTemplate
import com.timewatch.shared.model.LogoImage
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.shared.model.InvoiceExtras
import com.timewatch.shared.report.ExportOptions
import com.timewatch.shared.report.InvoiceHeader
import com.timewatch.shared.report.LogoPosition
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import java.io.ByteArrayOutputStream
import java.io.IOException

private const val MAX_LOGO_SIDE = 400

/** The picked image as a small PNG (at most [MAX_LOGO_SIDE] pixels a side), or null if it couldn't be read. */
private fun readLogo(context: Context, uri: Uri): LogoImage? = try {
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }?.let { original ->
        val scale = minOf(1f, MAX_LOGO_SIDE.toFloat() / maxOf(original.width, original.height))
        val small = if (scale < 1f) Bitmap.createScaledBitmap(original, (original.width * scale).toInt(), (original.height * scale).toInt(), true) else original
        LogoImage(ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
    }
} catch (e: IOException) {
    Log.e("Timewatch", "Logo couldn't be read", e)
    null
} catch (e: SecurityException) {
    Log.e("Timewatch", "Logo couldn't be read", e)
    null
}

/** Export options for an invoice of the company whose [template] this is, billed to [billTo]. */
fun AppSettings.exportOptions(
    template: InvoiceTemplate,
    showAmounts: Boolean,
    showNotes: Boolean,
    extras: InvoiceExtras,
    billTo: ContactInfo,
    created: kotlinx.datetime.LocalDate? = null,
    groupBy: com.timewatch.shared.report.ReportGrouping = com.timewatch.shared.report.ReportGrouping.None,
) = ExportOptions(
    groupBy = groupBy,
    firstDayOfWeek = firstDayOfWeek,
    showAmounts = showAmounts,
    showNotes = showNotes,
    extras = extras,
    columns = template.shownColumns,
    header = InvoiceHeader(
        businessName = template.name,
        business = template.contact,
        logo = template.logo?.takeIf { template.printLogo },
        logoPosition = template.logoPosition,
        billTo = billTo,
        created = created,
    ),
)

/** The invoice settings of [accountId]'s company as a full-screen dialog (opened from the invoice screens). */
@Composable
fun InvoiceSettingsDialog(container: AppContainer, accountId: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            // Edge to edge: keep clear of the status and navigation bars and the keyboard.
            Column(Modifier.systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                    Column {
                        Text("Invoice settings", style = MaterialTheme.typography.titleLarge)
                        Text(container.companyName(accountId), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                    InvoiceSettingsContent(container, accountId)
                }
            }
        }
    }
}

/** Settings › Invoices: with more than one company, first pick whose invoices to set up. */
@Composable
fun InvoiceSettingsPage(container: AppContainer) {
    val companies by container.visibleCompanies.collectAsStateWithLifecycle()
    val working by container.workingAccountId.collectAsStateWithLifecycle()
    var picked by rememberSaveable { mutableStateOf(working) }
    val accountId = if (companies.any { it.id == picked }) picked else working
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (companies.size > 1) {
            com.timewatch.app.ui.components.PickerField(
                label = "Company",
                options = companies.map { com.timewatch.app.ui.components.PickerOption(it.id, it.displayName) },
                selectedLabel = container.companyName(accountId),
                selectedId = accountId,
                onSelect = { id -> if (id != null) picked = id },
                noneLabel = null,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Each company has its own details, logo and columns.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        InvoiceSettingsContent(container, accountId)
    }
}

/** One company's details, logo, columns and their order. Shared by Settings › Invoices and the dialog. */
@Composable
private fun InvoiceSettingsContent(container: AppContainer, accountId: String) = key(accountId) {
    val context = LocalContext.current
    val store = container.settings
    val settings by store.settings.collectAsStateWithLifecycle()
    // Typed into directly and saved behind it, so the cursor never waits for the database.
    var template by remember { mutableStateOf(container.invoiceTemplates.value[accountId] ?: InvoiceTemplate()) }
    fun change(transform: (InvoiceTemplate) -> InvoiceTemplate) {
        val next = transform(template)
        if (next == template) return
        template = next
        container.saveInvoiceTemplate(accountId, next)
    }
    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val picked = readLogo(context, uri)
            if (picked == null) container.showMessage("Couldn't read that picture.") else change { it.copy(logo = picked) }
        }
    }
    val logo = remember(template.logo) { template.logo?.let { BitmapFactory.decodeByteArray(it.png, 0, it.png.size) } }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Company details")
        OutlinedTextField(template.name, { v -> change { it.copy(name = v) } }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            template.contact.address, { v -> change { it.copy(contact = it.contact.copy(address = v)) } },
            label = { Text("Address") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                template.contact.phone, { v -> change { it.copy(contact = it.contact.copy(phone = v)) } },
                label = { Text("Phone") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.weight(1f).onFocusChanged { f ->
                    // Tidied to +1 555-123-4567 when you leave the field.
                    if (!f.isFocused) change { it.copy(contact = it.contact.copy(phone = com.timewatch.shared.model.formatPhone(it.contact.phone))) }
                },
            )
            OutlinedTextField(
                template.contact.email, { v -> change { it.copy(contact = it.contact.copy(email = v)) } },
                label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.weight(1.4f),
            )
        }

        SectionTitle("Logo")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (logo != null) {
                Image(
                    logo.asImageBitmap(), contentDescription = "Logo",
                    modifier = Modifier.size(64.dp).border(1.dp, MaterialTheme.colorScheme.outline, RectangleShape),
                )
            }
            OutlinedButton(onClick = { pickLogo.launch("image/*") }, shape = MaterialTheme.shapes.small) {
                Text(if (logo == null) "Choose logo" else "Change")
            }
            if (logo != null) {
                TextButton(onClick = { change { it.copy(logo = null) } }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (logo != null) {
            Row(
                Modifier.fillMaxWidth().toggleable(template.printLogo, role = Role.Checkbox) { v -> change { it.copy(printLogo = v) } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = template.printLogo, onCheckedChange = null)
                Text("Print the logo on invoices", modifier = Modifier.padding(start = 8.dp))
            }
            com.timewatch.app.ui.components.PickerField(
                label = "Logo position",
                options = LogoPosition.entries.map { com.timewatch.app.ui.components.PickerOption(it.name, it.label) },
                selectedLabel = template.logoPosition.label,
                selectedId = template.logoPosition.name,
                onSelect = { id -> LogoPosition.entries.firstOrNull { it.name == id }?.let { p -> change { it.copy(logoPosition = p) } } },
                noneLabel = null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text("These details print at the top right of invoices, with the logo beside or above them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        SectionTitle("Columns")
        Text(
            "Tick the columns to print and use the arrows to change their order. Notes print on a line under each entry " +
                "(\"Show notes\" on the invoice). Rate and Amount are left out when amounts are hidden.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val columns = template.columns
        fun move(i: Int, by: Int) {
            val j = i + by
            if (j !in columns.indices) return
            val list = columns.toMutableList()
            list[i] = list[j].also { list[j] = list[i] }
            change { it.copy(columns = list) }
        }
        columns.forEachIndexed { i, (column, shown) ->
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = shown, onCheckedChange = { v ->
                    change { t -> t.copy(columns = t.columns.map { if (it.first == column) column to v else it }) }
                })
                Text(
                    column.label, modifier = Modifier.weight(1f),
                    color = if (shown) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = { move(i, -1) }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move ${column.label} up") }
                IconButton(onClick = { move(i, 1) }, enabled = i < columns.lastIndex) { Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move ${column.label} down") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
        TextButton(onClick = { change { it.copy(columns = InvoiceTemplate.defaultColumns()) } }) { Text("Reset columns") }

        SectionTitle("Creating invoices")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Ask before creating an invoice", modifier = Modifier.weight(1f))
            Switch(checked = settings.confirmInvoice, onCheckedChange = { v -> store.update { it.copy(confirmInvoice = v) } })
        }
        // Room under the last setting so it isn't flush with the bottom of the screen.
        Spacer(Modifier.height(48.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
}
