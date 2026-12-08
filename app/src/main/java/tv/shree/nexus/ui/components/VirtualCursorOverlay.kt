package tv.shree.nexus.ui.components

import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

@Composable
fun VirtualCursorOverlay(enabled: Boolean, cursorSpeed: Float, accentColor: Color, webView: WebView?, content: @Composable () -> Unit) {
    var boxSize by remember { mutableStateOf(IntSize(1280,720)) }
    var cursorX by remember { mutableFloatStateOf(420f) }
    var cursorY by remember { mutableFloatStateOf(280f) }
    var repeatSteps by remember { mutableIntStateOf(0) }
    var lastMoveTime by remember { mutableLongStateOf(0L) }
    var showCursorVisual by remember { mutableStateOf(false) }
    fun computeStep(): Float { val now=SystemClock.uptimeMillis(); repeatSteps=if(now-lastMoveTime<220L)(repeatSteps+1).coerceAtMost(14) else 0; lastMoveTime=now; return (cursorSpeed*(1f+repeatSteps*.16f)).coerceAtMost(cursorSpeed*2.8f) }
    Box(Modifier.fillMaxSize().onSizeChanged { boxSize=it }.pointerInput(Unit) { awaitPointerEventScope { while(true) { val e=awaitPointerEvent(PointerEventPass.Initial); if(e.changes.any { it.pressed }) showCursorVisual=false } } }.onPreviewKeyEvent { e ->
        if(!enabled)return@onPreviewKeyEvent false
        if(e.type==KeyEventType.KeyUp){repeatSteps=0;return@onPreviewKeyEvent false}
        if(e.type!=KeyEventType.KeyDown)return@onPreviewKeyEvent false
        when(e.key){
            Key.DirectionUp -> { val s=computeStep(); if(cursorY<=8f){if(webView?.canScrollVertically(-1)==true){showCursorVisual=true;webView.scrollBy(0,-(s*4).toInt());true}else{showCursorVisual=false;false}}else{showCursorVisual=true;cursorY=(cursorY-s).coerceAtLeast(0f);true} }
            Key.DirectionDown -> { val s=computeStep(); if(cursorY>=boxSize.height-16f){if(webView?.canScrollVertically(1)==true){showCursorVisual=true;webView.scrollBy(0,(s*4).toInt());true}else{showCursorVisual=false;false}}else{showCursorVisual=true;cursorY=(cursorY+s).coerceAtMost(boxSize.height.toFloat());true} }
            Key.DirectionLeft -> { val s=computeStep(); if(cursorX<=6f){showCursorVisual=false;false}else{showCursorVisual=true;cursorX=(cursorX-s).coerceAtLeast(0f);true} }
            Key.DirectionRight -> { val s=computeStep(); if(cursorX>=boxSize.width-8f){showCursorVisual=false;false}else{showCursorVisual=true;cursorX=(cursorX+s).coerceAtMost(boxSize.width.toFloat());true} }
            Key.DirectionCenter,Key.Enter -> { if(showCursorVisual){simulateTouchClick(webView,cursorX,cursorY);true}else false }
            else -> false
        }
    }.then(if(enabled)Modifier.focusable() else Modifier)) {
        content()
        if(enabled&&showCursorVisual)Canvas(Modifier.fillMaxSize()){val c=Offset(cursorX,cursorY);drawCircle(accentColor.copy(alpha=.24f),20f,c);drawCircle(accentColor.copy(alpha=.92f),10f,c);drawCircle(Color.White,11f,c,style=Stroke(2.2f))}
    }
}
private fun simulateTouchClick(webView: WebView?,x:Float,y:Float){webView?:return;val t=SystemClock.uptimeMillis();val d=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,x,y,0);val u=MotionEvent.obtain(t,t+45,MotionEvent.ACTION_UP,x,y,0);webView.dispatchTouchEvent(d);webView.dispatchTouchEvent(u);d.recycle();u.recycle()}
