package tv.shree.nexus.ui.components

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

// Shared immutable stroke style reused every frame to avoid Canvas GC churn while gliding
private val CURSOR_OUTLINE_STROKE = Stroke(width = 4.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)

/**
 * Precision ShreeSurf TV Virtual Pointer & Touch Input Layer:
 * - Single D-Pad tap moves a controlled micro-step (~9-11 px) so clicking small links never overshoots.
 * - Holding D-Pad waits a clean 190ms hold threshold, then smoothly glides and accelerates.
 * - Holding UP at the top edge scrolls the web page UP whenever the page can scroll (both native
 *   WebView scrollY and inner scrollable containers), exiting to the top toolbar ONLY after genuinely
 *   reaching the very top of the page.
 * - Dynamically switches between a crisp Arrow cursor and a Windows-style pointing Hand cursor
 *   whenever hovering over clickable links, buttons, inputs, or interactive web controls.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ShreeSurfPointerOverlay(
    enabled: Boolean,
    cursorSpeed: Float,
    accentColor: Color,
    webView: WebView?,
    allowWebViewFocus: Boolean,
    focusRequester: FocusRequester,
    onExitTop: () -> Unit,
    onExitRight: () -> Unit,
    onExitLeft: () -> Unit = {},
    onFocusStateChanged: (Boolean) -> Unit = {},
    onLongPressAt: (x: Float, y: Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var cursorX by remember { mutableFloatStateOf(420f) }
    var cursorY by remember { mutableFloatStateOf(240f) }
    var hasOverlayFocus by remember { mutableStateOf(false) }
    var isDpadViewportFocused by remember { mutableStateOf(false) }
    var showCursorHintPill by remember { mutableStateOf(false) }
    var showDpadHintPill by remember { mutableStateOf(false) }
    var activeInputFocusLock by remember { mutableStateOf(false) }
    var heldDirectionKey by remember { mutableStateOf<Key?>(null) }
    var isHoldingOk by remember { mutableStateOf(false) }
    var longPressTriggered by remember { mutableStateOf(false) }
    var isHoveringClickable by remember { mutableStateOf(false) }
    var lastUpScrollMs by remember { mutableLongStateOf(0L) }
    var canScrollInnerUp by remember { mutableStateOf(false) }

    // Show a brief high-contrast hint pill whenever the TV Virtual Cursor or D-Pad surfing activates on a webpage
    LaunchedEffect(enabled, hasOverlayFocus, isDpadViewportFocused) {
        if (enabled && hasOverlayFocus) {
            showDpadHintPill = false
            showCursorHintPill = true
            delay(2400L)
            showCursorHintPill = false
        } else if (!enabled && isDpadViewportFocused) {
            showCursorHintPill = false
            showDpadHintPill = true
            delay(2200L)
            showDpadHintPill = false
        } else {
            showCursorHintPill = false
            showDpadHintPill = false
        }
    }

    LaunchedEffect(boxSize) {
        if (boxSize.width > 0 && boxSize.height > 0) {
            cursorX = cursorX.coerceIn(0f, (boxSize.width - 1).toFloat())
            cursorY = cursorY.coerceIn(0f, (boxSize.height - 1).toFloat())
        }
    }

    // Strict WebView focus discipline: never allow Chromium to steal D-Pad while virtual cursor owns viewport
    LaunchedEffect(webView, enabled, allowWebViewFocus, hasOverlayFocus, activeInputFocusLock) {
        val wv = webView ?: return@LaunchedEffect
        val shouldWvFocus = when {
            !allowWebViewFocus -> false
            !enabled -> true
            activeInputFocusLock && !hasOverlayFocus -> true
            else -> false
        }
        if (!shouldWvFocus && wv.hasFocus()) {
            wv.clearFocus()
        }
        if (wv.isFocusable != shouldWvFocus) wv.isFocusable = shouldWvFocus
        if (wv.isFocusableInTouchMode != shouldWvFocus) wv.isFocusableInTouchMode = shouldWvFocus
    }

    // Pressing Back while editing a WebView text input exits input lock and returns focus to the virtual cursor
    BackHandler(enabled = enabled && allowWebViewFocus && activeInputFocusLock) {
        activeInputFocusLock = false
        webView?.clearFocus()
        runCatching { focusRequester.requestFocus() }
    }

    // Helper: checks if the page or active WebView can still scroll upward
    fun canPageScrollUp(): Boolean {
        val wv = webView ?: return false
        return wv.scrollY > 2 || wv.canScrollVertically(-1) || canScrollInnerUp
    }

    // Helper: scroll WebView horizontally when cursor hits left or right viewport boundaries
    fun scrollWebHorizontally(deltaPx: Int): Boolean {
        val wv = webView ?: return false
        val beforeX = wv.scrollX
        wv.scrollBy(deltaPx, 0)
        return wv.scrollX != beforeX
    }

    // Helper: scroll WebView smoothly (supports both window scroll and inner scrollable containers like Telegram Web)
    fun scrollWebVertically(deltaPx: Int) {
        val wv = webView ?: return
        val beforeY = wv.scrollY
        wv.scrollBy(0, deltaPx)
        val movedNative = wv.scrollY != beforeY
        if (!movedNative && boxSize.width > 0 && boxSize.height > 0) {
            val vx = cursorX.toInt()
            val vy = cursorY.toInt()
            val bw = boxSize.width.coerceAtLeast(1)
            val bh = boxSize.height.coerceAtLeast(1)
            val js = """
                (function(vx,vy,bw,bh,dy){
                  try{
                    var cx=vx*(window.innerWidth/bw), cy=vy*(window.innerHeight/bh);
                    var el=document.elementFromPoint(cx,cy);
                    while(el && el!==document.body && el!==document.documentElement){
                      var st=window.getComputedStyle(el);
                      var ov=(st&&(st.overflowY||st.overflow))||'';
                      if((ov==='auto'||ov==='scroll'||ov==='overlay') && el.scrollHeight>el.clientHeight+4){
                        var prev=el.scrollTop;
                        el.scrollTop=prev+dy;
                        return (el.scrollTop>2)?'1':'0';
                      }
                      el=el.parentElement;
                    }
                    window.scrollBy(0,dy);
                    return (window.scrollY>2)?'1':'0';
                  }catch(e){return '0';}
                })($vx,$vy,$bw,$bh,$deltaPx)
            """.trimIndent()
            runCatching {
                wv.evaluateJavascript(js) { raw ->
                    canScrollInnerUp = raw?.trim('"', ' ') == "1"
                }
            }
        } else if (movedNative) {
            canScrollInnerUp = wv.scrollY > 2
        }
    }

    // Lightweight snapshotFlow hover & throttled DOM hit-test — avoids restarting LaunchedEffect on every 16ms glide frame
    LaunchedEffect(enabled, hasOverlayFocus, webView, boxSize) {
        val wv = webView
        if (!enabled || !hasOverlayFocus || wv == null || boxSize.width <= 0 || boxSize.height <= 0) {
            isHoveringClickable = false
            return@LaunchedEffect
        }
        snapshotFlow { cursorX.toInt() to cursorY.toInt() }
            .distinctUntilChanged()
            .collectLatest { (vxInt, vyInt) ->
                val cx = vxInt.toFloat()
                val cy = vyInt.toFloat()
                // Dispatch native mouse hover event immediately so CSS :hover states stay responsive
                runCatching {
                    val now = SystemClock.uptimeMillis()
                    val hoverEv = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, cx, cy, 0).apply {
                        source = InputDevice.SOURCE_MOUSE
                    }
                    wv.dispatchGenericMotionEvent(hoverEv)
                    hoverEv.recycle()
                }
                // Wait for cursor to settle briefly before evaluating DOM element hit-test JS
                delay(70L)
                val vx = cx.toInt()
                val vy = cy.toInt()
                val bw = boxSize.width.coerceAtLeast(1)
                val bh = boxSize.height.coerceAtLeast(1)
                val probeJs = """
                    (function(vx,vy,bw,bh){
                      try{
                        var cx=vx*(window.innerWidth/bw), cy=vy*(window.innerHeight/bh);
                        var el=document.elementFromPoint(cx,cy);
                        var scUp=(window.scrollY>2);
                        if(!scUp && el){
                          var p=el;
                          while(p && p!==document.documentElement){
                            if(p.scrollTop>2 && p.scrollHeight>p.clientHeight+4){ scUp=true; break; }
                            p=p.parentElement;
                          }
                        }
                        var hit=false;
                        if(el){
                          if(el.closest('a,button,input,select,textarea,summary,label,[role="button"],[role="link"],[role="tab"],[role="menuitem"],[onclick],[tabindex],video')){
                            hit=true;
                          } else {
                            var cs=window.getComputedStyle(el);
                            if(cs && (cs.cursor==='pointer' || cs.cursor==='text')) hit=true;
                          }
                        }
                        return (hit?'1':'0')+(scUp?'1':'0');
                      }catch(e){return '00';}
                    })($vx,$vy,$bw,$bh)
                """.trimIndent()
                runCatching {
                    wv.evaluateJavascript(probeJs) { result ->
                        val clean = result?.trim('"', ' ') ?: "00"
                        isHoveringClickable = clean.startsWith("1")
                        canScrollInnerUp = clean.length >= 2 && clean[1] == '1'
                    }
                }
            }
    }

    // Controlled continuous D-Pad gliding (starts ONLY after 190ms hold so single clicks stay pinpoint accurate!)
    LaunchedEffect(heldDirectionKey, enabled, hasOverlayFocus, cursorSpeed) {
        val activeKey = heldDirectionKey ?: return@LaunchedEffect
        if (!enabled || !hasOverlayFocus) return@LaunchedEffect

        // Initial hold threshold prevents a normal short remote tap from firing extra loop frames
        delay(190L)
        if (heldDirectionKey != activeKey || !enabled || !hasOverlayFocus) return@LaunchedEffect

        val maxCruise = (cursorSpeed * 0.78f).coerceIn(13f, 24f)
        var step = 4.8f

        while (heldDirectionKey == activeKey && enabled && hasOverlayFocus) {
            delay(16L)
            val w = boxSize.width.toFloat().coerceAtLeast(100f)
            val h = boxSize.height.toFloat().coerceAtLeast(100f)
            when (activeKey) {
                Key.DirectionUp -> {
                    if (cursorY > 14f) {
                        cursorY = (cursorY - step).coerceAtLeast(0f)
                    } else if (canPageScrollUp()) {
                        // Scroll page smoothly UP instead of kicking user into the top toolbar!
                        cursorY = 6f
                        val scrollPx = (step * 2.4f).toInt().coerceIn(14, 48)
                        scrollWebVertically(-scrollPx)
                        lastUpScrollMs = SystemClock.uptimeMillis()
                    } else {
                        // Already genuinely at scrollY == 0; pause briefly after finishing a scroll so user doesn't overshoot
                        cursorY = (cursorY - step).coerceAtLeast(0f)
                        val settledAtTop = (SystemClock.uptimeMillis() - lastUpScrollMs) > 340L
                        if (cursorY <= 2f && settledAtTop) {
                            heldDirectionKey = null
                            onExitTop()
                            break
                        }
                    }
                }
                Key.DirectionDown -> {
                    cursorY = (cursorY + step).coerceAtMost(h - 1f)
                    if (cursorY >= h - 14f) {
                        val scrollPx = (step * 2.4f).toInt().coerceIn(14, 48)
                        scrollWebVertically(scrollPx)
                    }
                }
                Key.DirectionLeft -> {
                    // Never exit to the left sidebar from webpage cursor; scroll horizontally if needed and clamp at 0f
                    if (cursorX <= 6f) {
                        val scrollPx = (step * 2.2f).toInt().coerceIn(14, 42)
                        scrollWebHorizontally(-scrollPx)
                        cursorX = 0f
                    } else {
                        cursorX = (cursorX - step).coerceAtLeast(0f)
                    }
                }
                Key.DirectionRight -> {
                    if (cursorX >= w - 8f) {
                        val scrollPx = (step * 2.2f).toInt().coerceIn(14, 42)
                        if (!scrollWebHorizontally(scrollPx)) {
                            heldDirectionKey = null
                            onExitRight()
                            break
                        }
                    } else {
                        cursorX = (cursorX + step).coerceAtMost(w - 1f)
                    }
                }
            }
            step = (step + 0.52f).coerceAtMost(maxCruise)
        }
    }

    LaunchedEffect(isHoldingOk, enabled, hasOverlayFocus) {
        if (!isHoldingOk || !enabled || !hasOverlayFocus) return@LaunchedEffect
        delay(540L)
        if (isHoldingOk && !longPressTriggered) {
            longPressTriggered = true
            TvOkKeyGuard.markLongPressTriggered()
            onLongPressAt(cursorX, cursorY)
        }
    }

    fun dispatchWebTap(x: Float, y: Float) {
        val wv = webView ?: return
        activeInputFocusLock = false
        val downTime = SystemClock.uptimeMillis()
        val downEvent = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        val upEvent = MotionEvent.obtain(downTime, downTime + 45L, MotionEvent.ACTION_UP, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
        }
        wv.dispatchTouchEvent(downEvent)
        wv.dispatchTouchEvent(upEvent)
        downEvent.recycle()
        upEvent.recycle()

        wv.postDelayed({
            runCatching {
                if (wv.hitTestResult?.type == WebView.HitTestResult.EDIT_TEXT_TYPE) {
                    activeInputFocusLock = true
                    wv.isFocusable = true
                    wv.isFocusableInTouchMode = true
                    wv.requestFocus()
                }
            }
        }, 80L)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .pointerInteropFilter { ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    cursorX = ev.x
                    cursorY = ev.y
                    heldDirectionKey = null
                    isHoldingOk = false
                    if (webView != null) {
                        webView.postDelayed({
                            runCatching {
                                if (webView.hitTestResult?.type == WebView.HitTestResult.EDIT_TEXT_TYPE) {
                                    activeInputFocusLock = true
                                    webView.isFocusable = true
                                    webView.isFocusableInTouchMode = true
                                    webView.requestFocus()
                                }
                            }
                        }, 80L)
                    }
                }
                false
            }
            .focusRequester(focusRequester)
            // Block Compose directional escape to left sidebar in both Cursor and pure D-Pad webpage modes
            .focusProperties {
                left = FocusRequester.Cancel
            }
            .onFocusChanged { state ->
                val focusedNow = state.hasFocus
                hasOverlayFocus = enabled && focusedNow
                isDpadViewportFocused = !enabled && allowWebViewFocus && focusedNow
                onFocusStateChanged(focusedNow)
                if (!focusedNow) {
                    heldDirectionKey = null
                    isHoldingOk = false
                    longPressTriggered = false
                    isHoveringClickable = false
                } else {
                    activeInputFocusLock = false
                }
            }
            .focusable(enabled = enabled && allowWebViewFocus)
            // Catch bubbled unhandled D-Pad keys in D-Pad Only mode so left-edge stays trapped and top-edge returns cleanly
            .onKeyEvent { ev ->
                if (enabled || !allowWebViewFocus || ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (ev.key) {
                    Key.DirectionLeft -> true
                    Key.DirectionUp -> {
                        val atTop = webView == null || (webView.scrollY <= 4 && !webView.canScrollVertically(-1))
                        if (atTop) {
                            onExitTop()
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
            .onPreviewKeyEvent { ev ->
                if (!enabled || !allowWebViewFocus) return@onPreviewKeyEvent false
                val w = boxSize.width.toFloat().coerceAtLeast(100f)
                val h = boxSize.height.toFloat().coerceAtLeast(100f)

                if (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter) {
                    return@onPreviewKeyEvent when (ev.type) {
                        KeyEventType.KeyDown -> {
                            val repeat = ev.nativeKeyEvent.repeatCount
                            val hasLongPressFlag = (ev.nativeKeyEvent.flags and android.view.KeyEvent.FLAG_LONG_PRESS) != 0
                            if (TvOkKeyGuard.onOkKeyDown(repeat)) {
                                isHoldingOk = false
                                longPressTriggered = false
                                return@onPreviewKeyEvent true
                            }
                            if (repeat == 0 && hasLongPressFlag) {
                                isHoldingOk = false
                                longPressTriggered = true
                                TvOkKeyGuard.markLongPressTriggered()
                                onLongPressAt(cursorX, cursorY)
                                return@onPreviewKeyEvent true
                            }
                            if (repeat == 0 && !isHoldingOk) {
                                isHoldingOk = true
                                longPressTriggered = false
                            }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            val wasLongPress = longPressTriggered
                            isHoldingOk = false
                            longPressTriggered = false
                            if (TvOkKeyGuard.onOkKeyUp()) {
                                return@onPreviewKeyEvent true
                            }
                            if (!wasLongPress && !TvOkKeyGuard.isClickSuppressed()) {
                                dispatchWebTap(cursorX, cursorY)
                            }
                            true
                        }
                        else -> false
                    }
                }

                if (ev.key == Key.PageDown || ev.key == Key.ChannelDown) {
                    if (ev.type == KeyEventType.KeyDown) scrollWebVertically((h * 0.65f).toInt())
                    return@onPreviewKeyEvent true
                }
                if (ev.key == Key.PageUp || ev.key == Key.ChannelUp) {
                    if (ev.type == KeyEventType.KeyDown) scrollWebVertically(-(h * 0.65f).toInt())
                    return@onPreviewKeyEvent true
                }

                if (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown ||
                    ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight
                ) {
                    if (ev.type == KeyEventType.KeyDown) {
                        val repeat = ev.nativeKeyEvent.repeatCount
                        // Let our smooth 60fps hold coroutine own continuous gliding; ignore OS key-repeat jitter
                        if (repeat > 0) {
                            if (heldDirectionKey == null) heldDirectionKey = ev.key
                            return@onPreviewKeyEvent true
                        }
                        heldDirectionKey = ev.key
                        // Crisp single-click micro-step (~9-11px) so 1 remote click never jumps 2-3 lines!
                        val singleClickStep = (cursorSpeed * 0.42f).coerceIn(7f, 13f)
                        when (ev.key) {
                            Key.DirectionUp -> {
                                if (cursorY > 14f) {
                                    cursorY = (cursorY - singleClickStep).coerceAtLeast(0f)
                                } else if (canPageScrollUp()) {
                                    cursorY = 6f
                                    scrollWebVertically(-(singleClickStep * 3.2f).toInt().coerceAtLeast(24))
                                    lastUpScrollMs = SystemClock.uptimeMillis()
                                } else if (cursorY <= 6f) {
                                    heldDirectionKey = null
                                    onExitTop()
                                    return@onPreviewKeyEvent true
                                } else {
                                    cursorY = (cursorY - singleClickStep).coerceAtLeast(0f)
                                }
                            }
                            Key.DirectionDown -> {
                                cursorY = (cursorY + singleClickStep).coerceAtMost(h - 1f)
                                if (cursorY >= h - 14f) {
                                    scrollWebVertically((singleClickStep * 3.2f).toInt().coerceAtLeast(24))
                                }
                            }
                            Key.DirectionLeft -> {
                                // Stay inside the webpage at left edge rather than jumping to the left sidebar
                                if (cursorX <= 6f) {
                                    scrollWebHorizontally(-(singleClickStep * 3.0f).toInt().coerceAtLeast(22))
                                    cursorX = 0f
                                } else {
                                    cursorX = (cursorX - singleClickStep).coerceAtLeast(0f)
                                }
                            }
                            Key.DirectionRight -> {
                                if (cursorX >= w - 8f) {
                                    if (!scrollWebHorizontally((singleClickStep * 3.0f).toInt().coerceAtLeast(22))) {
                                        heldDirectionKey = null
                                        onExitRight()
                                        return@onPreviewKeyEvent true
                                    }
                                } else {
                                    cursorX = (cursorX + singleClickStep).coerceAtMost(w - 1f)
                                }
                            }
                        }
                        return@onPreviewKeyEvent true
                    } else if (ev.type == KeyEventType.KeyUp) {
                        if (heldDirectionKey == ev.key) heldDirectionKey = null
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }
    ) {
        content()

        if (enabled && hasOverlayFocus && boxSize.width > 0 && boxSize.height > 0) {
            // Reuse pre-allocated Paths across 60fps cursor frames so Canvas never allocates native Path objects
            val arrowPath = remember { Path() }
            val handPath = remember { Path() }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val x = cursorX.coerceIn(0f, size.width)
                val y = cursorY.coerceIn(0f, size.height)
                if (isHoveringClickable) {
                    drawWindowsHandCursor(handPath, x, y, accentColor)
                } else {
                    drawWindowsArrowCursor(arrowPath, x, y, accentColor)
                }
            }

            // Brief non-intrusive HUD pill so user immediately sees Virtual Cursor is active on the webpage
            AnimatedVisibility(
                visible = showCursorHintPill,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = metrics.gapMd)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(tokens.radiusPill))
                        .background(Color(0xD80A1018))
                        .border(metrics.hairlineWidth, accentColor.copy(alpha = 0.65f), RoundedCornerShape(tokens.radiusPill))
                        .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(metrics.statusDotSize)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Text(
                        text = "  Cursor Active  •  OK Click  •  Back for Toolbar",
                        color = Color.White,
                        fontSize = metrics.bodySp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Brief non-intrusive HUD pill when pure D-Pad webpage navigation is active
        AnimatedVisibility(
            visible = !enabled && showDpadHintPill,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = metrics.gapMd)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(tokens.radiusPill))
                    .background(Color(0xD80A1018))
                    .border(metrics.hairlineWidth, accentColor.copy(alpha = 0.55f), RoundedCornerShape(tokens.radiusPill))
                    .padding(horizontal = metrics.gapMd, vertical = metrics.gapXs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(metrics.statusDotSize)
                        .clip(CircleShape)
                        .background(accentColor)
                )
                Text(
                    text = "  D-Pad Surfing  •  OK Select Link  •  Back for Toolbar",
                    color = Color.White,
                    fontSize = metrics.bodySp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Crisp Windows-style Arrow Pointer with hotspot pinned accurately at (x, y).
 * Reuses the provided [arrowPath] to keep 60fps TV gliding allocation-free.
 */
