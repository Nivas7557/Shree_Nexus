package tv.shree.nexus.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import kotlinx.coroutines.launch
import tv.shree.nexus.model.TvUiMode

/**
 * Dedicated Android TV D-Pad & Hybrid Touch Navigation Engine for ShreeNexus.
 *
 * Design principles:
 * 1. Single Focus Target per interactive element (never chain `.focusable()` + `.clickable()`).
 * 2. Natural spatial D-Pad traversal using Compose `focusGroup()` & `focusRestorer()`.
 * 3. Zero focus leaks into offscreen KeepAlive panes or modal scrim backdrops.
 * 4. Smooth automatic initial focus on app launch, fullscreen players, and floating drawers/dialogs.
 * 5. Zero-trap D-Pad TextFields where Up/Down/Left/Right naturally exit to neighboring TV controls.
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
        exit = { if (isActive) FocusRequester.Default else FocusRequester.Cancel }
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
 * - Prevents D-Pad directional focus from escaping out behind the open modal.
 * - Handles hardware Back / Escape cleanly.
 */
@OptIn(ExperimentalComposeUiApi::class)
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
                    (event.key == Key.Escape || event.key == Key.Back)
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
    .focusProperties {
        exit = { FocusRequester.Cancel }
    }
    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
    .focusGroup()

