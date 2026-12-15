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
import androidx.compose.runtime.mutableIntStateOf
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
import com.timewatch.app.SettingsStore
import com.timewatch.app.defaultInvoiceColumns
import com.timewatch.shared.model.ContactInfo
import com.timewatch.shared.model.InvoiceExtras
import com.timewatch.shared.report.ExportOptions
import com.timewatch.shared.report.InvoiceHeader
import com.timewatch.shared.report.LogoPosition
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import java.io.File
import java.io.IOException

/** The logo printed on invoices: a small PNG in the app's own storage. */
object InvoiceLogo {
    private const val MAX_SIDE = 400

    fun file(context: Context) = File(context.filesDir, "invoice_logo.png")

    /** Copies the picked image, shrunk to at most [MAX_SIDE] pixels. False if it couldn't be read. */
    fun save(context: Context, uri: Uri): Boolean = try {
        val original = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return false
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(original.width, original.height))
        val small = if (scale < 1f) Bitmap.createScaledBitmap(original, (original.width * scale).toInt(), (original.height * scale).toInt(), true) else original
        file(context).outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
        true
    } catch (e: IOException) {
        Log.e("Timewatch", "Logo save failed", e)
        false
    } catch (e: SecurityException) {
        Log.e("Timewatch", "Logo save failed", e)
        false
    }

    fun remove(context: Context) {
        file(context).delete()
    }
}

/** Export options for an invoice from the invoice settings, billed to [billTo]. */
fun AppSettings.exportOptions(
    context: Context,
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
    columns = shownInvoiceColumns,
    header = InvoiceHeader(
        businessName = businessName,
        business = business,
        logoPath = InvoiceLogo.file(context).takeIf { hasLogo && printLogo && it.exists() }?.absolutePath,
        logoPosition = logoPosition,
        billTo = billTo,
        created = created,
    ),
)

/** Invoice settings as a full-screen dialog (opened from the invoice screens). */
@Composable
fun InvoiceSettingsDialog(settings: AppSettings, store: SettingsStore, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            // Edge to edge: keep clear of the status and navigation bars and the keyboard.
            Column(Modifier.systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                    Text("Invoice settings", style = MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                    InvoiceSettingsContent(settings, store)
                }
            }
        }
    }
}

/** Your business, logo, columns and their order. Shared by Settings › Invoices and the dialog. */
@Composable
fun InvoiceSettingsContent(settings: AppSettings, store: SettingsStore) {
    val context = LocalContext.current
    // Bumped when the logo file changes so the preview reloads.
    var logoVersion by remember { mutableIntStateOf(0) }
    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && InvoiceLogo.save(context, uri)) {
            store.update { it.copy(hasLogo = true) }
            logoVersion++
        }
    }
    val logo = remember(settings.hasLogo, logoVersion) {
        InvoiceLogo.file(context).takeIf { settings.hasLogo && it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Your business")
        OutlinedTextField(settings.businessName, { v -> store.update { it.copy(businessName = v) } }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            settings.business.address, { v -> store.update { it.copy(business = it.business.copy(address = v)) } },
            label = { Text("Address") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                settings.business.phone, { v -> store.update { it.copy(business = it.business.copy(phone = v)) } },
                label = { Text("Phone") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.weight(1f).onFocusChanged { f ->
                    // Tidied to +1 555-123-4567 when you leave the field.
                    if (!f.isFocused) store.update { it.copy(business = it.business.copy(phone = com.timewatch.shared.model.formatPhone(it.business.phone))) }
                },
            )
            OutlinedTextField(
                settings.business.email, { v -> store.update { it.copy(business = it.business.copy(email = v)) } },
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
                TextButton(onClick = { InvoiceLogo.remove(context); store.update { it.copy(hasLogo = false) } }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (logo != null) {
            Row(
                Modifier.fillMaxWidth().toggleable(settings.printLogo, role = Role.Checkbox) { v -> store.update { it.copy(printLogo = v) } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = settings.printLogo, onCheckedChange = null)
                Text("Print the logo on invoices", modifier = Modifier.padding(start = 8.dp))
            }
            com.timewatch.app.ui.components.PickerField(
                label = "Logo position",
                options = LogoPosition.entries.map { com.timewatch.app.ui.components.PickerOption(it.name, it.label) },
                selectedLabel = settings.logoPosition.label,
                selectedId = settings.logoPosition.name,
                onSelect = { id -> LogoPosition.entries.firstOrNull { it.name == id }?.let { p -> store.update { it.copy(logoPosition = p) } } },
                noneLabel = null,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text("Your details print at the top right of invoices, with the logo beside or above them.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        SectionTitle("Columns")
        Text(
            "Tick the columns to print and use the arrows to change their order. Notes print on a line under each entry " +
                "(\"Show notes\" on the invoice). Rate and Amount are left out when amounts are hidden.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val columns = settings.invoiceColumns
        fun move(i: Int, by: Int) {
            val j = i + by
            if (j !in columns.indices) return
            val list = columns.toMutableList()
            list[i] = list[j].also { list[j] = list[i] }
            store.update { it.copy(invoiceColumns = list) }
        }
        columns.forEachIndexed { i, (column, shown) ->
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = shown, onCheckedChange = { v ->
                    store.update { s -> s.copy(invoiceColumns = s.invoiceColumns.map { if (it.first == column) column to v else it }) }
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
        TextButton(onClick = { store.update { it.copy(invoiceColumns = defaultInvoiceColumns()) } }) { Text("Reset columns") }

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
