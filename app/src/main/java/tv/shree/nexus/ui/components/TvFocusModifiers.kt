package tv.shree.nexus.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object NexusColors {
    val BgRoot = Color(0xFF090C11)
    val BgRail = Color(0xFF0D1118)
    val BgWorkspace = Color(0xFF121720)
    val BgCard = Color(0xFF1A202C)
    val BgCardHover = Color(0xFF232B3A)
    val BorderSubtle = Color(0xFF283142)
    val TextPrimary = Color(0xFFF3F6FA)
    val TextSecondary = Color(0xFF9AA5B8)
    val TextMuted = Color(0xFF6B768A)
    val CyanAccent = Color(0xFF00D8FF)
    val GreenAccent = Color(0xFF2EE59D)
    val DangerAccent = Color(0xFFFF4D5A)
}

/**
 * TV-First reusable focus modifier:
 * Smooth subtle scale + glowing accent border + clean background transition for D-Pad remotes.
 */
fun Modifier.tvFocusable(
    accentColor: Color,
    isSelected: Boolean = false,
    cornerRadius: Dp = 10.dp,
    normalBg: Color = NexusColors.BgCard,
    selectedBg: Color = accentColor.copy(alpha = 0.18f),
    focusedBg: Color = NexusColors.BgCardHover,
    scaleOnFocus: Float = 1.03f,
    onFocusStateChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) scaleOnFocus else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "tvFocusScale"
    )
    val shape = RoundedCornerShape(cornerRadius)
    val bg = when {
        isFocused -> focusedBg
        isSelected -> selectedBg
        else -> normalBg
    }
    val borderColor = when {
        isFocused -> accentColor
        isSelected -> accentColor.copy(alpha = 0.55f)
        else -> NexusColors.BorderSubtle
    }
    val borderWidth = if (isFocused) 2.dp else 1.dp

    this
        .scale(scale)
        .clip(shape)
        .background(bg, shape)
        .border(borderWidth, borderColor, shape)
        .onFocusChanged { state ->
            isFocused = state.isFocused
            onFocusStateChanged?.invoke(state.isFocused)
        }
        .focusable()
        .clickable { onClick() }
}
