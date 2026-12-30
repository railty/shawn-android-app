package com.railty.shawnandroidapp

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A press-and-hold button that tracks the active pointer ID until release or cancellation.
 * Unlike standard Button clickable press tracking, small finger drift or layout changes around
 * the button will not prematurely cancel the hold gesture.
 */
@Composable
fun HoldActionButton(
    isActive: Boolean,
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    idleContainerColor: Color = MaterialTheme.colorScheme.primary,
    idleContentColor: Color = MaterialTheme.colorScheme.onPrimary,
    activeContainerColor: Color = MaterialTheme.colorScheme.error,
    activeContentColor: Color = MaterialTheme.colorScheme.onError,
    shape: Shape = RoundedCornerShape(100.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val currentOnPressStart by rememberUpdatedState(onPressStart)
    val currentOnPressEnd by rememberUpdatedState(onPressEnd)
    val currentEnabled by rememberUpdatedState(enabled)
    var isHeld by remember { mutableStateOf(false) }

    val targetContainerColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        isActive || isHeld -> activeContainerColor
        else -> idleContainerColor
    }
    val targetContentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        isActive || isHeld -> activeContentColor
        else -> idleContentColor
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        label = "holdButtonContainerColor",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        label = "holdButtonContentColor",
    )

    DisposableEffect(Unit) {
        onDispose {
            if (isHeld) {
                isHeld = false
                currentOnPressEnd()
            }
        }
    }

    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .semantics { role = Role.Button }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!currentEnabled) return@awaitEachGesture

                    val pointerId = down.id
                    down.consume()
                    isHeld = true
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnPressStart()

                    try {
                        while (true) {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || !change.pressed) {
                                break
                            }
                            // Consume movement while held so a scrollable parent doesn't hijack the gesture.
                            change.consume()
                        }
                    } finally {
                        isHeld = false
                        currentOnPressEnd()
                    }
                }
            },
        shape = shape,
        color = containerColor,
        shadowElevation = if (isActive || isHeld) 0.dp else 1.dp,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Box(
                modifier = Modifier.padding(contentPadding),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }
    }
}
