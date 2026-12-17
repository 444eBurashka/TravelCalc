package com.example.travelcalc.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun SwipeExpense(
    id: String,
    expanded: Boolean,
    reveal: (Boolean) -> Unit,
    requestDelete: () -> Unit,
    content: @Composable () -> Unit,
) {
    val width = 112.dp
    val distance = with(LocalDensity.current) { width.toPx() }
    var drag by remember { mutableStateOf<Float?>(null) }
    val resting by animateFloatAsState(
        targetValue = drag ?: if (expanded) -distance else 0f,
        label = "Положение расхода",
    )
    val offset = drag ?: resting
    Box(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).testTag("expense-$id")
            .semantics {
                customActions = listOf(CustomAccessibilityAction("Удалить расход") {
                    requestDelete()
                    true
                })
            }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    drag = ((drag ?: resting) + delta).coerceIn(-distance, 0f)
                },
                onDragStopped = { velocity ->
                    val open = when {
                        velocity < -distance * 3 -> true
                        velocity > distance * 3 -> false
                        else -> (drag ?: resting) < -distance / 2
                    }
                    reveal(open)
                    drag = null
                },
            ),
    ) {
        if (offset < 0f) {
            Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
                Surface(
                    onClick = requestDelete,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.width(width).fillMaxHeight(),
                ) { Box(contentAlignment = Alignment.Center) { Text("Удалить") } }
            }
        }
        Box(Modifier.offset { IntOffset(offset.roundToInt(), 0) }) { content() }
    }
}
