package tv.shree.nexus.ui.components

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import tv.shree.nexus.model.TvUiMode

/**
 * Clean, Natural Android TV D-Pad & Hybrid Touch Navigation Engine for ShreeNexus.
 *
 * Principles:
 * 1. Single Focus Target per interactive element (never chain `.focusable()` + `.clickable()`).
 * 2. Zero focus-group walls: lets Compose's native 2D spatial engine glide naturally across frames.
 * 3. Active KeepAlive containers NEVER steal focus (`canFocus = false` always on container boxes).
 * 4. Guaranteed TV Remote Text Input: pressing OK on any TextField triggers native IME AND opens a
 *    sleek built-in D-Pad TV Keypad Dialog so typing works on 100% of Android TV boxes & remotes!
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
 * Prevents decorative child controls (e.g., Switch inside a clickable toggle row) from creating
 * a duplicate D-Pad focus stop. Touch taps still work naturally.
 */
fun Modifier.tvNonFocusableChild(): Modifier = this.focusProperties {
    canFocus = false
}

/**
 * Isolates inactive KeepAlive panes from D-Pad traversal WITHOUT stealing focus on the active pane!
 * CRITICAL: `canFocus` is ALWAYS `false` on the container Box so the wrapper never traps focus;
 * only `enter` blocks navigation into hidden panes while active panes stay 100% transparent.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tvKeepAliveFocusIsolation(isActive: Boolean): Modifier =
    if (isActive) {
        this.focusProperties {
            canFocus = false
        }
    } else {
        this
            .focusProperties {
                canFocus = false
                enter = { FocusRequester.Cancel }
            }
            .focusGroup()
    }

/**
 * Non-trapping pass-through region modifier: keeps Compose's natural 2D spatial D-Pad traversal
 * completely fluid across panes without creating focusGroup/focusRestorer walls that trap users
 * inside a single frame.
 */
fun Modifier.tvFocusSection(
    fallbackRequester: (() -> FocusRequester)? = null
): Modifier = this

/**
 * Touch-only modal scrim backdrop: tapping outside dismisses on touchscreens,
 * while remaining completely invisible to Android TV D-Pad traversal.
 */
fun Modifier.tvModalBackdrop(onDismiss: () -> Unit): Modifier = this
    .focusProperties { canFocus = false }
    .pointerInput(onDismiss) {
        detectTapGestures { onDismiss() }
    }

/**
 * Scopes D-Pad navigation cleanly inside a floating modal/drawer/dialog without stealing focus
 * on the container itself.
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
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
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
    .focusProperties { canFocus = false }

/**
 * Soft initial focus helper used ONLY for newly opened modal dialogs / fullscreen overlays.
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
 * Hybrid Android TV + Touch Glass Text Field (Zero-Trap, Guaranteed TV Remote Keypad!):
 * - On Touchscreens: taps open the normal Android soft keyboard instantaneously.
 * - On TV Remotes:
 *   - D-Pad Up/Down exits cleanly to adjacent controls (zero trap).
 *   - D-Pad Left exits cleanly to Sidebar/left neighbor when text is empty.
 *   - Pressing OK (Center/Enter/NumPadEnter) opens the built-in ShreeNexus D-Pad TV Keypad Dialog
 *     (which ALSO accepts native system IME / Gboard TV / USB / Bluetooth keyboard input!).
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
    val tokens = LocalNexusTokens.current
    var isFocused by remember { mutableStateOf(false) }
    var showTvKeypad by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val view = LocalView.current
    val shape = RoundedCornerShape(cornerRadius)

    fun showNativeSoftKeyboard() {
        keyboard?.show()
        runCatching {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        }
    }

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
                    Key.DirectionLeft -> {
                        if (value.isEmpty()) {
                            keyboard?.hide()
                            focusManager.moveFocus(FocusDirection.Left)
                            true
                        } else {
                            false
                        }
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        // Trigger native TV IME AND open guaranteed D-Pad On-Screen TV Keypad!
                        showNativeSoftKeyboard()
                        showTvKeypad = true
                        true
                    }
                    else -> false
                }
            },
        decorationBox = { inner ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(backgroundColor)
                    .border(
                        width = if (isFocused) tokens.focusBorderWidth else tokens.idleBorderWidth,
                        brush = if (isFocused) {
                            palette.glossyBorderBrush(focused = true, selected = false)
                        } else {
                            SolidColor(palette.glassHairline)
                        },
                        shape = shape
                    )
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(modifier = Modifier.weight(1f)) {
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
                if (isFocused) {
                    VectorIcon("KEYBOARD", palette.accent, Modifier.size(13.dp))
                }
            }
        }
    )

    if (showTvKeypad) {
        TvOnScreenKeyboardDialog(
            initialValue = value,
            placeholder = placeholder,
            palette = palette,
            submitLabel = when (imeAction) {
                ImeAction.Go -> "Go"
                ImeAction.Search -> "Search"
                else -> "Done"
            },
            onConfirm = { newText ->
                onValueChange(newText)
                showTvKeypad = false
                onSubmit?.invoke()
            },
            onDismiss = { currentText ->
                onValueChange(currentText)
                showTvKeypad = false
            }
        )
    }
}

/**
 * Built-in 100% D-Pad Friendly TV On-Screen Keypad Dialog:
 * - Guaranteed to open on EVERY Android TV / Fire TV / Amlogic box when pressing OK on any text box!
 * - Also has a live system-IME BasicTextField at top so Bluetooth keyboards & Gboard TV work simultaneously.
 * - Includes quick URL & IPTV chips (https://, .com, .m3u, .m3u8, /, :, .) for effortless remote typing.
 */
