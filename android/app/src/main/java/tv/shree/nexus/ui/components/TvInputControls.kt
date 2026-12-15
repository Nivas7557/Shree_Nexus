package tv.shree.nexus.ui.components

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * TV Remote-First & Touch-Ready Glass Text Input Control.
 *
 * Guarantees reliable text entry across Android TV D-Pad, hardware keyboards, Phone QR Bridge,
 * and mobile touch screens:
 * - Rests as a single D-Pad focusable control (`displayRequester`) without capturing IME early.
 * - Pressing OK / Center / Enter or tapping mounts `BasicTextField`, latches focus cleanly
 *   (ignoring Compose's initial Inactive focus callback before `requestFocus()` completes),
 *   places the cursor at the end, and opens the soft keyboard.
 * - Pressing Back / Escape / Done exits editing cleanly, suppresses trailing Back KeyUp so
 *   parent dialogs never dismiss accidentally, and deterministically restores D-Pad focus.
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
    var editorHasGainedFocus by remember { mutableStateOf(false) }
    var isDisplayFocused by remember { mutableStateOf(false) }
    var restoreNonce by remember { mutableIntStateOf(0) }
    var pendingMoveDirection by remember { mutableStateOf<FocusDirection?>(null) }
    var suppressBackUpUntilMs by remember { mutableLongStateOf(0L) }

    var textFieldValueState by remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    val syncedTextFieldValue = if (textFieldValueState.text == value) {
        textFieldValueState
    } else {
        textFieldValueState.copy(text = value, selection = TextRange(value.length))
    }

    val internalDisplayRequester = remember { FocusRequester() }
    val displayRequester = focusRequester ?: internalDisplayRequester
    val editorFocusRequester = remember { FocusRequester() }

    fun startEditing() {
        textFieldValueState = TextFieldValue(
            text = latestValue,
            selection = TextRange(latestValue.length)
        )
        editorHasGainedFocus = false
        isEditing = true
    }

    fun finishEditing(moveAfter: FocusDirection? = null, submit: Boolean = false) {
        if (!isEditing) return
        isEditing = false
        editorHasGainedFocus = false
        keyboardController?.hide()
        pendingMoveDirection = moveAfter
        restoreNonce++
        if (submit) {
            latestOnSubmit?.invoke()
            latestOnSubmitText?.invoke(latestValue)
        }
    }

    // Intercept system/predictive Back while editing so parent dialogs stay open and focus returns to display shell
    BackHandler(enabled = isEditing) {
        suppressBackUpUntilMs = SystemClock.uptimeMillis() + 450L
        finishEditing(submit = false)
    }

    // Acquire editor focus cleanly when entering edit mode and open the soft keyboard
    LaunchedEffect(isEditing) {
        if (isEditing) {
            val retryDelaysMs = longArrayOf(0L, 32L, 72L, 140L)
            for (waitMs in retryDelaysMs) {
                if (waitMs == 0L) {
                    withFrameNanos { }
                } else {
                    delay(waitMs)
                }
                if (!isEditing || editorHasGainedFocus) break
                runCatching { editorFocusRequester.requestFocus() }
            }
            if (isEditing) {
                keyboardController?.show()
            }
        }
    }

    // Deterministically restore D-Pad focus back to the display shell on explicit exit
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

    val isEmbeddedTransparent = backgroundColor == Color.Transparent
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val activeBorder = when {
        isEditing -> palette.accent
        isDisplayFocused -> palette.accent.copy(alpha = 0.92f)
        isEmbeddedTransparent -> Color.Transparent
        else -> palette.glassHairline
    }
    val activeBorderWidth = when {
        isEditing -> 1.8.dp
        isDisplayFocused -> 1.6.dp
        isEmbeddedTransparent -> 0.dp
        else -> 0.85.dp
    }
    val effectiveBg = when {
        isEditing -> if (isEmbeddedTransparent) Color(0x55081617) else Color(0xEA081617)
        isDisplayFocused -> if (isEmbeddedTransparent) palette.accent.copy(alpha = 0.14f) else backgroundColor
        else -> backgroundColor
    }

    val displayText = remember(value, visualTransformation) {
        if (value.isEmpty()) {
            ""
        } else {
            visualTransformation.filter(AnnotatedString(value)).text.text
        }
    }

    val borderedContainer = if (activeBorderWidth > 0.dp) {
        modifier
            .clip(shape)
            .background(effectiveBg, shape)
            .border(activeBorderWidth, activeBorder, shape)
    } else {
        modifier
            .clip(shape)
            .background(effectiveBg, shape)
    }

    // Non-focusable outer frame keeps trailingContent buttons as true D-Pad siblings (zero nested focusables)
    Row(
        modifier = borderedContainer
            .onPreviewKeyEvent { event ->
                // Swallow trailing Back/Escape KeyUp right after exiting edit mode so parent modals stay open
                if ((event.key == Key.Back || event.key == Key.Escape) &&
                    event.type == KeyEventType.KeyUp &&
                    SystemClock.uptimeMillis() < suppressBackUpUntilMs
                ) {
                    true
                } else if (!isEditing && isDisplayFocused && event.type == KeyEventType.KeyDown) {
                    val unicodeChar = event.nativeKeyEvent.unicodeChar
                    // Auto-wake into edit mode when typing printable characters on an external/air-mouse keyboard
                    if (unicodeChar > 31 && unicodeChar != 127 &&
                        event.key != Key.Enter && event.key != Key.NumPadEnter &&
                        event.key != Key.DirectionCenter &&
                        event.key != Key.DirectionUp && event.key != Key.DirectionDown &&
                        event.key != Key.DirectionLeft && event.key != Key.DirectionRight &&
                        event.key != Key.Back && event.key != Key.Escape &&
                        event.key != Key.Tab && event.key != Key.VolumeUp &&
                        event.key != Key.VolumeDown && event.key != Key.VolumeMute
                    ) {
                        val charStr = unicodeChar.toChar().toString()
                        val next = latestValue + charStr
                        textFieldValueState = TextFieldValue(next, selection = TextRange(next.length))
                        onValueChange(next)
                        editorHasGainedFocus = false
                        isEditing = true
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CompositionLocalProvider(LocalTvInputDisplayRequester provides displayRequester) {
        Row(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (!isEditing) {
                        Modifier
                            .focusRequester(displayRequester)
                            .then(focusModifier)
                            .tvInteractive(
                                onFocusStateChanged = { isDisplayFocused = it },
                                onClick = { startEditing() }
                            )
                    } else {
                        Modifier
                    }
                )
                .padding(vertical = verticalPadding),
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val hasValue = displayText.isNotEmpty()
                    Text(
                        text = if (hasValue) displayText else placeholder,
                        color = if (hasValue) Color.White else palette.textMuted,
                        fontSize = fontSize,
                        fontWeight = if (hasValue) FontWeight.Medium else FontWeight.Normal,
                        maxLines = if (singleLine) 1 else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isDisplayFocused) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.accent.copy(alpha = 0.22f))
                                .border(0.7.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                            )
                            Text(
                                text = "Press OK to type",
                                color = palette.accent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            } else {
                BasicTextField(
                    value = syncedTextFieldValue,
                    onValueChange = { next ->
                        textFieldValueState = next
                        if (next.text != value) {
                            onValueChange(next.text)
                        }
                    },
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
                            if (state.isFocused) {
                                editorHasGainedFocus = true
                                keyboardController?.show()
                            } else if (editorHasGainedFocus && isEditing) {
                                // Passive focus loss (e.g., user tapped another field/control): exit edit mode cleanly
                                isEditing = false
                                editorHasGainedFocus = false
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            when (event.key) {
                                Key.Back, Key.Escape -> {
                                    if (event.type == KeyEventType.KeyDown) {
                                        suppressBackUpUntilMs = SystemClock.uptimeMillis() + 450L
                                        finishEditing(submit = false)
                                    }
                                    true
                                }
                                Key.Enter, Key.NumPadEnter -> {
                                    if (singleLine) {
                                        if (event.type == KeyEventType.KeyDown) {
                                            finishEditing(submit = true)
                                        }
                                        true
                                    } else {
                                        false
                                    }
                                }
                                Key.DirectionCenter -> {
                                    if (event.type == KeyEventType.KeyUp) {
                                        keyboardController?.show()
                                    }
                                    false
                                }
                                Key.DirectionUp -> {
                                    if (event.type == KeyEventType.KeyDown) {
                                        finishEditing(moveAfter = FocusDirection.Up)
                                    }
                                    true
                                }
                                Key.DirectionDown -> {
                                    if (event.type == KeyEventType.KeyDown) {
                                        finishEditing(moveAfter = FocusDirection.Down)
                                    }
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
        }
        }

        // Sibling trailing actions (e.g., Clear / QR paste) remain independently D-Pad focusable
        if (trailingContent != null) {
            trailingContent()
        }
    }
}
