package com.timewatch.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The slider at the right edge of a long list, like a camera roll's. It shows up while the list scrolls
 * and fades a moment after. Holding it makes it bigger and shows where you are, in the list's own sort
 * ([label] of the top line's key: a date, a name, an amount); dragging it moves through the list.
 * Lines whose [label] is null (headers, search bar) are skipped for the popup.
 *
 * Put it in the same Box as the list, after it.
 */
@Composable
fun FastScroller(state: LazyListState, modifier: Modifier = Modifier, label: (key: Any) -> String?) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var held by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    val scrolling = state.isScrollInProgress
    LaunchedEffect(scrolling, held) {
        if (scrolling || held) shown = true else { delay(1500); shown = false }
    }
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo
    if (visible.isEmpty()) return
    // Heights of the lines seen so far (a header can be far taller than a row); unseen ones count as the
    // average. Positions go by pixels, so the thumb moves evenly however tall each line is.
    val sizes = remember(state, total) { HashMap<Int, Int>() }
    visible.forEach { sizes[it.index] = it.size }
    val average = sizes.values.average().toFloat()
    fun offsetOf(index: Int): Float {
        var sum = 0f
        for (i in 0 until index) sum += sizes[i]?.toFloat() ?: average
        return sum
    }
    val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    val content = offsetOf(total) + info.beforeContentPadding + info.afterContentPadding
    val scrollable = (content - viewport).coerceAtLeast(1f)
    // Only worth it when the list is a good bit longer than the screen.
    if (content < viewport * 1.5f || total <= visible.size + 2) return
    val alpha by animateFloatAsState(if (shown) 1f else 0f, label = "fastScrollAlpha")
    if (!shown && alpha == 0f) return

    val progress = ((offsetOf(state.firstVisibleItemIndex) + state.firstVisibleItemScrollOffset) / scrollable).coerceIn(0f, 1f)
    val thumbWidth by animateDpAsState(if (held) 14.dp else 6.dp, label = "thumbWidth")
    val thumbHeight by animateDpAsState(if (held) 64.dp else 48.dp, label = "thumbHeight")
    val density = LocalDensity.current
    // While held, the thumb sits under the finger.
    var fingerFraction by remember { mutableStateOf<Float?>(null) }

    BoxWithConstraints(modifier.fillMaxHeight().width(160.dp).alpha(alpha)) {
        val trackPx = with(density) { maxHeight.toPx() }
        val thumbPx = with(density) { thumbHeight.toPx() }
        val thumbY = ((if (held) fingerFraction else null) ?: progress) * (trackPx - thumbPx)
        val latest = rememberUpdatedState(Triple(trackPx, thumbPx, scrollable))

        fun jumpTo(y: Float) {
            val (track, thumb, range) = latest.value
            val fraction = ((y - thumb / 2) / (track - thumb).coerceAtLeast(1f)).coerceIn(0f, 1f)
            fingerFraction = fraction
            // The line at that many pixels down, and how far into it.
            val target = fraction * range
            var acc = 0f
            var index = 0
            while (index < total - 1) {
                val size = sizes[index]?.toFloat() ?: average
                if (acc + size > target) break
                acc += size
                index++
            }
            scope.launch { state.scrollToItem(index, (target - acc).roundToInt().coerceAtLeast(0)) }
        }

        // The popup: where the top of the view is, in the list's sort.
        if (held) {
            val text = visible.firstNotNullOfOrNull { label(it.key) }
            if (text != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = MaterialTheme.shapes.extraSmall,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset { IntOffset(-with(density) { (thumbWidth + 36.dp).roundToPx() }, (thumbY + thumbPx / 2 - with(density) { 20.dp.toPx() }).roundToInt()) },
                ) {
                    Text(
                        text,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }

        // The touch strip along the edge; holding anywhere on it grabs the slider.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxHeight()
                .width(28.dp)
                .pointerInput(state) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        held = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        jumpTo(down.position.y)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            change.consume()
                            jumpTo(change.position.y)
                        }
                        held = false
                    }
                },
        ) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, thumbY.roundToInt()) }
                    .padding(end = 4.dp)
                    .size(width = thumbWidth, height = thumbHeight)
                    .background(if (held) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)),
            )
        }
    }
}

