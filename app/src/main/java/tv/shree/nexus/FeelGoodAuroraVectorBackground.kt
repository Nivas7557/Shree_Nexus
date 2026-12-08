package tv.shree.nexus

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@androidx.compose.runtime.Composable
fun FeelGoodAuroraVectorBackground(palette: tv.shree.nexus.ui.components.NexusPalette, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(modifier.drawWithCache {
        val w = size.width; val h = size.height
        val upperRibbon = Path().apply { moveTo(0f,h*.24f); cubicTo(w*.26f,h*.06f,w*.56f,h*.34f,w,h*.14f) }
        val upperFill = Path().apply { moveTo(0f,0f); lineTo(w,0f); lineTo(w,h*.28f); cubicTo(w*.68f,h*.42f,w*.34f,h*.14f,0f,h*.32f); close() }
        val midRibbon = Path().apply { moveTo(0f,h*.70f); cubicTo(w*.28f,h*.48f,w*.64f,h*.80f,w,h*.56f) }
        val midFill = Path().apply { moveTo(0f,h*.70f); cubicTo(w*.28f,h*.48f,w*.64f,h*.80f,w,h*.56f); lineTo(w,h); lineTo(0f,h); close() }
        val lowerRibbon = Path().apply { moveTo(0f,h*.84f); cubicTo(w*.35f,h*.94f,w*.66f,h*.66f,w,h*.78f) }
        val lowerFill = Path().apply { moveTo(0f,h*.84f); cubicTo(w*.35f,h*.94f,w*.66f,h*.66f,w,h*.78f); lineTo(w,h); lineTo(0f,h); close() }
        val prism = Path().apply { moveTo(w*.52f,0f); lineTo(w*.88f,0f); lineTo(w*.56f,h); lineTo(w*.22f,h); close() }
        fun star(cx: Float, cy: Float, r: Float) = Path().apply { moveTo(cx,cy-r); quadraticTo(cx+r*.16f,cy-r*.16f,cx+r,cy); quadraticTo(cx+r*.16f,cy+r*.16f,cx,cy+r); quadraticTo(cx-r*.16f,cy+r*.16f,cx-r,cy); quadraticTo(cx-r*.16f,cy-r*.16f,cx,cy-r); close() }
        val stars = listOf(star(w*.18f,h*.14f,6.dp.toPx()),star(w*.44f,h*.22f,4.dp.toPx()),star(w*.74f,h*.13f,7.dp.toPx()),star(w*.88f,h*.32f,4.5.dp.toPx()),star(w*.62f,h*.38f,3.8.dp.toPx()),star(w*.28f,h*.44f,4.2.dp.toPx()))
        val aurora = palette.isMultiGradient
        val upperBrush = Brush.linearGradient(listOf(palette.glow.copy(alpha=if(aurora).11f else .03f),palette.tertiaryGlow.copy(alpha=if(aurora).08f else .015f),Color.Transparent),Offset(0f,0f),Offset(w,h*.42f))
        val midBrush = Brush.verticalGradient(listOf(palette.tertiaryGlow.copy(alpha=if(aurora).13f else .035f),palette.glow.copy(alpha=if(aurora).06f else .015f),Color.Transparent),h*.48f,h)
        val lowerBrush = Brush.linearGradient(listOf(palette.secondary.copy(alpha=if(aurora).11f else .03f),palette.accent.copy(alpha=if(aurora).05f else .01f),Color.Transparent),Offset(w*.1f,h*.72f),Offset(w*.9f,h))
        val prismBrush = Brush.linearGradient(listOf(palette.accent.copy(alpha=if(aurora).055f else .015f),Color.Transparent),Offset(w*.70f,0f),Offset(w*.38f,h*.85f))
        val contourA = Brush.horizontalGradient(listOf(Color.Transparent,palette.accent.copy(alpha=if(aurora).22f else .07f),palette.secondary.copy(alpha=if(aurora).18f else .05f),Color.Transparent))
        val contourB = Brush.horizontalGradient(listOf(Color.Transparent,palette.secondary.copy(alpha=if(aurora).18f else .06f),palette.accent.copy(alpha=if(aurora).24f else .07f),Color.Transparent))
        val ribbonStroke=Stroke(1.25.dp.toPx(),cap=StrokeCap.Round); val fineStroke=Stroke(.85.dp.toPx(),cap=StrokeCap.Round)
        onDrawBehind { drawPath(prism,prismBrush); drawPath(upperFill,upperBrush); drawPath(midFill,midBrush); drawPath(lowerFill,lowerBrush); drawPath(upperRibbon,contourA,style=fineStroke); drawPath(midRibbon,contourB,style=ribbonStroke); drawPath(lowerRibbon,contourA,style=fineStroke); if(aurora) stars.forEachIndexed { i,p -> drawPath(p,color=(if(i%2==0)palette.accent else palette.secondary).copy(alpha=.18f)) } }
    })
}
