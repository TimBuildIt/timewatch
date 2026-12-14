package com.timewatch.app.ui.records

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timewatch.app.ui.EntriesViewModel
import com.timewatch.app.ui.EntryItem
import com.timewatch.app.ui.Fmt
import com.timewatch.app.ui.LocalDateSaver
import com.timewatch.app.ui.appViewModel
import com.timewatch.app.ui.components.EditTarget
import com.timewatch.app.ui.components.EntryEditor
import com.timewatch.app.ui.components.EntryRow
import com.timewatch.app.ui.components.MonthSwitcher
import com.timewatch.app.ui.rememberNow
import com.timewatch.shared.model.totalWorked
import com.timewatch.shared.time.formatDecimalHours
import com.timewatch.shared.time.formatHm
import kotlinx.datetime.Clock

@Composable
fun RecordsScreen() {
    val vm = appViewModel { EntriesViewModel(it) }
    val periods = remember { vm.periods }
    val now by rememberNow()
    var month by rememberSaveable(stateSaver = LocalDateSaver) {
        mutableStateOf(periods.monthStart(periods.dateOf(Clock.System.now())))
    }
    val range = remember(month) { periods.month(month) }
    val entries by remember(range) { vm.observe(range) }.collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<EditTarget?>(null) }

    val byDay = remember(entries) {
        entries.groupBy { periods.dateOf(it.start) }.toSortedMap(compareByDescending { it })
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
            item { MonthSwitcher(month) { month = it } }
            item {
                val total = entries.totalWorked(range, now)
                Text(
                    "Month total ${total.formatHm()}  (${total.formatDecimalHours()} h)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (entries.isEmpty()) {
                item {
                    Text(
                        "No entries this month. Tap + to add one.",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            byDay.forEach { (date, dayEntries) ->
                item(key = "day-$date") {
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 24.dp, top = 12.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(Fmt.dayLong(date), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(
                            dayEntries.totalWorked(periods.day(date), now).formatHm(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                items(dayEntries, key = { it.id }) { entry ->
                    EntryRow(EntryItem.of(entry, now), periods.timeZone, onClick = { editing = EditTarget.Existing(entry) })
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
        FloatingActionButton(
            onClick = { editing = EditTarget.New },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Filled.Add, contentDescription = "Add entry") }
    }

    editing?.let { EntryEditor(it, vm, periods.timeZone, onClose = { editing = null }) }
}
