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
import kotlin.math.sign
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch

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

/**
 * Pages that follow the finger and slide in from the side they were swiped from. [page] identifies the
 * page shown; [compare] says whether a new page lies after (> 0) or before (< 0) the old one; 0 cross-fades.
 */
@Composable
fun <K> SlidingPages(
    page: K,
    compare: (new: K, old: K) -> Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (K) -> Unit,
) {
    val previous = rememberUpdatedState(onPrevious)
    val next = rememberUpdatedState(onNext)
    val haptics = LocalHapticFeedback.current
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .clipToBounds()
            .pointerInput(Unit) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragCancel = { scope.launch { drag.animateTo(0f) } },
                    onDragEnd = {
                        if (abs(total) > threshold) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (total < 0) next.value() else previous.value()
                        }
                        // Eases back while the new page slides in, so nothing jumps.
                        scope.launch { drag.animateTo(0f, tween(SLIDE_MS)) }
                    },
                ) { change, dx ->
                    change.consume()
                    total += dx
                    scope.launch { drag.snapTo(total * 0.6f) }
                }
            },
    ) {
        AnimatedContent(
            targetState = page,
            modifier = Modifier.graphicsLayer { translationX = drag.value },
            transitionSpec = {
                val dir = compare(targetState, initialState).sign
                if (dir == 0) fadeIn(tween(SLIDE_MS)) togetherWith fadeOut(tween(SLIDE_MS))
                else slideInHorizontally(tween(SLIDE_MS)) { w -> dir * w } togetherWith slideOutHorizontally(tween(SLIDE_MS)) { w -> -dir * w }
            },
            label = "pages",
        ) { k -> content(k) }
    }
}

private const val SLIDE_MS = 260
