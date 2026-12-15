package com.timewatch.app.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Swipe sideways to page: a swipe toward the left shows the next page ([onNext]), toward the right
 * the previous one. One page per swipe; taps and vertical scrolling work as usual.
 */
@Composable
fun Modifier.swipePages(onPrevious: () -> Unit, onNext: () -> Unit): Modifier {
    val previous = rememberUpdatedState(onPrevious)
    val next = rememberUpdatedState(onNext)
    val haptics = LocalHapticFeedback.current
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    return pointerInput(Unit) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                if (abs(total) > threshold) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (total < 0) next.value() else previous.value()
                }
            },
        ) { change, dx ->
            change.consume()
            total += dx
        }
    }
}
