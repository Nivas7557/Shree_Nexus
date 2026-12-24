package tv.shree.nexus.ui.components

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import tv.shree.nexus.engine.TvRemoteBridge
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
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlinx.coroutines.delay
import tv.shree.nexus.engine.QrRemoteInputMode
import tv.shree.nexus.engine.TvQrRemoteInputDialog

/**
 * TV Remote-First & Touch-Ready Glass Text Input Control.
 *
 * Guarantees reliable text entry across Android TV D-Pad, hardware keyboards, Phone QR Bridge,
 * and mobile touch screens:
 * - Rests as a single D-Pad focusable control (`displayRequester`) without capturing IME early.
 * - Pressing OK / Center / Enter or tapping mounts `BasicTextField`, latches focus cleanly,
 *   places the cursor at the end, and opens the soft keyboard.
 * - Includes an automatic inline Phone QR Typing trigger (plus Menu-key shortcut) on every field
 *   unless explicitly disabled when an external Phone QR button already sits beside the field.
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
    fontSize: TextUnit = TextUnit.Unspecified,
    cornerRadius: Dp = Dp.Unspecified,
    horizontalPadding: Dp = Dp.Unspecified,
    verticalPadding: Dp = Dp.Unspecified,
    backgroundColor: Color = Color(0x55000000),
    imeAction: ImeAction = ImeAction.Done,
    singleLine: Boolean = true,
    onSubmit: (() -> Unit)? = null,
    onSubmitText: ((String) -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    focusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    leadingIcon: String? = null,
    enableQrInput: Boolean = true,
    qrFieldLabel: String = "",
    qrButtonLabel: String = "QR Input Text",
    trailingContent: (@Composable () -> Unit)? = null
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    val resolvedFontSize = if (fontSize != TextUnit.Unspecified) fontSize else metrics.bodySp
    val resolvedCornerRadius = if (cornerRadius != Dp.Unspecified) cornerRadius else tokens.radiusMd
    val resolvedHorizontalPadding = if (horizontalPadding != Dp.Unspecified) horizontalPadding else metrics.padH * 0.72f
    val resolvedVerticalPadding = if (verticalPadding != Dp.Unspecified) verticalPadding else tokens.spaceSm

    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val latestValue by rememberUpdatedState(value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnSubmit by rememberUpdatedState(onSubmit)
    val latestOnSubmitText by rememberUpdatedState(onSubmitText)

    var isEditing by remember { mutableStateOf(false) }
    var showQrRemoteDialog by remember { mutableStateOf(false) }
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

    // Receive direct QWERTY text_char payloads from TvRemoteBridge while this Compose text field is editing
    val latestSyncedTextFieldValue by rememberUpdatedState(syncedTextFieldValue)
    DisposableEffect(isEditing) {
        if (!isEditing) {
            onDispose { }
        } else {
            val handler: (String) -> Boolean = { incoming ->
                when (incoming) {
                    "\b" -> {
                        val current = latestSyncedTextFieldValue
                        val curText = current.text
                        val start = current.selection.min.coerceIn(0, curText.length)
                        val end = current.selection.max.coerceIn(0, curText.length)
                        val updatedText: String
                        val nextCursor: Int
                        if (end > start) {
                            updatedText = curText.removeRange(start, end)
                            nextCursor = start
                        } else if (start > 0) {
                            updatedText = curText.removeRange(start - 1, start)
                            nextCursor = start - 1
                        } else {
                            updatedText = curText
                            nextCursor = 0
                        }
                        textFieldValueState = TextFieldValue(updatedText, TextRange(nextCursor))
                        if (updatedText != latestValue) {
                            latestOnValueChange(updatedText)
                        }
                        true
                    }
                    "\n", "\r" -> {
                        if (singleLine) {
                            finishEditing(submit = true)
                            true
                        } else {
                            val current = latestSyncedTextFieldValue
                            val curText = current.text
                            val start = current.selection.min.coerceIn(0, curText.length)
                            val end = current.selection.max.coerceIn(0, curText.length)
                            val updatedText = curText.replaceRange(start, end, "\n")
                            textFieldValueState = TextFieldValue(updatedText, TextRange(start + 1))
                            if (updatedText != latestValue) {
                                latestOnValueChange(updatedText)
                            }
                            true
                        }
                    }
                    else -> {
                        val current = latestSyncedTextFieldValue
                        val curText = current.text
                        val start = current.selection.min.coerceIn(0, curText.length)
                        val end = current.selection.max.coerceIn(0, curText.length)
                        val updatedText = curText.replaceRange(start, end, incoming)
                        textFieldValueState = TextFieldValue(updatedText, TextRange(start + incoming.length))
                        if (updatedText != latestValue) {
                            latestOnValueChange(updatedText)
                        }
                        true
                    }
                }
            }
            TvRemoteBridge.registerActiveComposeTextHandler(handler)
            onDispose {
                TvRemoteBridge.unregisterActiveComposeTextHandler(handler)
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
    val isDpadDisplayFocused = isDisplayFocused
    val shape = remember(resolvedCornerRadius) { RoundedCornerShape(resolvedCornerRadius) }
    val fieldFocusScale by animateFloatAsState(
        targetValue = if (isEditing || isDpadDisplayFocused) 1.022f else 1.0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 560f),
        label = "tvTextFieldScale"
    )
    val activeBorder = when {
        isEditing -> palette.accent
        isDpadDisplayFocused -> palette.accent.copy(alpha = 0.95f)
        isEmbeddedTransparent -> Color.Transparent
        else -> palette.glassHairline
    }
    val activeBorderWidth = when {
        isEditing -> tokens.focusBorderWidth
        isDpadDisplayFocused -> tokens.focusBorderWidth * 0.92f
        isEmbeddedTransparent -> 0.dp
        else -> metrics.hairlineWidth
    }
    val effectiveBg = when {
        isEditing -> if (isEmbeddedTransparent) Color(0x55081617) else Color(0xEA081617)
        isDpadDisplayFocused -> if (isEmbeddedTransparent) palette.accent.copy(alpha = 0.14f) else backgroundColor
        else -> backgroundColor
    }

    val displayText = remember(value, visualTransformation) {
        if (value.isEmpty()) {
            ""
        } else {
            visualTransformation.filter(AnnotatedString(value)).text.text
        }
    }

    val scaledModifier = modifier.graphicsLayer {
        scaleX = fieldFocusScale
        scaleY = fieldFocusScale
    }

    val borderedContainer = if (activeBorderWidth > 0.dp) {
        scaledModifier
            .clip(shape)
            .background(effectiveBg, shape)
            .border(activeBorderWidth, activeBorder, shape)
    } else {
        scaledModifier
            .clip(shape)
            .background(effectiveBg, shape)
    }

    // Non-focusable outer frame keeps QR/trailing buttons as true D-Pad siblings (zero nested focusables)
    Row(
        modifier = borderedContainer
            .onPreviewKeyEvent { event ->
                // Swallow trailing Back/Escape KeyUp right after exiting edit mode so parent modals stay open
                if ((event.key == Key.Back || event.key == Key.Escape) &&
                    event.type == KeyEventType.KeyUp &&
                    SystemClock.uptimeMillis() < suppressBackUpUntilMs
                ) {
                    true
                } else if (enableQrInput && !isEditing && isDisplayFocused &&
                    event.type == KeyEventType.KeyDown && event.key == Key.Menu
                ) {
                    // Shortcut: pressing Menu on any focused text field opens Phone QR Typing
                    showQrRemoteDialog = true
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
            .padding(horizontal = resolvedHorizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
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
                .padding(vertical = resolvedVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(tokens.spaceSm)
        ) {
            if (leadingIcon != null) {
                VectorIcon(
                    type = leadingIcon,
                    tint = if (isEditing || isDisplayFocused) palette.accent else palette.textMuted,
                    modifier = Modifier.size(metrics.iconSm)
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
                        fontSize = resolvedFontSize,
                        fontWeight = if (hasValue) FontWeight.Medium else FontWeight.Normal,
                        maxLines = if (singleLine) 1 else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isDpadDisplayFocused) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs * 0.7f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(tokens.radiusSm))
                                .background(palette.accent.copy(alpha = 0.18f))
                                .border(metrics.hairlineWidth, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(tokens.radiusSm))
                                .padding(horizontal = tokens.spaceXs, vertical = tokens.spaceXs * 0.35f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(metrics.statusDotSize * 0.8f)
                                    .clip(CircleShape)
                                    .background(palette.accent)
                            )
                            Text(
                                text = "OK",
                                color = palette.accent,
                                fontSize = metrics.microSp,
                                fontWeight = FontWeight.Bold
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
                        fontSize = resolvedFontSize,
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
                                fontSize = resolvedFontSize,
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

        // Interactive QR Input Text pill embedded as a crisp D-Pad sibling inside text boxes
        if (enableQrInput && !isEditing) {
            Row(
                modifier = Modifier
                    .tvGlassFocusable(
                        palette = palette,
                        isSelected = showQrRemoteDialog,
                        cornerRadius = tokens.radiusSm
                    ) {
                        showQrRemoteDialog = true
                    }
                    .background(palette.accent.copy(alpha = 0.14f), RoundedCornerShape(tokens.radiusSm))
                    .border(
                        metrics.hairlineWidth,
                        palette.accent.copy(alpha = 0.36f),
                        RoundedCornerShape(tokens.radiusSm)
                    )
                    .padding(horizontal = tokens.spaceSm, vertical = tokens.spaceXs * 0.85f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spaceXs)
            ) {
                VectorIcon(
                    type = "QR_CODE",
                    tint = palette.accent,
                    modifier = Modifier.size(metrics.iconXs)
                )
                if (qrButtonLabel.isNotBlank()) {
                    Text(
                        text = qrButtonLabel,
                        color = palette.accent,
                        fontSize = metrics.microSp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }

        // Sibling trailing actions (e.g., Clear / Custom Icon) remain independently D-Pad focusable
        if (trailingContent != null) {
            trailingContent()
        }
    }

    // Universal Phone QR Keyboard Modal that fills and optionally submits this text field over LAN
    if (showQrRemoteDialog) {
        val resolvedLabel = qrFieldLabel.ifBlank { placeholder.take(36) }
        TvQrRemoteInputDialog(
            mode = QrRemoteInputMode.TEXT_INPUT,
            palette = palette,
            fieldLabel = resolvedLabel,
            fieldHint = placeholder,
            initialText = value,
            singleLine = singleLine,
            onReceived = { payload ->
                val incomingText = payload.text
                showQrRemoteDialog = false
                textFieldValueState = TextFieldValue(
                    text = incomingText,
                    selection = TextRange(incomingText.length)
                )
                latestOnValueChange(incomingText)
                restoreNonce++
                if (payload.submitAfterFill) {
                    latestOnSubmit?.invoke()
                    latestOnSubmitText?.invoke(incomingText)
                }
            },
            onDismiss = {
                showQrRemoteDialog = false
                restoreNonce++
            }
        )
    }
}
