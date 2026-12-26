package tv.shree.nexus.ui.components

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import kotlinx.coroutines.delay
import tv.shree.nexus.engine.isSoftwareVideoDecoder
import java.util.Locale

private data class VideoDebugSnapshot(
    val resolutionLabel: String = "—",
    val fpsLabel: String = "—",
    val droppedFrames: Int = 0,
    val renderedFrames: Int = 0,
    val videoBitrateBps: Long = 0L,
    val estimatedBandwidthBps: Long = 0L,
    val bufferedAheadSec: Float = 0f,
    val playbackStateLabel: String = "IDLE",
    val decoderName: String = "—",
    val isSoftwareDecoder: Boolean = false
)

/**
 * Lightweight, non-focusable developer telemetry overlay for Android TV playback diagnostics.
 * Displays live resolution, dropped frames, bitrate/bandwidth, buffer health, and active HW/SW decoder.
 * Polls strictly every 500ms only while mounted (zero overhead when disabled).
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoDebugStatsOverlay(
    player: ExoPlayer,
    bandwidthMeter: DefaultBandwidthMeter?,
    isHlsStream: Boolean,
    decoderLabelOverride: String,
    isSoftwareDecoderOverride: Boolean,
    initialDroppedFrames: Int = 0,
    palette: NexusPalette,
    modifier: Modifier = Modifier
) {
    val metrics = LocalNexusMetrics.current
    var liveDroppedEvents by remember(player) { mutableIntStateOf(initialDroppedFrames) }
    var liveDecoderName by remember(player) { mutableStateOf(decoderLabelOverride) }
    var liveDecoderIsSw by remember(player) { mutableStateOf(isSoftwareDecoderOverride) }
    var totalBitrateEstimate by remember(player) { mutableLongStateOf(0L) }
    var snapshot by remember(player) { mutableStateOf(VideoDebugSnapshot()) }

    DisposableEffect(player) {
        val listener = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                liveDecoderName = decoderName
                liveDecoderIsSw = isSoftwareVideoDecoder(decoderName)
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                liveDroppedEvents += droppedFrames
            }

            override fun onBandwidthEstimate(
                eventTime: AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long
            ) {
                if (bitrateEstimate > 0L) {
                    totalBitrateEstimate = bitrateEstimate
                }
            }
        }
        player.addAnalyticsListener(listener)
        onDispose {
            runCatching { player.removeAnalyticsListener(listener) }
        }
    }

    LaunchedEffect(player, bandwidthMeter, decoderLabelOverride, isSoftwareDecoderOverride) {
        if (liveDecoderName.isBlank() && decoderLabelOverride.isNotBlank()) {
            liveDecoderName = decoderLabelOverride
            liveDecoderIsSw = isSoftwareDecoderOverride
        }
        while (true) {
            val next = runCatching {
                val vf = player.videoFormat
                val vs = player.videoSize
                val w = if (vs.width > 0) vs.width else (vf?.width ?: 0)
                val h = if (vs.height > 0) vs.height else (vf?.height ?: 0)
                val res = if (w > 0 && h > 0) "${w}×${h}" else "Pending"
                val fps = vf?.frameRate ?: -1f
                val fpsText = if (fps > 0f && fps.isFinite()) {
                    String.format(Locale.US, "%.2f fps", fps)
                } else {
                    "—"
                }

                val counters = player.videoDecoderCounters
                val counterDropped = counters?.droppedBufferCount ?: 0
                val dropped = maxOf(counterDropped, liveDroppedEvents, initialDroppedFrames)
                val rendered = counters?.renderedOutputBufferCount ?: 0

                val videoBr = when {
                    vf != null && vf.bitrate > 0 -> vf.bitrate.toLong()
                    vf != null && vf.peakBitrate > 0 -> vf.peakBitrate.toLong()
                    else -> 0L
                }
                val bwEst = (bandwidthMeter?.bitrateEstimate ?: totalBitrateEstimate)
                    .takeIf { it > 0L && it != Long.MAX_VALUE }
                    ?: totalBitrateEstimate

                val curPos = player.currentPosition.coerceAtLeast(0L)
                val bufPos = player.bufferedPosition.coerceAtLeast(curPos)
                val aheadSec = ((bufPos - curPos).coerceAtLeast(0L)) / 1000f

                val stateLabel = when (player.playbackState) {
                    Player.STATE_BUFFERING -> "BUFFERING"
                    Player.STATE_READY -> if (player.isPlaying) "PLAYING" else "PAUSED"
                    Player.STATE_ENDED -> "ENDED"
                    else -> "IDLE"
                }

                val activeDecoder = liveDecoderName.ifBlank {
                    decoderLabelOverride.ifBlank { "Auto" }
                }

                VideoDebugSnapshot(
                    resolutionLabel = res,
                    fpsLabel = fpsText,
                    droppedFrames = dropped,
                    renderedFrames = rendered,
                    videoBitrateBps = videoBr,
                    estimatedBandwidthBps = bwEst,
                    bufferedAheadSec = aheadSec,
                    playbackStateLabel = stateLabel,
                    decoderName = activeDecoder,
                    isSoftwareDecoder = if (liveDecoderName.isNotBlank()) liveDecoderIsSw else isSoftwareDecoderOverride
                )
            }.getOrNull()
            if (next != null) {
                snapshot = next
            }
            delay(500L)
        }
    }

    val healthyColor = Color(0xFF4ADE80)
    val warnColor = Color(0xFFFBBF24)
    val criticalColor = palette.danger

    val droppedColor = when {
        snapshot.droppedFrames == 0 -> healthyColor
        snapshot.droppedFrames < 15 -> warnColor
        else -> criticalColor
    }
    val bufferColor = when {
        snapshot.bufferedAheadSec >= 8f -> healthyColor
        snapshot.bufferedAheadSec >= 3f -> warnColor
        else -> criticalColor
    }
    val bufferHealthLabel = when {
        snapshot.bufferedAheadSec >= 8f -> "HEALTHY"
        snapshot.bufferedAheadSec >= 3f -> "LOW"
        else -> "CRITICAL"
    }
    val bufferFraction = (snapshot.bufferedAheadSec / 20f).coerceIn(0.04f, 1f)
    val decoderTag = if (snapshot.decoderName == "Auto") "AUTO" else if (snapshot.isSoftwareDecoder) "SW" else "HW"
    val decoderTagColor = if (snapshot.isSoftwareDecoder) warnColor else healthyColor
    val streamTag = if (isHlsStream) "HLS" else "VOD"

    val cardShape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .testTag("video_debug_stats_overlay")
            .semantics { contentDescription = "Developer video playback diagnostics" }
            .widthIn(min = 216.dp, max = 286.dp)
            .clip(cardShape)
            .background(Color(0xCC060C12))
            .border(1.dp, palette.accent.copy(alpha = 0.42f), cardShape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DEBUG STATS • $streamTag",
                color = palette.accent,
                fontSize = metrics.microSp,
                fontFamily = NexusMonoFont,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
            Text(
                text = snapshot.playbackStateLabel,
                color = if (snapshot.playbackStateLabel == "BUFFERING") warnColor else Color.White.copy(alpha = 0.85f),
                fontSize = metrics.microSp,
                fontFamily = NexusMonoFont,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color(0x28FFFFFF))
        )

        DebugStatRow(
            label = "RES",
            value = "${snapshot.resolutionLabel}  •  ${snapshot.fpsLabel}",
            valueColor = Color.White
        )
        DebugStatRow(
            label = "DROPPED",
            value = "${snapshot.droppedFrames} / ${snapshot.renderedFrames} rnd",
            valueColor = droppedColor
        )
        DebugStatRow(
            label = "BITRATE",
            value = buildString {
                append(formatBitrateBps(snapshot.videoBitrateBps))
                if (snapshot.estimatedBandwidthBps > 0L) {
                    append(" • BW ${formatBitrateBps(snapshot.estimatedBandwidthBps)}")
                }
            },
            valueColor = Color.White
        )
        DebugStatRow(
            label = "DECODER",
            value = "[$decoderTag] ${snapshot.decoderName.take(22)}",
            valueColor = decoderTagColor
        )

        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "BUFFER",
                    color = palette.textMuted,
                    fontSize = metrics.microSp,
                    fontFamily = NexusMonoFont,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = String.format(Locale.US, "%.1fs • %s", snapshot.bufferedAheadSec, bufferHealthLabel),
                    color = bufferColor,
                    fontSize = metrics.microSp,
                    fontFamily = NexusMonoFont,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0x2EFFFFFF))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(bufferFraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(bufferColor)
                )
            }
        }
    }
}

@Composable
private fun DebugStatRow(
    label: String,
    value: String,
    valueColor: Color
) {
    val metrics = LocalNexusMetrics.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color(0xFF94A3B8),
            fontSize = metrics.microSp,
            fontFamily = NexusMonoFont,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = metrics.microSp,
            fontFamily = NexusMonoFont,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

private fun formatBitrateBps(bps: Long): String {
    return when {
        bps <= 0L -> "—"
        bps >= 1_000_000L -> String.format(Locale.US, "%.2f Mbps", bps / 1_000_000f)
        else -> "${bps / 1_000L} kbps"
    }
}