@Composable
fun TvOnScreenKeyboardDialog(
    initialValue: String,
    placeholder: String,
    palette: NexusPalette,
    submitLabel: String = "Done",
    onConfirm: (String) -> Unit,
    onDismiss: (String) -> Unit
) {
    val tokens = LocalNexusTokens.current
    var draft by remember { mutableStateOf(initialValue) }
    var uppercase by remember { mutableStateOf(false) }
    var symbolMode by remember { mutableStateOf(false) }
    val firstKeyRequester = remember { FocusRequester() }
    val context = LocalContext.current
    val view = LocalView.current

    val alphaRows = remember(uppercase) {
        val r1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
        val r2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", ".")
        val r3 = listOf("z", "x", "c", "v", "b", "n", "m", "-", "_", "/")
        if (uppercase) {
            listOf(r1.map { it.uppercase() }, r2.map { it.uppercase() }, r3.map { it.uppercase() })
        } else {
            listOf(r1, r2, r3)
        }
    }

    val symbolRows = remember {
        listOf(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            listOf(":", "/", "?", "&", "=", ".", "-", "_", "@", "#"),
            listOf("!", "%", "+", "~", "(", ")", "[", "]", ",", ";")
        )
    }

    val quickChips = remember {
        listOf("https://", "http://", "www.", ".com", ".in", ".m3u", ".m3u8")
    }

    TvAutoFocusEffect(focusRequester = firstKeyRequester, enabled = true, keys = arrayOf("tvKeypad"))

    Dialog(
        onDismissRequest = { onDismiss(draft) },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xC8000000))
                .tvModalBackdrop { onDismiss(draft) },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 560.dp, max = 760.dp)
                    .clip(RoundedCornerShape(tokens.radiusXl))
                    .background(Color(0xF8071512))
                    .border(1.2.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusXl))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VectorIcon("KEYBOARD", palette.accent, Modifier.size(18.dp))
                        Text(
                            text = "TV Remote Keypad",
                            color = palette.accent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                    runCatching {
                                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                                        imm?.showSoftInput(view, InputMethodManager.SHOW_FORCED)
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("System IME", color = palette.textSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .cinemaCircleFocusable(palette.accent) { onDismiss(draft) },
                            contentAlignment = Alignment.Center
                        ) {
                            VectorIcon("CLOSE", Color.White, Modifier.size(13.dp))
                        }
                    }
                }

                // Live Editable Display Field (also accepts physical/BT/system keyboard directly)
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(tokens.radiusMd))
                        .background(Color(0x68000000))
                        .border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(tokens.radiusMd))
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    decorationBox = { inner ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (draft.isEmpty()) {
                                Text(placeholder, color = palette.textMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            inner()
                        }
                    }
                )

                // Quick URL / Playlist Helper Chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickChips.forEach { chip ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                    draft += chip
                                }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(chip, color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }

                // Main Key Matrix (3 rows of 10 keys)
                val rows = if (symbolMode) symbolRows else alphaRows
                rows.forEachIndexed { rIdx, rowKeys ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        rowKeys.forEachIndexed { cIdx, keyChar ->
                            val isFirst = rIdx == 0 && cIdx == 0
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .then(if (isFirst) Modifier.focusRequester(firstKeyRequester) else Modifier)
                                    .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                        draft += keyChar
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = keyChar,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Bottom Action Deck: 123/ABC, Shift, Space, Backspace, Clear, Done/Go
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1.2f)
                            .height(42.dp)
                            .tvGlassFocusable(palette = palette, isSelected = symbolMode, cornerRadius = tokens.radiusSm) {
                                symbolMode = !symbolMode
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(if (symbolMode) "ABC" else "123", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.1f)
                            .height(42.dp)
                            .tvGlassFocusable(palette = palette, isSelected = uppercase, cornerRadius = tokens.radiusSm) {
                                uppercase = !uppercase
                                symbolMode = false
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(if (uppercase) "ABC" else "abc", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .weight(2.8f)
                            .height(42.dp)
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                draft += " "
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Space", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.4f)
                            .height(42.dp)
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                if (draft.isNotEmpty()) draft = draft.dropLast(1)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("⌫ Del", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.2f)
                            .height(42.dp)
                            .tvGlassFocusable(palette = palette, cornerRadius = tokens.radiusSm) {
                                draft = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Clear", color = palette.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.8f)
                            .height(42.dp)
                            .tvGlassFocusable(palette = palette, isSelected = true, cornerRadius = tokens.radiusSm) {
                                onConfirm(draft)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(submitLabel, color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}

fun KeyEvent.isTvConfirmKey(): Boolean =
    type == KeyEventType.KeyDown &&
        (key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter)

fun KeyEvent.isTvDirectionKey(): Boolean =
    key == Key.DirectionUp ||
        key == Key.DirectionDown ||
        key == Key.DirectionLeft ||
        key == Key.DirectionRight

fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    val noTouchscreen = !context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    return isTvMode || hasLeanback || noTouchscreen
}

fun resolveLeanbackMode(context: Context, mode: TvUiMode): Boolean = when (mode) {
    TvUiMode.LEANBACK -> true
    TvUiMode.STANDARD -> false
    TvUiMode.AUTO -> isAndroidTvDevice(context)
}

@Composable
fun LeanbackRemoteHintsBar(
    palette: NexusPalette,
    hints: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    val tokens = LocalNexusTokens.current
    Row(
        modifier = modifier
            .focusProperties { canFocus = false }
            .clip(RoundedCornerShape(tokens.radiusSm))
            .background(Color(0xB8050D0A))
            .border(tokens.idleBorderWidth, palette.glassHairline, RoundedCornerShape(tokens.radiusSm))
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