private fun DrawScope.drawWindowsArrowCursor(arrowPath: Path, x: Float, y: Float, accentColor: Color) {
    arrowPath.reset()
    arrowPath.apply {
        moveTo(x, y)
        lineTo(x + 20f, y + 13.5f)
        lineTo(x + 11.5f, y + 16f)
        lineTo(x + 16f, y + 25.5f)
        lineTo(x + 11.5f, y + 27.5f)
        lineTo(x + 7f, y + 18f)
        lineTo(x, y + 23.5f)
        close()
    }
    // High-visibility luminous halo + crisp ring so pointer stands out immediately on bright or dark webpages
    drawCircle(
        color = accentColor.copy(alpha = 0.28f),
        radius = 22f,
        center = Offset(x + 4f, y + 6f)
    )
    drawCircle(
        color = accentColor.copy(alpha = 0.62f),
        radius = 22f,
        center = Offset(x + 4f, y + 6f),
        style = Stroke(width = 1.6f)
    )
    drawPath(
        path = arrowPath,
        color = Color.Black.copy(alpha = 0.88f),
        style = CURSOR_OUTLINE_STROKE
    )
    drawPath(
        path = arrowPath,
        color = Color.White
    )
    drawCircle(
        color = accentColor,
        radius = 3.2f,
        center = Offset(x + 0.8f, y + 0.8f)
    )
}

