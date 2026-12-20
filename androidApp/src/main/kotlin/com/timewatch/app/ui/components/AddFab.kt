package com.timewatch.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import com.timewatch.app.ui.theme.Holiday
import com.timewatch.app.ui.theme.LocalHoliday
import com.timewatch.app.ui.theme.SantaHat

/** The square "+" button used to add things on every tab (wears a Santa hat at Christmas). */
@Composable
fun AddFab(contentDescription: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier) {
        FloatingActionButton(
            onClick = onClick,
            shape = MaterialTheme.shapes.small,
            containerColor = MaterialTheme.colorScheme.primary,
        ) { Icon(Icons.Filled.Add, contentDescription = contentDescription) }
        if (LocalHoliday.current == Holiday.Christmas) {
            // Wider than the button, so the white band overlaps both sides a little and sits on its top edge.
            SantaHat(
                Modifier.matchParentSize().wrapContentSize(Alignment.TopCenter, unbounded = true)
                    .offset(x = 4.dp, y = (-58).dp).rotate(6f),
                width = 66.dp,
            )
        }
    }
}
