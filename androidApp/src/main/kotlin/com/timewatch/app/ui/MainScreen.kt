package com.timewatch.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.timewatch.app.ui.calendar.CalendarScreen
import com.timewatch.app.ui.home.HomeScreen
import com.timewatch.app.ui.records.RecordsScreen
import com.timewatch.app.ui.reports.ReportsScreen
import com.timewatch.app.ui.stats.StatsScreen
import kotlinx.coroutines.flow.Flow

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Records("Records", Icons.AutoMirrored.Filled.List),
    Calendar("Calendar", Icons.Filled.CalendarMonth),
    Statistics("Statistics", Icons.Filled.BarChart),
    Invoices("Invoices", Icons.Filled.Receipt),
}

@Composable
fun MainScreen(messages: Flow<String>) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(messages) {
        messages.collect { snackbar.showSnackbar(it) }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach {
                    NavigationBarItem(
                        selected = tab == it,
                        onClick = { tab = it },
                        icon = { Icon(it.icon, contentDescription = null) },
                        label = { Text(it.label, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.Home -> HomeScreen()
                Tab.Records -> RecordsScreen()
                Tab.Calendar -> CalendarScreen()
                Tab.Statistics -> StatsScreen()
                Tab.Invoices -> ReportsScreen()
            }
        }
    }
}
