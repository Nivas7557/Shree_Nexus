package tv.shree.nexus.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Dedicated Android TV D-Pad & Hybrid Touch Navigation Engine for ShreeNexus.
 *
 * Design principles:
 * 1. Single Focus Target per interactive element (never chain `.focusable()` + `.clickable()`).
 * 2. Natural spatial D-Pad traversal using Compose `focusGroup()` & `focusRestorer()`.
 * 3. Zero focus leaks into offscreen KeepAlive panes or modal scrim backdrops.
 * 4. Smooth automatic initial focus on app launch, fullscreen players, and floating drawers/dialogs.
 * 5. Zero-trap D-Pad TextFields where Up/Down naturally exits to neighboring TV controls.
 */

/**
 * Single unified focus + click target for Android TV D-Pad (Center/Enter/NumPadEnter) and Touch.
 * Eliminates the classic Compose double-focus trap where `.focusable()` before `.clickable()`
 * intercepts focus while leaving the click handler on a second unreachable focus node.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tvSingleFocusClickable(
    enabled: Boolean = true,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val base = this.onFocusChanged { state ->
        onFocusChanged?.invoke(state.isFocused)
    }
    if (onLongClick != null) {
        base.combinedClickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick
        )
    } else {
        base.clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
    }
}

/**
 * Prevents a Material3 Switch (or decorative child control) inside an already-focusable toggle row
 * from creating a redundant second D-Pad focus stop. Touch taps still work normally.
 */
fun Modifier.tvNonFocusableChild(): Modifier = this.focusProperties {
    canFocus = false
}

/**
 * Isolates inactive KeepAlive panes from Compose's 2D D-Pad focus search so arrows NEVER jump
 * into hidden offscreen tabs.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvKeepAliveFocusIsolation(isActive: Boolean): Modifier = this
    .focusProperties {
        canFocus = isActive
        enter = { if (isActive) FocusRequester.Default else FocusRequester.Cancel }
    }
    .focusGroup()

/**
 * Marks a logical TV region (Sidebar, Toolbar, Content Grid, Modal Drawer) so D-Pad remembers the
 * last focused child when navigating back into it naturally.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvFocusSection(
    fallbackRequester: (() -> FocusRequester)? = null
): Modifier = this
    .then(
        if (fallbackRequester != null) {
            Modifier.focusRestorer(fallbackRequester)
        } else {
            Modifier.focusRestorer()
        }
    )
    .focusGroup()

/**
 * Touch-only modal scrim backdrop: tapping outside dismisses on phones/tablets,
 * while remaining completely invisible to Android TV D-Pad focus traversal.
 */
fun Modifier.tvModalBackdrop(onDismiss: () -> Unit): Modifier = this
    .focusProperties { canFocus = false }
    .pointerInput(onDismiss) {
        detectTapGestures { onDismiss() }
    }

/**
 * Scopes D-Pad navigation cleanly inside a floating modal/drawer/dialog:
 * - Absorbs stray taps inside the card so they don't hit the backdrop.
 * - Groups focus naturally inside the drawer.
 * - Handles hardware Back / Escape cleanly.
 */
fun Modifier.tvModalCardContainer(
    focusRequester: FocusRequester? = null,
    onDismiss: (() -> Unit)? = null
): Modifier = this
    .pointerInput(Unit) {
        detectTapGestures { /* consume background tap inside card */ }
    }
    .then(
        if (onDismiss != null) {
            Modifier.onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.Escape)
                ) {
                    onDismiss()
                    true
                } else {
                    false
                }
            }
        } else {
            Modifier
        }
    )
    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
    .focusGroup()

/**
 * Gently moves focus to [focusRequester] once the composition settles on screen.
 * Safe across rapid recompositions — never throws if a node hasn't attached yet.
 */
@Composable
fun TvAutoFocusEffect(
    focusRequester: FocusRequester,
    enabled: Boolean = true,
    vararg keys: Any?
) {
    LaunchedEffect(enabled, *keys) {
        if (!enabled) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }
}

/**
 * Android TV D-Pad friendly single-line glass text input:
 * - Shows a crisp shining focus border when highlighted via TV remote.
 * - Pressing Up or Down on D-Pad exits the text field naturally to adjacent controls (zero trap!).
 * - Pressing Center/Enter submits or opens soft keyboard smoothly.
 */
@Composable
fun TvGlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 12.sp,
    cornerRadius: Dp = 10.dp,
    horizontalPadding: Dp = 12.dp,
    verticalPadding: Dp = 9.dp,
    backgroundColor: Color = Color(0x52000000),
    imeAction: ImeAction = ImeAction.Done,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onSubmit: (() -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(cornerRadius)

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        visualTransformation = visualTransformation,
        textStyle = TextStyle(color = palette.textPrimary, fontSize = fontSize),
        cursorBrush = SolidColor(palette.accent),
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onDone = {
                keyboard?.hide()
                onSubmit?.invoke()
            },
            onGo = {
                keyboard?.hide()
                onSubmit?.invoke()
            },
            onSearch = {
                keyboard?.hide()
                onSubmit?.invoke()
            }
        ),
        modifier = modifier
            .onFocusChanged { isFocused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> {
                        keyboard?.hide()
                        focusManager.moveFocus(FocusDirection.Up)
                        true
                    }
                    Key.DirectionDown -> {
                        keyboard?.hide()
                        focusManager.moveFocus(FocusDirection.Down)
                        true
                    }
                    Key.Enter, Key.NumPadEnter -> {
                        if (onSubmit != null && value.isNotBlank()) {
                            keyboard?.hide()
                            onSubmit()
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            },
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(backgroundColor)
                    .border(
                        width = if (isFocused) 1.55.dp else 0.75.dp,
                        brush = if (isFocused) {
                            palette.glossyBorderBrush(focused = true, selected = false)
                        } else {
                            SolidColor(palette.glassHairline)
                        },
                        shape = shape
                    )
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding)
            ) {
                if (value.isEmpty()) {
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
        }
    )
}

/**
 * Check if a key event is a TV remote OK / Select / Enter confirmation key.
 */
fun KeyEvent.isTvConfirmKey(): Boolean =
    type == KeyEventType.KeyDown &&
        (key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter)

/**
 * Check if a key event is a TV remote directional arrow key.
 */
fun KeyEvent.isTvDirectionKey(): Boolean =
    key == Key.DirectionUp ||
        key == Key.DirectionDown ||
        key == Key.DirectionLeft ||
        key == Key.DirectionRight
