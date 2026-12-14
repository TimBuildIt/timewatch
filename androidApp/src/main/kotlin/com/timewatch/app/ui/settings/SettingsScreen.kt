package com.timewatch.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ColorSource
import com.timewatch.app.DarkMode
import com.timewatch.app.TimewatchApp
import com.timewatch.app.ui.theme.dynamicColorAvailable
import kotlinx.datetime.DayOfWeek

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val store = (context.applicationContext as TimewatchApp).container.settings
    val settings by store.settings.collectAsStateWithLifecycle()
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Section("UI colors")
        ColorSource.entries.forEach { source ->
            val enabled = source != ColorSource.Phone || dynamicColorAvailable
            RadioRow(
                label = source.label,
                detail = if (!enabled) "Needs Android 12 or newer" else null,
                selected = settings.colors == source,
                enabled = enabled,
            ) { store.update { it.copy(colors = source) } }
        }

        Section("Theme")
        Choice(DarkMode.entries, settings.darkMode, { it.label }) { mode -> store.update { it.copy(darkMode = mode) } }

        HorizontalDivider()
        Section("First day of the week")
        val days = listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY, DayOfWeek.SATURDAY)
        Choice(days, settings.firstDayOfWeek, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) { day ->
            store.update { it.copy(firstDayOfWeek = day) }
        }

        HorizontalDivider()
        Section("Currency symbol")
        OutlinedTextField(
            value = settings.currency,
            onValueChange = { value -> store.update { it.copy(currency = value.take(4)) } },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        HorizontalDivider()
        Section("About")
        Text("Timewatch $version", style = MaterialTheme.typography.bodyMedium)
        Text(
            "All data is stored on this phone. Connecting to a company server comes in a later version.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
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
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