/**
 * Gently moves focus to [focusRequester] once the composition settles on screen.
 * Retries once across animated visibility transitions if the target attaches a frame later.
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
        if (runCatching { focusRequester.requestFocus() }.isFailure) {
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
        }
    }
}

/**
 * Android TV D-Pad friendly single-line glass text input:
 * - On Android TV, navigating onto the field highlights its glowing border WITHOUT auto-opening Gboard;
 *   pressing OK/Center (or tapping) enters edit mode, and Back/Done exits cleanly.
 * - Up/Down and Left/Right at text boundaries naturally move focus to adjacent TV controls (zero trap!).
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
    val context = LocalContext.current
    val isTvDevice = remember(context) { isAndroidTvDevice(context) }
    var isEditing by remember { mutableStateOf(false) }
    var hasGainedInputFocus by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val containerRequester = remember { FocusRequester() }
    val inputRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(cornerRadius)

    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value) {
        if (tfv.text != value) {
            tfv = TextFieldValue(value, TextRange(value.length))
        }
    }

    fun exitEditingToContainer() {
        isEditing = false
        hasGainedInputFocus = false
        keyboard?.hide()
        scope.launch {
            withFrameNanos { }
            runCatching { containerRequester.requestFocus() }
        }
    }

    LaunchedEffect(isEditing, isTvDevice) {
        if (isTvDevice && isEditing) {
            hasGainedInputFocus = false
            withFrameNanos { }
            runCatching { inputRequester.requestFocus() }
            keyboard?.show()
        }
    }

    BackHandler(enabled = isTvDevice && isEditing) {
        exitEditingToContainer()
    }

    val boxModifier = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(backgroundColor)
        .border(
            width = if (isFocused || isEditing) 1.55.dp else 0.75.dp,
            brush = if (isFocused || isEditing) {
                palette.glossyBorderBrush(focused = true, selected = isEditing)
            } else {
                SolidColor(palette.glassHairline)
            },
            shape = shape
        )
        .focusRequester(containerRequester)
        .focusProperties { canFocus = isTvDevice && !isEditing }
        .onFocusChanged { state ->
            if (isTvDevice && !isEditing) {
                isFocused = state.isFocused
            }
        }
        .then(
            if (isTvDevice && !isEditing) {
                Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    isEditing = true
                }
            } else {
                Modifier
            }
        )
        .padding(horizontal = horizontalPadding, vertical = verticalPadding)

    Box(modifier = boxModifier) {
        if (isTvDevice && !isEditing) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = palette.textMuted,
                    fontSize = fontSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                val transformed = remember(value, visualTransformation) {
                    visualTransformation.filter(androidx.compose.ui.text.AnnotatedString(value)).text
                }
                Text(
                    text = transformed,
                    color = palette.textPrimary,
                    fontSize = fontSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            BasicTextField(
                value = tfv,
                onValueChange = { next ->
                    tfv = next
                    if (next.text != value) {
                        onValueChange(next.text)
                    }
                },
                singleLine = true,
                visualTransformation = visualTransformation,
                textStyle = TextStyle(color = palette.textPrimary, fontSize = fontSize),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = imeAction),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (isTvDevice) exitEditingToContainer() else keyboard?.hide()
                        onSubmit?.invoke()
                    },
                    onGo = {
                        if (isTvDevice) exitEditingToContainer() else keyboard?.hide()
                        onSubmit?.invoke()
                    },
                    onSearch = {
                        if (isTvDevice) exitEditingToContainer() else keyboard?.hide()
                        onSubmit?.invoke()
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(inputRequester)
                    .onFocusChanged { state ->
                        isFocused = state.isFocused
                        if (state.isFocused) {
                            hasGainedInputFocus = true
                        } else if (isTvDevice && isEditing && hasGainedInputFocus) {
                            isEditing = false
                            hasGainedInputFocus = false
                            keyboard?.hide()
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.Escape, Key.Back -> {
                                if (isTvDevice && isEditing) {
                                    exitEditingToContainer()
                                    true
                                } else {
                                    false
                                }
                            }
                            Key.DirectionUp -> {
                                keyboard?.hide()
                                val moved = focusManager.moveFocus(FocusDirection.Up)
                                if (moved && isTvDevice) isEditing = false
                                moved
                            }
                            Key.DirectionDown -> {
                                keyboard?.hide()
                                val moved = focusManager.moveFocus(FocusDirection.Down)
                                if (moved && isTvDevice) isEditing = false
                                moved
                            }
                            Key.DirectionLeft -> {
                                if (tfv.selection.collapsed && tfv.selection.start == 0) {
                                    val moved = focusManager.moveFocus(FocusDirection.Left)
                                    if (moved) {
                                        keyboard?.hide()
                                        if (isTvDevice) isEditing = false
                                    }
                                    moved
                                } else {
                                    false
                                }
                            }
                            Key.DirectionRight -> {
                                if (tfv.selection.collapsed && tfv.selection.start == tfv.text.length) {
                                    val moved = focusManager.moveFocus(FocusDirection.Right)
                                    if (moved) {
                                        keyboard?.hide()
                                        if (isTvDevice) isEditing = false
                                    }
                                    moved
                                } else {
                                    false
                                }
                            }
                            Key.Enter, Key.NumPadEnter -> {
                                if (onSubmit != null && tfv.text.isNotBlank()) {
                                    if (isTvDevice) exitEditingToContainer() else keyboard?.hide()
                                    onSubmit()
                                    true
                                } else if (isTvDevice) {
                                    exitEditingToContainer()
                                    true
                                } else {
                                    false
                                }
                            }
                            else -> false
                        }
                    },
                decorationBox = { inner ->
                    if (tfv.text.isEmpty()) {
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

/**
 * Detect whether the current device is an Android TV / Leanback television box.
 */
fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    val noTouchscreen = !context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    return isTvMode || hasLeanback || noTouchscreen
}

/**
 * Resolve effective Leanback TV UI state from user's TvUiMode preference + hardware detection.
 */
fun resolveLeanbackMode(context: Context, mode: TvUiMode): Boolean = when (mode) {
    TvUiMode.LEANBACK -> true
    TvUiMode.STANDARD -> false
    TvUiMode.AUTO -> isAndroidTvDevice(context)
}

/**
 * Subtle non-focusable Android TV Leanback remote shortcut hint bar (never intercepts D-Pad focus).
 */
@Composable
fun LeanbackRemoteHintsBar(
    palette: NexusPalette,
    hints: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .focusProperties { canFocus = false }
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xB8050D0A))
            .border(0.75.dp, palette.glassHairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        hints.forEach { (keyBadge, actionLabel) ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = keyBadge,
                    color = Color.Black,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.accent.copy(alpha = 0.92f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
                Text(
                    text = actionLabel,
                    color = palette.textSecondary,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}
