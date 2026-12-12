package tv.shree.nexus.ui.components

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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

/**
 * Hybrid Android TV + Touch Glass Text Field (Zero-Trap, Guaranteed TV Remote Keypad):
 * - On Touchscreens: taps open the normal Android soft keyboard instantaneously.
 * - On TV Remotes:
 *   - D-Pad Up/Down exits cleanly to adjacent controls (zero trap).
 *   - D-Pad Left exits cleanly to Sidebar/left neighbor when text is empty.
 *   - Pressing OK (Center/Enter/NumPadEnter) opens the built-in ShreeNexus D-Pad TV Keypad Dialog
 *     while also supporting native system IME / Gboard TV / Bluetooth keyboards.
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
    onSubmitText: ((String) -> Unit)? = null,
    onSubmit: (() -> Unit)? = null
) {
    val tokens = LocalNexusTokens.current
    var isFocused by remember { mutableStateOf(false) }
    var showTvKeypad by remember { mutableStateOf(false) }
    var pendingSubmit by remember { mutableStateOf(false) }
    val latestValue by rememberUpdatedState(value)
    val latestOnSubmit by rememberUpdatedState(onSubmit)
    val latestOnSubmitText by rememberUpdatedState(onSubmitText)
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(cornerRadius)

    // Ensure onSubmit always runs AFTER Compose recomposes with the newly updated text value
    LaunchedEffect(pendingSubmit) {
        if (pendingSubmit) {
            pendingSubmit = false
            latestOnSubmitText?.invoke(latestValue)
            latestOnSubmit?.invoke()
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
                latestOnSubmitText?.invoke(latestValue)
                latestOnSubmit?.invoke()
            },
            onGo = {
                keyboard?.hide()
                latestOnSubmitText?.invoke(latestValue)
                latestOnSubmit?.invoke()
            },
            onSearch = {
                keyboard?.hide()
                latestOnSubmitText?.invoke(latestValue)
                latestOnSubmit?.invoke()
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
                        keyboard?.hide()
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
                if (latestOnSubmitText != null) {
                    latestOnSubmitText?.invoke(newText)
                } else if (latestOnSubmit != null) {
                    pendingSubmit = true
                }
            },
            onDismiss = { currentText ->
                onValueChange(currentText)
                showTvKeypad = false
            }
        )
    }
}

/**
 * Built-in 100% D-Pad Friendly TV On-Screen Keypad Dialog.
 * Works on every Android TV / Fire TV / Amlogic box with instant D-Pad navigation + quick URL/IPTV chips.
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

    TvModalFocusAnchor(focusRequester = firstKeyRequester, enabled = true, keys = arrayOf("tvKeypad"))

    Dialog(
        onDismissRequest = { onDismiss(draft) },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xC8000000))
                .tvScrimDismiss { onDismiss(draft) },
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 560.dp, max = 760.dp)
                    .clip(RoundedCornerShape(tokens.radiusXl))
                    .background(Color(0xF8071512))
                    .border(1.2.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusXl))
                    .tvModalSurface(onDismiss = { onDismiss(draft) })
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                                        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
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

                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = { onConfirm(draft) },
                        onGo = { onConfirm(draft) },
                        onSearch = { onConfirm(draft) }
                    ),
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
