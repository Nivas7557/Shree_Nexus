package tv.shree.nexus.ui.components

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Natural Android TV & Touch Glass Text Field (Click-to-Edit System IME):
 * - Browsing / D-Pad scrolling past the field NEVER pops up an unwanted on-screen keyboard.
 * - Pressing OK / Enter or tapping the field enters native editing mode and opens the
 *   device's natural Android TV / Android system keyboard (Gboard TV / Leanback IME).
 * - Pressing Back, Escape, Done/Go/Search, or D-Pad Up/Down cleanly dismisses the system
 *   keyboard and returns focus to the field or adjacent control with zero focus trapping.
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
    focusRequester: FocusRequester? = null,
    focusModifier: Modifier = Modifier,
    onSubmitText: ((String) -> Unit)? = null,
    onSubmit: (() -> Unit)? = null
) {
    val tokens = LocalNexusTokens.current
    var isFocused by remember { mutableStateOf(false) }
    var isEditing by remember { mutableStateOf(false) }
    var hadInputFocus by remember { mutableStateOf(false) }
    var restoreDisplayFocusNonce by remember { mutableIntStateOf(0) }

    val internalDisplayFocusRequester = remember { FocusRequester() }
    val displayFocusRequester = focusRequester ?: internalDisplayFocusRequester
    val inputFocusRequester = remember { FocusRequester() }

    val latestValue by rememberUpdatedState(value)
    val latestOnSubmit by rememberUpdatedState(onSubmit)
    val latestOnSubmitText by rememberUpdatedState(onSubmitText)

    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val view = LocalView.current
    val shape = RoundedCornerShape(cornerRadius)

    fun finishEditing(submit: Boolean, restoreFocus: Boolean = true) {
        keyboard?.hide()
        runCatching {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(view.windowToken, 0)
        }
        isEditing = false
        hadInputFocus = false
        if (submit) {
            latestOnSubmitText?.invoke(latestValue)
            latestOnSubmit?.invoke()
        }
        if (restoreFocus) {
            restoreDisplayFocusNonce++
        }
    }

    BackHandler(enabled = isEditing) {
        finishEditing(submit = false, restoreFocus = true)
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            hadInputFocus = false
            withFrameNanos { }
            runCatching { inputFocusRequester.requestFocus() }
            withFrameNanos { }
            keyboard?.show()
            runCatching {
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    LaunchedEffect(restoreDisplayFocusNonce) {
        if (restoreDisplayFocusNonce > 0 && !isEditing) {
            withFrameNanos { }
            runCatching { displayFocusRequester.requestFocus() }
        }
    }

    val displayText = remember(value, visualTransformation) {
        if (value.isEmpty()) "" else visualTransformation.filter(AnnotatedString(value)).text.text
    }

    Box(modifier = modifier) {
        if (!isEditing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(displayFocusRequester)
                    .then(focusModifier)
                    .tvInteractive(
                        onFocusChanged = { isFocused = it },
                        onClick = { isEditing = true }
                    )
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
                Text(
                    text = if (displayText.isEmpty()) placeholder else displayText,
                    color = if (displayText.isEmpty()) palette.textMuted else palette.textPrimary,
                    fontSize = fontSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isFocused) {
                    VectorIcon("KEYBOARD", palette.accent, Modifier.size(13.dp))
                }
            }
        } else {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = visualTransformation,
                textStyle = TextStyle(color = palette.textPrimary, fontSize = fontSize),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = imeAction),
                keyboardActions = KeyboardActions(
                    onDone = { finishEditing(submit = true, restoreFocus = true) },
                    onGo = { finishEditing(submit = true, restoreFocus = true) },
                    onSearch = { finishEditing(submit = true, restoreFocus = true) }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(inputFocusRequester)
                    .onFocusChanged { state ->
                        isFocused = state.isFocused
                        if (state.isFocused) {
                            hadInputFocus = true
                        } else if (hadInputFocus) {
                            finishEditing(submit = false, restoreFocus = false)
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.Escape, Key.Back -> {
                                finishEditing(submit = false, restoreFocus = true)
                                true
                            }
                            Key.DirectionUp -> {
                                finishEditing(submit = false, restoreFocus = false)
                                focusManager.moveFocus(FocusDirection.Up)
                                true
                            }
                            Key.DirectionDown -> {
                                finishEditing(submit = false, restoreFocus = false)
                                focusManager.moveFocus(FocusDirection.Down)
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
                                width = tokens.focusBorderWidth,
                                brush = palette.glossyBorderBrush(focused = true, selected = false),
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
                        VectorIcon("KEYBOARD", palette.accent, Modifier.size(13.dp))
                    }
                }
            )
        }
    }
}
