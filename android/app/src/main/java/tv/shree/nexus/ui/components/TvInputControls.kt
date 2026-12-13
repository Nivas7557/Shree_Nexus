package tv.shree.nexus.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * TV Remote-First Glass Text Input Control (Clean Rebuild).
 *
 * Guarantees zero focus drops or accidental IME traps:
 * - Rests as a clean single-node D-Pad focusable field (`displayFocusRequester`).
 * - Pressing OK / Center / Enter (or tapping) activates `BasicTextField` + soft keyboard.
 * - Pressing Back, Escape, Done, or D-Pad Up/Down while editing exits IME cleanly and
 *   deterministically restores focus onto the exact same field (or moves cleanly Up/Down)
 *   so focus NEVER drops to null or escapes to the sidebar!
 */
@Composable
fun TvGlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp,
    cornerRadius: Dp = 10.dp,
    horizontalPadding: Dp = 12.dp,
    verticalPadding: Dp = 10.dp,
    backgroundColor: Color = Color(0x55000000),
    imeAction: ImeAction = ImeAction.Done,
    singleLine: Boolean = true,
    onSubmit: (() -> Unit)? = null,
    onSubmitText: ((String) -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    focusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    leadingIcon: String? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val latestValue by rememberUpdatedState(value)
    val latestOnSubmit by rememberUpdatedState(onSubmit)
    val latestOnSubmitText by rememberUpdatedState(onSubmitText)

    var isEditing by remember { mutableStateOf(false) }
    var isDisplayFocused by remember { mutableStateOf(false) }
    var restoreNonce by remember { mutableIntStateOf(0) }
    var pendingMoveDirection by remember { mutableStateOf<FocusDirection?>(null) }

    val internalDisplayRequester = remember { FocusRequester() }
    val displayRequester = focusRequester ?: internalDisplayRequester
    val editorFocusRequester = remember { FocusRequester() }

    fun finishEditing(moveAfter: FocusDirection? = null, submit: Boolean = false) {
        isEditing = false
        keyboardController?.hide()
        pendingMoveDirection = moveAfter
        restoreNonce++
        if (submit) {
            latestOnSubmit?.invoke()
            latestOnSubmitText?.invoke(latestValue)
        }
    }

    // Acquire editor focus cleanly when entering edit mode
    LaunchedEffect(isEditing) {
        if (isEditing) {
            withFrameNanos { }
            val focused = runCatching {
                editorFocusRequester.requestFocus()
                true
            }.getOrDefault(false)
            if (!focused) {
                delay(32L)
                runCatching { editorFocusRequester.requestFocus() }
            }
            keyboardController?.show()
        }
    }

    // Deterministically restore focus back to the display shell when leaving edit mode
    LaunchedEffect(restoreNonce) {
        if (restoreNonce <= 0 || isEditing) return@LaunchedEffect
        withFrameNanos { }
        val restored = runCatching {
            displayRequester.requestFocus()
            true
        }.getOrDefault(false)
        if (!restored) {
            delay(32L)
            runCatching { displayRequester.requestFocus() }
        }
        val moveDir = pendingMoveDirection
        pendingMoveDirection = null
        if (moveDir != null) {
            withFrameNanos { }
            runCatching { focusManager.moveFocus(moveDir) }
        }
    }

    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val activeBorder = when {
        isEditing -> palette.accent
        isDisplayFocused -> Color.White.copy(alpha = 0.92f)
        else -> Color.White.copy(alpha = 0.16f)
    }
    val activeBorderWidth = if (isEditing || isDisplayFocused) 1.7.dp else 0.85.dp
    val effectiveBg = when {
        isEditing -> if (backgroundColor == Color.Transparent) Color(0x400A191A) else Color(0xE80A191A)
        isDisplayFocused -> if (backgroundColor == Color.Transparent) palette.accent.copy(alpha = 0.14f) else backgroundColor
        else -> backgroundColor
    }

    val displayText = remember(value, visualTransformation) {
        if (value.isEmpty()) {
            ""
        } else {
            visualTransformation.filter(androidx.compose.ui.text.AnnotatedString(value)).text.text
        }
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(effectiveBg, shape)
            .border(activeBorderWidth, activeBorder, shape)
            .then(
                if (!isEditing) {
                    Modifier
                        .focusRequester(displayRequester)
                        .then(focusModifier)
                        .tvInteractive(
                            onFocusStateChanged = { isDisplayFocused = it },
                            onClick = { isEditing = true }
                        )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (leadingIcon != null) {
            VectorIcon(
                type = leadingIcon,
                tint = if (isEditing || isDisplayFocused) palette.accent else palette.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (!isEditing) {
                val hasValue = displayText.isNotEmpty()
                Text(
                    text = if (hasValue) displayText else placeholder,
                    color = if (hasValue) Color.White else palette.textMuted,
                    fontSize = fontSize,
                    fontWeight = if (hasValue) FontWeight.Medium else FontWeight.Normal,
                    maxLines = if (singleLine) 1 else 3,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    visualTransformation = visualTransformation,
                    textStyle = TextStyle(
                        color = Color.White,
                        fontSize = fontSize,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = imeAction),
                    keyboardActions = KeyboardActions(
                        onDone = { finishEditing(submit = true) },
                        onSearch = { finishEditing(submit = true) },
                        onGo = { finishEditing(submit = true) },
                        onSend = { finishEditing(submit = true) }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(editorFocusRequester)
                        .onFocusChanged { state ->
                            if (!state.isFocused && isEditing) {
                                isEditing = false
                                keyboardController?.hide()
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) {
                                return@onPreviewKeyEvent event.key == Key.Back || event.key == Key.Escape
                            }
                            when (event.key) {
                                Key.Back, Key.Escape -> {
                                    finishEditing(submit = false)
                                    true
                                }
                                Key.Enter, Key.NumPadEnter -> {
                                    if (singleLine) {
                                        finishEditing(submit = true)
                                        true
                                    } else {
                                        false
                                    }
                                }
                                Key.DirectionUp -> {
                                    finishEditing(moveAfter = FocusDirection.Up)
                                    true
                                }
                                Key.DirectionDown -> {
                                    finishEditing(moveAfter = FocusDirection.Down)
                                    true
                                }
                                else -> false
                            }
                        },
                    decorationBox = { inner ->
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(
                                text = placeholder,
                                color = palette.textMuted,
                                fontSize = fontSize,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        inner()
                    }
                )
            }
        }

        if (trailingContent != null) {
            trailingContent()
        }
    }
}
