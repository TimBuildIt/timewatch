package com.timewatch.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// ---- Selection: the same on every list.
// A long press starts it. Then the left side of a row adds or removes that row; the right side selects
// (or, on a selected row, unselects) every row from the last one tapped to this one.

@Stable
class ListSelection(private val idsState: androidx.compose.runtime.MutableState<List<String>>, private val anchorState: androidx.compose.runtime.MutableState<String?>) {
    val ids: List<String> get() = idsState.value
    val active: Boolean get() = idsState.value.isNotEmpty()
    val count: Int get() = idsState.value.size
    fun has(id: String) = id in idsState.value
    fun clear() { idsState.value = emptyList(); anchorState.value = null }
    fun set(ids: List<String>) { idsState.value = ids.distinct() }
    fun addAll(ids: List<String>) { idsState.value = (idsState.value + ids).distinct() }
    fun longPress(id: String) = toggle(id)

    private fun toggle(id: String) {
        idsState.value = if (id in idsState.value) idsState.value - id else idsState.value + id
        anchorState.value = id
    }

    /** A tap while selecting; [order] is the rows as listed, for ranges. */
    fun tap(id: String, right: Boolean, order: List<String>) {
        val anchor = anchorState.value
        val a = anchor?.let(order::indexOf) ?: -1
        val b = order.indexOf(id)
        if (!right || a < 0 || b < 0) return toggle(id)
        val range = order.subList(minOf(a, b), maxOf(a, b) + 1)
        idsState.value = if (id in idsState.value) idsState.value.filterNot { it in range } else (idsState.value + range).distinct()
        anchorState.value = id
    }
}

@Composable
fun rememberListSelection(key: String = ""): ListSelection {
    val ids = rememberSaveable(key) { mutableStateOf(listOf<String>()) }
    val anchor = rememberSaveable(key) { mutableStateOf<String?>(null) }
    return remember(ids, anchor) { ListSelection(ids, anchor) }
}

/** Clickable that tells whether the left or right half of the row was tapped. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.sideClickable(onLongClick: (() -> Unit)?, onClick: (right: Boolean) -> Unit): Modifier = composed {
    var downX by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(1) }
    this
        .onSizeChanged { width = it.width.coerceAtLeast(1) }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.firstOrNull()?.let { if (it.pressed && !it.previousPressed) downX = it.position.x }
                }
            }
        }
        .combinedClickable(onClick = { onClick(downX > width / 2f) }, onLongClick = onLongClick)
}

/** The bar shown while rows are selected: close, count, select all, then the list's own [actions]. */
@Composable
fun ListSelectionBar(count: Int, noun: String, onClose: () -> Unit, onSelectAll: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Clear selection") }
                Text("$count $noun", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onSelectAll) { Icon(Icons.Filled.SelectAll, contentDescription = "Select all shown") }
                actions()
            }
            Text(
                SELECTION_HINT,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }
    }
}

const val SELECTION_HINT = "Tap the left side of a row to pick it, the right side to pick everything from the last one you tapped."

// ---- Search and filters: pull the list down at the top to show them.

@Stable
class ListTools(private val shownState: androidx.compose.runtime.MutableState<Boolean>, private val queryState: androidx.compose.runtime.MutableState<String>) {
    var shown: Boolean
        get() = shownState.value
        set(v) { shownState.value = v }
    var query: String
        get() = queryState.value
        set(v) { queryState.value = v }

    /** True when [text] matches the search (always, while it is empty). */
    fun matches(vararg text: String?): Boolean {
        val q = query.trim()
        return q.isEmpty() || text.any { it?.contains(q, ignoreCase = true) == true }
    }
}

@Composable
fun rememberListTools(key: String = ""): ListTools {
    val shown = rememberSaveable(key) { mutableStateOf(false) }
    val query = rememberSaveable(key) { mutableStateOf("") }
    return remember(shown, query) { ListTools(shown, query) }
}

/** Pulling down while the list is already at the top shows the search bar and filters. */
@Composable
fun Modifier.pullToReveal(tools: ListTools): Modifier {
    val threshold = with(LocalDensity.current) { 48.dp.toPx() }
    val connection = remember(tools) {
        object : NestedScrollConnection {
            var pulled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    pulled += available.y
                    if (pulled > threshold) tools.shown = true
                } else if (consumed.y != 0f) {
                    pulled = 0f
                }
                return Offset.Zero
            }
        }
    }
    return nestedScroll(connection)
}

/**
 * The search bar with the list's filter / sort chips under it (styled like the calendar page's).
 * [onClear] resets the filters; the X also hides the panel when nothing is filtered.
 */
@Composable
fun ListToolsPanel(
    tools: ListTools,
    placeholder: String,
    filtered: Boolean = false,
    onClear: (() -> Unit)? = null,
    moreChips: (@Composable RowScope.() -> Unit)? = null,
    chips: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = tools.query,
            onValueChange = { tools.query = it },
            placeholder = { Text(placeholder, maxLines = 1) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = {
                    if (tools.query.isNotEmpty() || filtered) { tools.query = ""; onClear?.invoke() } else tools.shown = false
                }) { Icon(Icons.Filled.Close, contentDescription = if (tools.query.isNotEmpty() || filtered) "Clear search and filters" else "Hide search") }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        )
        ChipRow(Modifier.padding(top = 4.dp), content = chips)
        if (moreChips != null) {
            ChipRow(content = moreChips)
        }
    }
}

/**
 * A row of chips that scrolls sideways when it is wider than the screen. Swiping a chip sideways changes its
 * value only while the row fits; once it has to scroll, a sideways swipe always scrolls the row.
 */
@Composable
fun ChipRow(modifier: Modifier = Modifier, contentPadding: androidx.compose.ui.unit.Dp = 0.dp, content: @Composable RowScope.() -> Unit) {
    val scroll = rememberScrollState()
    androidx.compose.runtime.CompositionLocalProvider(LocalChipRowScrolls provides (scroll.maxValue > 0)) {
        Row(
            modifier.fillMaxWidth().nestedScroll(KeepSideways).horizontalScroll(scroll).padding(horizontal = contentPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** True inside a [ChipRow] that is too wide for the screen: its chips then leave sideways swipes to the row. */
val LocalChipRowScrolls = androidx.compose.runtime.compositionLocalOf { false }

/** A chip row keeps its sideways swipes: reaching its end doesn't flip the page's tabs. */
val KeepSideways = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = Offset(available.x, 0f)
    override suspend fun onPostFling(consumed: androidx.compose.ui.unit.Velocity, available: androidx.compose.ui.unit.Velocity) =
        androidx.compose.ui.unit.Velocity(available.x, 0f)
}
