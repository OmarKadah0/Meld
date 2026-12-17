package com.meld.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Omar Music: the element sinks a little under the finger and springs back with a slight bounce when released.
 * It only watches the touch, in the last pass, so the click, long press and scrolling around it work as before; a
 * touch that turns into a scroll releases it at once.
 */
fun Modifier.pressBounce(pressedScale: Float = PRESSED_SCALE): Modifier =
    composed {
        var pressed by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(
            targetValue = if (pressed) pressedScale else 1f,
            animationSpec = spring(dampingRatio = BOUNCE_DAMPING, stiffness = Spring.StiffnessMediumLow),
            label = "pressBounce",
        )
        pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                pressed = true
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val ended = event.changes.all { !it.pressed }
                    val scrolled = event.changes.any { it.isConsumed && it.pressed }
                    if (ended || scrolled) break
                }
                pressed = false
            }
        }.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    }

/**
 * Omar Music: the player's artwork at full size while the song plays and drawn back a little while it is paused,
 * moving with a soft spring, so play and pause are felt as well as seen.
 */
fun Modifier.playingArtworkScale(
    isPlaying: Boolean,
    enabled: Boolean = true,
): Modifier =
    composed {
        val scale by animateFloatAsState(
            targetValue = if (!enabled || isPlaying) 1f else PAUSED_ARTWORK_SCALE,
            animationSpec = spring(dampingRatio = ARTWORK_DAMPING, stiffness = Spring.StiffnessLow),
            label = "playingArtworkScale",
        )
        graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    }

/**
 * Omar Music: a bouncy pop when [active] turns on, as a heart does when a song is liked. Nothing moves on the first
 * showing or when it turns off.
 */
fun Modifier.popWhenActivated(active: Boolean): Modifier =
    composed {
        val scale = remember { Animatable(1f) }
        var previous by remember { mutableStateOf(active) }
        LaunchedEffect(active) {
            if (active && !previous) {
                scale.snapTo(POP_START_SCALE)
                scale.animateTo(1f, spring(dampingRatio = POP_DAMPING, stiffness = Spring.StiffnessMedium))
            }
            previous = active
        }
        graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
    }

/**
 * Omar Music: the element rises into place, fading in and growing slightly, the first time it is composed, so
 * cards arrive with motion instead of appearing at once. In scrolling lists a card that comes back into view arrives
 * again.
 */
fun Modifier.appearAnimation(): Modifier =
    composed {
        val progress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            progress.animateTo(1f, spring(dampingRatio = APPEAR_DAMPING, stiffness = Spring.StiffnessLow))
        }
        graphicsLayer {
            val value = progress.value
            alpha = value.coerceIn(0f, 1f)
            translationY = (1f - value) * APPEAR_RISE_DP * density
            val scale = APPEAR_START_SCALE + (1f - APPEAR_START_SCALE) * value
            scaleX = scale
            scaleY = scale
        }
    }

private const val PRESSED_SCALE = 0.94f
private const val APPEAR_DAMPING = 0.75f
private const val APPEAR_RISE_DP = 28f
private const val APPEAR_START_SCALE = 0.92f
private const val POP_START_SCALE = 0.55f
private const val POP_DAMPING = 0.3f
private const val BOUNCE_DAMPING = 0.45f
private const val PAUSED_ARTWORK_SCALE = 0.88f
private const val ARTWORK_DAMPING = 0.7f
