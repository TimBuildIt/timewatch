package com.timewatch.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.timewatch.app.SwipeAction
import com.timewatch.shared.model.BillingStatus

/**
 * Wraps a row so swiping it runs [left] (swipe toward the left) or [right] (toward the right).
 * The row always springs back; the action itself decides what happens (e.g. delete asks first).
 */
@Composable
fun SwipeActionsRow(
    left: SwipeAction,
    right: SwipeAction,
    onAction: (SwipeAction) -> Unit,
    content: @Composable () -> Unit,
) {
    if (left == SwipeAction.None && right == SwipeAction.None) {
        content()
        return
    }
    val currentOnAction = rememberUpdatedState(onAction)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.EndToStart -> if (left != SwipeAction.None) currentOnAction.value(left)
                SwipeToDismissBoxValue.StartToEnd -> if (right != SwipeAction.None) currentOnAction.value(right)
                SwipeToDismissBoxValue.Settled -> Unit
            }
            false // never stay swiped away
        },
        positionalThreshold = { it * 0.35f },
    )
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = right != SwipeAction.None,
        enableDismissFromEndToStart = left != SwipeAction.None,
        backgroundContent = {
            val toRight = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val action = if (toRight) right else left
            if (state.dismissDirection != SwipeToDismissBoxValue.Settled && action != SwipeAction.None) {
                Row(
                    Modifier.fillMaxSize().background(action.color()).padding(horizontal = 20.dp),
                    horizontalArrangement = if (toRight) Arrangement.Start else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(action.icon(), contentDescription = null, tint = Color.Black)
                    Spacer(Modifier.width(8.dp))
                    Text(action.shortLabel(), color = Color.Black, fontWeight = FontWeight.SemiBold)
                }
            }
        },
    ) { content() }
}

@Composable
private fun SwipeAction.color(): Color = when (this) {
    SwipeAction.Delete -> MaterialTheme.colorScheme.error
    SwipeAction.Resume -> MaterialTheme.colorScheme.primary
    SwipeAction.MarkPaid -> BillingStatus.Paid.color()
    SwipeAction.MarkUnbilled -> BillingStatus.Unbilled.color()
    SwipeAction.MarkInvoiced -> BillingStatus.Invoiced.color()
    SwipeAction.None -> Color.Transparent
}

private fun SwipeAction.icon(): ImageVector = when (this) {
    SwipeAction.Delete -> Icons.Filled.Delete
    SwipeAction.Resume -> Icons.Filled.PlayArrow
    SwipeAction.MarkPaid -> Icons.Filled.Done
    SwipeAction.MarkUnbilled -> Icons.Filled.Undo
    SwipeAction.MarkInvoiced, SwipeAction.None -> Icons.Filled.Receipt
}

private fun SwipeAction.shortLabel(): String = when (this) {
    SwipeAction.Resume -> "Resume"
    else -> label
}
