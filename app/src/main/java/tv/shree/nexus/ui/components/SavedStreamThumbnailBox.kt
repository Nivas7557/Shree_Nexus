package tv.shree.nexus.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tv.shree.nexus.engine.StreamThumbnailExtractor
import tv.shree.nexus.model.SavedStream

/**
 * Shared viewport-dynamic stream thumbnail preview box used by Browser Start Page & Video Player Hub.
 * Renders cached/captured JPEG video frames cleanly with an atmospheric format + Play overlay.
 */
@Composable
fun SavedStreamThumbnailBox(
    stream: SavedStream,
    palette: NexusPalette,
    modifier: Modifier = Modifier,
    offlineActive: Boolean = false,
    onThumbnailCaptured: ((streamId: String, path: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val metrics = LocalNexusMetrics.current
    val tokens = LocalNexusTokens.current
    var thumbBitmap by remember(stream.id, stream.thumbnailPath) { mutableStateOf<Bitmap?>(null) }

    // Lazily load or extract stream preview frame on IO without blocking composition
    LaunchedEffect(stream.id, stream.url, stream.thumbnailPath) {
        if (stream.thumbnailPath.isBlank() && tv.shree.nexus.engine.TelegramStreamProxy.isDeadLocalProxyUrl(stream.url)) {
            thumbBitmap = null
            return@LaunchedEffect
        }
        thumbBitmap = StreamThumbnailExtractor.loadOrCaptureThumbnail(
            context = context,
            stream = stream,
            onCapturedPath = { path -> onThumbnailCaptured?.invoke(stream.id, path) }
        )
    }

    val shape = RoundedCornerShape(tokens.radiusSm)
    val accentTint = if (offlineActive) palette.accent else palette.secondary
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        accentTint.copy(alpha = 0.20f),
                        palette.cardSurfaceBase.copy(alpha = 0.90f)
                    )
                )
            )
            .border(0.85.dp, palette.crystalPanelBorderBrush, shape),
        contentAlignment = Alignment.Center
    ) {
        val bmp = thumbBitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = stream.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0x8A030709))
                        )
                    )
            )
        } else {
            VectorIcon(
                type = "PLAY",
                tint = accentTint.copy(alpha = 0.85f),
                modifier = Modifier.size(metrics.iconMd)
            )
        }

        // Format badge pill anchored cleanly at top-start
        Text(
            text = stream.format.ifBlank { "STREAM" },
            color = Color.Black,
            style = LocalTextStyle.current.copy(shadow = Shadow.None),
            fontSize = metrics.microSp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(tokens.spaceXs)
                .clip(RoundedCornerShape(tokens.radiusSm * 0.6f))
                .background(palette.accent.copy(alpha = 0.92f))
                .padding(horizontal = tokens.spaceXs, vertical = tokens.spaceXs * 0.25f)
        )
    }
}
