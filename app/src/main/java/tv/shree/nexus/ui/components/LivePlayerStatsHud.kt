package tv.shree.nexus.ui.components

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import tv.shree.nexus.engine.TelegramStreamProxy
import tv.shree.nexus.model.DecoderPriority
import java.util.Locale

private data class LiveStatsSnapshot(
    val videoLine: String = "Video: probing...",
    val audioLine: String = "Audio: --",
    val bufferLine: String = "Buffer: 0.0s • Drops: 0",
    val decoderLine: String = "Decoder: Auto",
    val telegramLine: String? = null
)

/**
 * Compact, non-focusable real-time playback telemetry HUD for Video Player and Live TV.
 * Polls Media3 formats, decoder counters, buffer ahead, and Telegram Virtual-RAM ring
 * every 750ms ONLY while [visible] is true.
 */
@OptIn(UnstableApi::class)
@Composable
fun LivePlayerStatsHud(
    visible: Boolean,
    player: Player?,
    streamUri: String?,
    decoderPriority: DecoderPriority,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    if (!visible || player == null) return

    val metrics = LocalNexusMetrics.current
    var snapshot by remember(player, streamUri) {
        mutableStateOf(LiveStatsSnapshot(decoderLine = "Decoder: ${decoderPriority.label}"))
    }

    LaunchedEffect(visible, player, streamUri, decoderPriority) {
        while (visible) {
            val exo = player as? ExoPlayer
            val vf = runCatching { exo?.videoFormat }.getOrNull()
            val af = runCatching { exo?.audioFormat }.getOrNull()
            val dropped = runCatching { exo?.videoDecoderCounters?.droppedBufferCount ?: 0 }.getOrDefault(0)
            val bufferedAheadSec = runCatching {
                ((player.bufferedPosition - player.currentPosition).coerceAtLeast(0L) / 1000f)
            }.getOrDefault(0f)

            val vRes = if (vf != null && vf.width > 0 && vf.height > 0) "${vf.width}x${vf.height}" else "--"
            val vFps = if (vf != null && vf.frameRate > 0f) " ${vf.frameRate.toInt()}fps" else ""
            val vCodec = vf?.sampleMimeType?.substringAfterLast('/')?.uppercase(Locale.ROOT)?.let { " • $it" } ?: ""
            val vLine = "Video: $vRes$vFps$vCodec"

            val aCh = if (af != null && af.channelCount > 0) "${af.channelCount}ch" else "--"
            val aCodec = af?.sampleMimeType?.substringAfterLast('/')?.uppercase(Locale.ROOT)?.let { " • $it" } ?: ""
            val aRate = if (af != null && af.sampleRate > 0) " • ${af.sampleRate / 1000}kHz" else ""
            val aLine = "Audio: $aCh$aCodec$aRate"

            val bufFormatted = String.format(Locale.US, "%.1fs", bufferedAheadSec)
            val bLine = "Buffer: +$bufFormatted • Drops: $dropped"

            val tgTel = if (!streamUri.isNullOrBlank() && TelegramStreamProxy.isLocalTelegramProxyUrl(streamUri)) {
                TelegramStreamProxy.getStreamTelemetry(streamUri)
            } else {
                null
            }
            val tgLine = tgTel?.let { t ->
                val ringMb = t.diskRingBytes / (1024f * 1024f)
                val capMb = (t.diskRingCapBytes / (1024f * 1024f)).coerceAtLeast(1f)
                val ramMb = t.ramBytes / (1024f * 1024f)
                String.format(
                    Locale.US,
                    "TG Ring: %.1f/%.0fMB • RAM: %.1fMB (%d blk)",
                    ringMb,
                    capMb,
                    ramMb,
                    t.ramBlocks
                )
            }

            snapshot = LiveStatsSnapshot(
                videoLine = vLine,
                audioLine = aLine,
                bufferLine = bLine,
                decoderLine = "Decoder: ${decoderPriority.label}",
                telegramLine = tgLine
            )
            delay(750L)
        }
    }

    val shape = remember(metrics.radiusMd) { RoundedCornerShape(metrics.radiusMd) }
    Column(
        modifier = modifier
            .testTag("live_player_stats_hud")
            .clip(shape)
            .background(Color(0xD8050B0F))
            .border(0.9.dp, palette.accent.copy(alpha = 0.55f), shape)
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.gapXs)
        ) {
            Box(
                modifier = Modifier
                    .size(metrics.scaledDp(6f, min = 5f, max = 8f))
                    .clip(CircleShape)
                    .background(palette.accent)
            )
            Text(
                text = "LIVE STATS",
                color = palette.accent,
                fontFamily = NexusMonoFont,
                fontSize = metrics.microSp,
                fontWeight = FontWeight.ExtraBold
            )
        }
        Text(
            text = snapshot.videoLine,
            color = Color.White,
            fontFamily = NexusMonoFont,
            fontSize = metrics.microSp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = snapshot.audioLine,
            color = palette.textSecondary,
            fontFamily = NexusMonoFont,
            fontSize = metrics.microSp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = snapshot.bufferLine,
            color = palette.textSecondary,
            fontFamily = NexusMonoFont,
            fontSize = metrics.microSp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = snapshot.decoderLine,
            color = palette.textMuted,
            fontFamily = NexusMonoFont,
            fontSize = metrics.microSp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        snapshot.telegramLine?.let { tgText ->
            Text(
                text = tgText,
                color = palette.accent,
                fontFamily = NexusMonoFont,
                fontSize = metrics.microSp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Subtle transient status banner displayed while reconnecting or rehydrating a Telegram stream.
 */
@Composable
fun TelegramResumeStatusPill(
    statusText: String?,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    if (statusText.isNullOrBlank()) return
    val metrics = LocalNexusMetrics.current
    val shape = remember(metrics.radiusLg) { RoundedCornerShape(metrics.radiusLg) }
    Row(
        modifier = modifier
            .testTag("tg_resume_status_pill")
            .clip(shape)
            .background(Color(0xE0071217))
            .border(1.dp, palette.accent.copy(alpha = 0.65f), shape)
            .padding(horizontal = metrics.gapMd, vertical = metrics.gapSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(metrics.gapSm)
    ) {
        CircularProgressIndicator(
            color = palette.accent,
            strokeWidth = 2.dp,
            modifier = Modifier.size(metrics.scaledDp(14f, min = 12f, max = 18f))
        )
        Text(
            text = statusText,
            color = Color.White,
            fontSize = metrics.captionSp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
