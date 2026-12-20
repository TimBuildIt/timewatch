package com.timewatch.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timewatch.app.ui.home.HomeScreen
import com.timewatch.app.ui.projects.ProjectsScreen
import com.timewatch.app.ui.records.RecordsScreen
import com.timewatch.app.ui.reports.InvoicesScreen
import com.timewatch.app.ui.settings.SettingsScreen
import com.timewatch.app.ui.stats.StatsScreen
import kotlinx.coroutines.flow.Flow

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Records("Records", Icons.AutoMirrored.Filled.List),
    Projects("Clients", Icons.Filled.Groups),
    Statistics("Statistics", Icons.Filled.BarChart),
    Invoices("Invoices", Icons.Filled.Receipt),
    Settings("Settings", Icons.Filled.Settings),
}

@Composable
fun MainScreen(messages: Flow<String>) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    // Tabs opened so far stay composed (hidden when not shown), so each keeps its scroll, selection and drafts.
    val opened = remember { mutableStateListOf(tab) }
    fun open(t: Tab) { if (t !in opened) opened += t; tab = t }
    // Stop & edit from the notification opens the entry on Home.
    val container = (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.timewatch.app.TimewatchApp).container
    val editRequest by container.editRequests.collectAsState()
    LaunchedEffect(editRequest) { if (editRequest != null) open(Tab.Home) }
    val invoiceRequest by container.invoiceRequests.collectAsState()
    LaunchedEffect(invoiceRequest) { if (invoiceRequest != null) open(Tab.Invoices) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(messages) {
        messages.collect { snackbar.showSnackbar(it) }
    }
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { BottomBar(tab) { open(it) } },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            opened.forEach { t ->
                key(t) {
                    val shown = t == tab
                    Box(Modifier.fillMaxSize().placeIf(shown)) {
                        CompositionLocalProvider(LocalTabShown provides shown) {
                            when (t) {
                                Tab.Home -> HomeScreen()
                                Tab.Records -> RecordsScreen()
                                Tab.Projects -> ProjectsScreen()
                                Tab.Statistics -> StatsScreen()
                                Tab.Invoices -> InvoicesScreen()
                                Tab.Settings -> SettingsScreen()
                            }
                        }
                    }
                }
            }
        }
    }
    // A little snow over everything, the tab bar included, at Christmas (drawn only; taps go straight through).
    if (com.timewatch.app.ui.theme.LocalHoliday.current == com.timewatch.app.ui.theme.Holiday.Christmas) {
        com.timewatch.app.ui.theme.Snowfall(Modifier.fillMaxSize())
    }
    }
}

/** True while this tab is the one on screen; back handlers in hidden tabs check it. */
val LocalTabShown = compositionLocalOf { true }

/** Measured but only placed (drawn, touchable) when [shown]. */
private fun Modifier.placeIf(shown: Boolean) = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    layout(p.width, p.height) { if (shown) p.place(0, 0) }
}

/** Bottom navigation with a square selection indicator (Material's NavigationBar forces a pill). */
@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer) {
     Box {
      Column {
        if (com.timewatch.app.ui.theme.LocalHoliday.current == com.timewatch.app.ui.theme.Holiday.Christmas) com.timewatch.app.ui.theme.ChristmasLights()
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(68.dp)) {
            Tab.entries.forEach { tab ->
                val isSelected = tab == selected
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable(role = Role.Tab) { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier
                            .size(width = 48.dp, height = 30.dp)
                            .background(if (isSelected) colors.primary else colors.surfaceContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (tab == Tab.Home && com.timewatch.app.ui.theme.LocalHoliday.current == com.timewatch.app.ui.theme.Holiday.Christmas) com.timewatch.app.ui.theme.MangerIcon else tab.icon,
                            contentDescription = null,
                            tint = if (isSelected) colors.onPrimary else colors.onSurfaceVariant,
                        )
                    }
                    Text(
                        tab.label,
                        fontSize = 11.sp,
                        maxLines = 1,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
      }
      // A little snow piled along the bottom edge at Christmas.
      if (com.timewatch.app.ui.theme.LocalHoliday.current == com.timewatch.app.ui.theme.Holiday.Christmas) {
          com.timewatch.app.ui.theme.SnowDrift(Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
      }
     }
    }
}