/**
 * Crisp Windows-style Pointing Hand Cursor with index fingertip hotspot pinned accurately at (x, y).
 * Reuses the provided [handPath] to keep 60fps hover transitions allocation-free.
 */
private fun DrawScope.drawWindowsHandCursor(handPath: Path, x: Float, y: Float, accentColor: Color) {
    // High-visibility luminous halo + ring at fingertip so links feel unmistakable on 10-foot TV screens
    drawCircle(
        color = accentColor.copy(alpha = 0.36f),
        radius = 20f,
        center = Offset(x, y + 2f)
    )
    drawCircle(
        color = accentColor.copy(alpha = 0.72f),
        radius = 20f,
        center = Offset(x, y + 2f),
        style = Stroke(width = 1.8f)
    )

    handPath.reset()
    handPath.apply {
        // Index fingertip at (x, y)
        moveTo(x - 2.6f, y + 1.5f)
        quadraticTo(x, y - 2.0f, x + 2.6f, y + 1.5f)
        // Right side of index finger down to middle finger knuckle
        lineTo(x + 2.8f, y + 12.2f)
        // Middle finger hump
        quadraticTo(x + 5.6f, y + 10.6f, x + 7.4f, y + 12.8f)
        lineTo(x + 7.4f, y + 13.8f)
        // Ring finger hump
        quadraticTo(x + 10.2f, y + 12.2f, x + 11.8f, y + 14.5f)
        lineTo(x + 11.8f, y + 15.6f)
        // Pinky finger hump
        quadraticTo(x + 14.4f, y + 14.4f, x + 15.4f, y + 17.0f)
        // Outer right palm & wrist
        lineTo(x + 15.0f, y + 23.5f)
        quadraticTo(x + 14.2f, y + 28.5f, x + 10.8f, y + 30.2f)
        lineTo(x - 1.2f, y + 30.2f)
        // Thumb & left palm sweep
        quadraticTo(x - 5.2f, y + 27.6f, x - 9.2f, y + 21.8f)
        quadraticTo(x - 11.0f, y + 19.2f, x - 9.0f, y + 17.4f)
        quadraticTo(x - 7.0f, y + 15.8f, x - 4.4f, y + 18.2f)
        lineTo(x - 2.8f, y + 19.8f)
        // Left side of index finger back to tip
        lineTo(x - 2.8f, y + 1.5f)
        close()
    }

    // Crisp black outline
    drawPath(
        path = handPath,
        color = Color.Black.copy(alpha = 0.88f),
        style = CURSOR_OUTLINE_STROKE
    )
    // Pure white Windows hand fill
    drawPath(
        path = handPath,
        color = Color.White
    )
    // Subtle dark finger crease details for unmistakable Windows hand silhouette
    val creaseColor = Color(0x99111827)
    drawLine(creaseColor, Offset(x + 2.8f, y + 12.8f), Offset(x + 2.8f, y + 19.2f), strokeWidth = 1.4f, cap = StrokeCap.Round)
    drawLine(creaseColor, Offset(x + 7.4f, y + 14.0f), Offset(x + 7.4f, y + 19.8f), strokeWidth = 1.4f, cap = StrokeCap.Round)
    drawLine(creaseColor, Offset(x + 11.6f, y + 15.6f), Offset(x + 11.4f, y + 20.6f), strokeWidth = 1.4f, cap = StrokeCap.Round)
    // Pinpoint accent dot at fingertip hotspot
    drawCircle(
        color = accentColor,
        radius = 2.4f,
        center = Offset(x, y + 0.8f)
    )
}
