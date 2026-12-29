package tv.shree.nexus.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.shree.nexus.model.SavedStream
import java.io.File
import java.io.FileOutputStream

/**
 * Captures and caches lightweight video frame thumbnails for SavedStream items captured via StreamRadar.
 * Uses bounded concurrency and timeout-guarded MediaMetadataRetriever extraction so network streams never block UI.
 */
object StreamThumbnailExtractor {
    private val bitmapCache = object : LruCache<String, Bitmap>(4_096) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }
    private val extractionSemaphore = Semaphore(permits = 2)

    // Cap saved-stream thumbnail cache in KB by device RAM tier (2 MB on 1 GB TV, 4 MB on 2 GB, 8 MB on Standard)
    fun configureForTier(tier: DeviceRamTier) {
        val targetKb = when (tier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> 2_048
            DeviceRamTier.CONSTRAINED_2GB -> 4_096
            DeviceRamTier.STANDARD -> 8_192
        }
        bitmapCache.resize(targetKb)
    }

    // Extracts a scaled 16:9 thumbnail frame from a stream URL or local file and saves it in app cache.
    suspend fun captureAndSaveThumbnail(
        context: Context,
        stream: SavedStream
    ): String? = withContext(Dispatchers.IO) {
        val existingPath = stream.thumbnailPath
        if (existingPath.isNotBlank() && File(existingPath).exists()) {
            return@withContext existingPath
        }

        val thumbDir = File(context.cacheDir, "stream_thumbs").apply { mkdirs() }
        val targetFile = File(thumbDir, "${stream.id.ifBlank { stream.url.hashCode().toString() }}.jpg")
        if (targetFile.exists() && targetFile.length() > 512L) {
            return@withContext targetFile.absolutePath
        }

        extractionSemaphore.withPermit {
            val extracted: Bitmap? = withTimeoutOrNull(4_500L) {
                extractFrameBitmap(context, stream.url, stream.headers)
            }
            if (extracted != null) {
                val scaled = scaleToMaxWidth(extracted, 320)
                runCatching {
                    FileOutputStream(targetFile).use { out ->
                        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    }
                    bitmapCache.put(targetFile.absolutePath, scaled)
                    if (scaled !== extracted) extracted.recycle()
                    targetFile.absolutePath
                }.getOrNull()
            } else {
                null
            }
        }
    }

    // Loads a persisted thumbnail bitmap from cache/disk or lazily captures one if missing.
    suspend fun loadOrCaptureThumbnail(
        context: Context,
        stream: SavedStream,
        onCapturedPath: (String) -> Unit
    ): Bitmap? = withContext(Dispatchers.IO) {
        val existing = stream.thumbnailPath
        if (existing.isNotBlank()) {
            bitmapCache.get(existing)?.takeUnless { it.isRecycled }?.let { return@withContext it }
            val file = File(existing)
            if (file.exists() && file.length() > 0L) {
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()
                if (decoded != null) {
                    bitmapCache.put(existing, decoded)
                    return@withContext decoded
                }
            }
        }

        val capturedPath = captureAndSaveThumbnail(context, stream) ?: return@withContext null
        withContext(Dispatchers.Main) {
            onCapturedPath(capturedPath)
        }
        bitmapCache.get(capturedPath)?.takeUnless { it.isRecycled }
            ?: runCatching {
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                BitmapFactory.decodeFile(capturedPath, opts)
            }.getOrNull()?.also {
                bitmapCache.put(capturedPath, it)
            }
    }

    // Trim thumbnail LRU cache by half during moderate memory pressure.
    fun trimHalf() {
        bitmapCache.trimToSize((bitmapCache.size() / 2).coerceAtLeast(0))
    }

    // Evict all cached stream thumbnail bitmaps under low/critical memory pressure.
    fun clearCache() {
        bitmapCache.evictAll()
    }

    // Removes cached thumbnail file when a SavedStream is deleted.
    fun deleteThumbnail(path: String) {
        if (path.isBlank()) return
        bitmapCache.remove(path)
        runCatching { File(path).delete() }
    }

    // Extracts a lightweight thumbnail using scaled decode on API 27+ to avoid full-resolution codec buffers.
    private fun extractFrameBitmap(
        context: Context,
        streamUrl: String,
        headers: Map<String, String>
    ): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            val uri = Uri.parse(streamUrl)
            val scheme = uri.scheme?.lowercase().orEmpty()
            when {
                scheme == "content" || scheme == "file" -> {
                    retriever.setDataSource(context, uri)
                }
                scheme == "http" || scheme == "https" -> {
                    retriever.setDataSource(streamUrl, headers)
                }
                else -> {
                    retriever.setDataSource(streamUrl)
                }
            }
            val scaledPrimary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                runCatching {
                    retriever.getScaledFrameAtTime(
                        3_000_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        320,
                        180
                    )
                }.getOrNull()
                    ?: runCatching {
                        retriever.getScaledFrameAtTime(
                            0L,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            320,
                            180
                        )
                    }.getOrNull()
            } else {
                null
            }
            scaledPrimary
                ?: retriever.getFrameAtTime(3_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.embeddedPicture?.let { bytes ->
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = 2
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleToMaxWidth(src: Bitmap, maxWidth: Int): Bitmap {
        if (src.width <= maxWidth || src.width <= 0 || src.height <= 0) return src
        val ratio = maxWidth.toFloat() / src.width.toFloat()
        val targetHeight = (src.height * ratio).toInt().coerceAtLeast(1)
        return runCatching { Bitmap.createScaledBitmap(src, maxWidth, targetHeight, true) }.getOrDefault(src)
    }
}
