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
 * What the calendar pager does when you let go. A flick moves one period in its direction even if it only went a
 * little way; a slow release moves on once it is a fifth of the way over, and goes back otherwise. Either way it
 * glides there from the finger's own speed, so nothing snaps.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@androidx.compose.runtime.Composable
fun rememberPeriodFling(pager: androidx.compose.foundation.pager.PagerState, position: Any?): androidx.compose.foundation.gestures.TargetedFlingBehavior {
    val flick = with(androidx.compose.ui.platform.LocalDensity.current) { 150.dp.toPx() } // per second
    // Remade whenever the calendar moves to a new period ([position]), which renumbers the pages.
    return androidx.compose.runtime.remember(pager, flick, position) {
        object : androidx.compose.foundation.gestures.TargetedFlingBehavior {
            // Where the last glide was headed. A new swipe that cuts it short counts from there, so quick swipes
            // in a row each move one more period.
            var aimed: Int? = null

            override suspend fun androidx.compose.foundation.gestures.ScrollScope.performFling(
                initialVelocity: Float,
                onRemainingDistanceUpdated: (Float) -> Unit,
            ): Float {
                val page = (pager.layoutInfo.pageSize + pager.layoutInfo.pageSpacing).toFloat()
                if (page <= 0f) return initialVelocity
                val start = aimed ?: pager.settledPage
                val pos = pager.currentPage + pager.currentPageOffsetFraction
                val moved = pos - start
                val target = when {
                    initialVelocity > flick -> maxOf(kotlin.math.floor(pos).toInt() + 1, start + 1)
                    initialVelocity < -flick -> minOf(kotlin.math.ceil(pos).toInt() - 1, start - 1)
                    else -> start + (kotlin.math.sign(moved) * kotlin.math.floor(kotlin.math.abs(moved) + 0.8f)).toInt()
                }.coerceIn(0, pager.pageCount - 1)
                val distance = (target - pos) * page
                aimed = target
                // Carry the finger's speed toward the target, but not so much that it overshoots into the next period.
                val velocity = if (initialVelocity * distance > 0f) {
                    initialVelocity.coerceIn(-kotlin.math.abs(distance) * 6f, kotlin.math.abs(distance) * 6f)
                } else 0f
                var done = 0f
                // Runs at normal speed even when the phone has animations turned off (Remove animations, the animator
                // scale, some battery modes): this glide finishes the user's own swipe, and without it the calendar
                // jumps to the next period the moment the finger lifts.
                kotlinx.coroutines.withContext(NormalSpeed) {
                    androidx.compose.animation.core.animate(
                        0f, distance, velocity,
                        androidx.compose.animation.core.spring(
                            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                        ),
                    ) { value, _ ->
                        scrollBy(value - done)
                        done = value
                        onRemainingDistanceUpdated(distance - value)
                    }
                }
                onRemainingDistanceUpdated(0f)
                aimed = null
                return 0f
            }
        }
    }
}

/** Animations in this context ignore the phone's animation speed setting. */
internal object NormalSpeed : androidx.compose.ui.MotionDurationScale {
    override val scaleFactor: Float get() = 1f
}
