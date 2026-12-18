package tv.shree.nexus.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.model.LiveTvChannel
import tv.shree.nexus.model.YourTubeVideoItem

/**
 * Local Room entity persisting recently watched Live TV channels for instant quick-resume
 * across app restarts and across multiple IPTV playlist sources.
 */
@Entity(tableName = "recent_live_channels")
data class RecentLiveChannelEntity(
    @PrimaryKey val channelUrl: String,
    val channelId: String,
    val channelName: String,
    val sourceId: String,
    val sourceName: String,
    val groupTitle: String,
    val logoUrl: String,
    val tvgId: String,
    val channelNumber: Int,
    val lastWatchedAtMs: Long,
    val watchCount: Int = 1
) {
    /** Convert this persisted Room record into a playable [LiveTvChannel] fallback entry. */
    fun toLiveTvChannel(): LiveTvChannel = LiveTvChannel(
        id = channelId.ifBlank { "room_${channelUrl.hashCode()}" },
        name = channelName.ifBlank { "Live Channel" },
        streamUrl = channelUrl,
        groupTitle = groupTitle.ifBlank { "Recent" },
        logoUrl = logoUrl,
        tvgId = tvgId,
        sourceId = sourceId,
        channelNumber = channelNumber
    )
}

/**
 * Local Room entity persisting recently watched YourTube videos along with playback
 * position and duration so users can resume right where they left off.
 */
@Entity(tableName = "recent_yourtube_videos")
data class RecentYourTubeVideoEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val channelName: String,
    val channelId: String,
    val publishedLabel: String,
    val durationLabel: String,
    val thumbnailUrl: String,
    val lastPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastWatchedAtMs: Long,
    val watchCount: Int = 1
) {
    /** Convert this Room entity into the UI [YourTubeVideoItem] card model. */
    fun toYourTubeVideoItem(): YourTubeVideoItem = YourTubeVideoItem(
        videoId = videoId,
        title = title,
        channelName = channelName.ifBlank { "YourTube" },
        channelId = channelId,
        publishedLabel = publishedLabel,
        durationLabel = durationLabel,
        thumbnailUrl = thumbnailUrl.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
        lastPositionMs = lastPositionMs.coerceAtLeast(0L),
        durationMs = durationMs.coerceAtLeast(0L)
    )

    /** Return resume timestamp if meaningfully in progress (>5s and <97% watched), else 0L. */
    fun resumePositionOrZero(): Long {
        if (lastPositionMs <= 5_000L) return 0L
        if (durationMs > 0L && lastPositionMs >= (durationMs * 0.97f).toLong()) return 0L
        return lastPositionMs
    }
}

/**
 * Reactive Room DAO exposing Live TV and YourTube recent watch histories via Kotlin Flow
 * and suspend mutations so UI threads are never blocked.
 */
@Dao
interface RecentMediaDao {
    @Query("SELECT * FROM recent_live_channels ORDER BY lastWatchedAtMs DESC LIMIT :limit")
    fun observeRecentLiveChannels(limit: Int = 24): Flow<List<RecentLiveChannelEntity>>

    @Query("SELECT * FROM recent_live_channels WHERE channelUrl = :channelUrl LIMIT 1")
    suspend fun getLiveChannelByUrl(channelUrl: String): RecentLiveChannelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLiveChannel(entity: RecentLiveChannelEntity)

    @Query("DELETE FROM recent_live_channels WHERE channelUrl = :channelUrl")
    suspend fun deleteLiveChannel(channelUrl: String)

    @Query("DELETE FROM recent_live_channels")
    suspend fun clearLiveChannels()

    @Query(
        "DELETE FROM recent_live_channels WHERE channelUrl NOT IN " +
            "(SELECT channelUrl FROM recent_live_channels ORDER BY lastWatchedAtMs DESC LIMIT :maxCount)"
    )
    suspend fun trimLiveChannels(maxCount: Int = 24)

    @Query("SELECT * FROM recent_yourtube_videos ORDER BY lastWatchedAtMs DESC LIMIT :limit")
    fun observeRecentYourTubeVideos(limit: Int = 24): Flow<List<RecentYourTubeVideoEntity>>

    @Query("SELECT * FROM recent_yourtube_videos WHERE videoId = :videoId LIMIT 1")
    suspend fun getYourTubeVideoById(videoId: String): RecentYourTubeVideoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertYourTubeVideo(entity: RecentYourTubeVideoEntity)

    @Query("DELETE FROM recent_yourtube_videos WHERE videoId = :videoId")
    suspend fun deleteYourTubeVideo(videoId: String)

    @Query("DELETE FROM recent_yourtube_videos")
    suspend fun clearYourTubeVideos()

    @Query(
        "DELETE FROM recent_yourtube_videos WHERE videoId NOT IN " +
            "(SELECT videoId FROM recent_yourtube_videos ORDER BY lastWatchedAtMs DESC LIMIT :maxCount)"
    )
    suspend fun trimYourTubeVideos(maxCount: Int = 24)
}

/**
 * Application-wide singleton Room Database storing recent watch history locally on device.
 */
@Database(
    entities = [RecentLiveChannelEntity::class, RecentYourTubeVideoEntity::class],
    version = 1,
    exportSchema = false
)
abstract class NexusRecentDatabase : RoomDatabase() {
    abstract fun recentMediaDao(): RecentMediaDao

    companion object {
        private const val DB_NAME = "shree_nexus_recent_media.db"

        @Volatile
        private var instance: NexusRecentDatabase? = null

        fun getInstance(context: Context): NexusRecentDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NexusRecentDatabase::class.java,
                    DB_NAME
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
        }
    }
}

/**
 * Repository abstracting all Room reads/writes for recently watched Live TV channels
 * and YourTube videos, including one-time legacy SharedPreferences migration.
 */
class RecentMediaRepository(
    private val appContext: Context,
    private val dao: RecentMediaDao
) {
    private val liveWriteMutex = Mutex()
    private val ytWriteMutex = Mutex()
    private val migrationMutex = Mutex()

    /** Reactive stream of recently watched Live TV channels (newest first). */
    val recentLiveChannels: Flow<List<RecentLiveChannelEntity>> = dao.observeRecentLiveChannels(MAX_LIVE_HISTORY)

    /** Reactive stream of recently watched YourTube videos (newest first). */
    val recentYourTubeVideos: Flow<List<RecentYourTubeVideoEntity>> = dao.observeRecentYourTubeVideos(MAX_YT_HISTORY)

    /** One-time background migration of legacy SharedPreferences watch history into Room. */
    suspend fun migrateLegacyIfNeeded(store: NexusStore) = withContext(Dispatchers.IO) {
        migrationMutex.withLock {
            val prefs = appContext.getSharedPreferences(PREF_MIGRATION_NAME, Context.MODE_PRIVATE)
            if (prefs.getBoolean(KEY_MIGRATED_V1, false)) return@withLock

            val now = System.currentTimeMillis()
            val legacyYt = store.loadYourTubeWatchHistory()
            legacyYt.forEachIndexed { idx, item ->
                val cleanId = item.videoId.trim()
                if (cleanId.isNotBlank() && dao.getYourTubeVideoById(cleanId) == null) {
                    dao.upsertYourTubeVideo(
                        RecentYourTubeVideoEntity(
                            videoId = cleanId,
                            title = item.title.ifBlank { "YourTube Video ($cleanId)" },
                            channelName = item.channelName.ifBlank { "YourTube" },
                            channelId = item.channelId,
                            publishedLabel = item.publishedLabel,
                            durationLabel = item.durationLabel,
                            thumbnailUrl = item.thumbnailUrl.ifBlank { "https://i.ytimg.com/vi/$cleanId/hqdefault.jpg" },
                            lastPositionMs = item.lastPositionMs.coerceAtLeast(0L),
                            durationMs = item.durationMs.coerceAtLeast(0L),
                            lastWatchedAtMs = (now - idx * 1_000L).coerceAtLeast(1L),
                            watchCount = 1
                        )
                    )
                }
            }

            val legacyUrls = store.loadRecentLiveChannels()
            if (legacyUrls.isNotEmpty()) {
                val sources = store.loadIptvSources()
                val channelsByUrl = linkedMapOf<String, Pair<LiveTvChannel, String>>()
                sources.forEach { src ->
                    store.loadCachedChannels(src.id).forEach { ch ->
                        if (ch.streamUrl.isNotBlank() && !channelsByUrl.containsKey(ch.streamUrl)) {
                            channelsByUrl[ch.streamUrl] = ch to src.name
                        }
                    }
                }
                legacyUrls.forEachIndexed { idx, url ->
                    val cleanUrl = url.trim()
                    if (cleanUrl.isNotBlank() && dao.getLiveChannelByUrl(cleanUrl) == null) {
                        val match = channelsByUrl[cleanUrl]
                        val ch = match?.first
                        val srcName = match?.second.orEmpty()
                        dao.upsertLiveChannel(
                            RecentLiveChannelEntity(
                                channelUrl = cleanUrl,
                                channelId = ch?.id ?: "legacy_${cleanUrl.hashCode()}",
                                channelName = ch?.name ?: "Live Channel",
                                sourceId = ch?.sourceId.orEmpty(),
                                sourceName = srcName,
                                groupTitle = ch?.groupTitle ?: "General",
                                logoUrl = ch?.logoUrl.orEmpty(),
                                tvgId = ch?.tvgId.orEmpty(),
                                channelNumber = ch?.channelNumber ?: 0,
                                lastWatchedAtMs = (now - idx * 1_000L).coerceAtLeast(1L),
                                watchCount = 1
                            )
                        )
                    }
                }
            }

            prefs.edit().putBoolean(KEY_MIGRATED_V1, true).apply()
        }
    }

    /** Record or bump a tuned Live TV channel inside Room off the Main Thread. */
    suspend fun recordLiveChannel(channel: LiveTvChannel, sourceName: String = "") = withContext(Dispatchers.IO) {
        val url = channel.streamUrl.trim()
        if (url.isBlank()) return@withContext
        liveWriteMutex.withLock {
            val existing = dao.getLiveChannelByUrl(url)
            dao.upsertLiveChannel(
                RecentLiveChannelEntity(
                    channelUrl = url,
                    channelId = channel.id.ifBlank { existing?.channelId ?: "live_${url.hashCode()}" },
                    channelName = channel.name.ifBlank { existing?.channelName ?: "Live Channel" },
                    sourceId = channel.sourceId.ifBlank { existing?.sourceId.orEmpty() },
                    sourceName = sourceName.ifBlank { existing?.sourceName.orEmpty() },
                    groupTitle = channel.groupTitle.ifBlank { existing?.groupTitle ?: "General" },
                    logoUrl = channel.logoUrl.ifBlank { existing?.logoUrl.orEmpty() },
                    tvgId = channel.tvgId.ifBlank { existing?.tvgId.orEmpty() },
                    channelNumber = if (channel.channelNumber > 0) channel.channelNumber else (existing?.channelNumber ?: 0),
                    lastWatchedAtMs = System.currentTimeMillis(),
                    watchCount = (existing?.watchCount ?: 0) + 1
                )
            )
            dao.trimLiveChannels(MAX_LIVE_HISTORY)
        }
    }

    /** Remove a single channel from Live TV recent history. */
    suspend fun removeLiveChannel(channelUrl: String) = withContext(Dispatchers.IO) {
        val url = channelUrl.trim()
        if (url.isBlank()) return@withContext
        liveWriteMutex.withLock {
            dao.deleteLiveChannel(url)
        }
    }

    /** Clear all saved recent Live TV channels. */
    suspend fun clearLiveChannels() = withContext(Dispatchers.IO) {
        liveWriteMutex.withLock {
            dao.clearLiveChannels()
        }
    }

    /** Record a YourTube video launch/metadata update while preserving saved resume position. */
    suspend fun recordYourTubeWatch(item: YourTubeVideoItem) = withContext(Dispatchers.IO) {
        val cleanId = item.videoId.trim()
        if (cleanId.isBlank()) return@withContext
        ytWriteMutex.withLock {
            val existing = dao.getYourTubeVideoById(cleanId)
            val resolvedPos = if (item.lastPositionMs > 0L) item.lastPositionMs else (existing?.lastPositionMs ?: 0L)
            val resolvedDur = maxOf(item.durationMs, existing?.durationMs ?: 0L)
            dao.upsertYourTubeVideo(
                RecentYourTubeVideoEntity(
                    videoId = cleanId,
                    title = item.title.ifBlank { existing?.title ?: "YourTube Video ($cleanId)" },
                    channelName = item.channelName.ifBlank { existing?.channelName ?: "YourTube" },
                    channelId = item.channelId.ifBlank { existing?.channelId.orEmpty() },
                    publishedLabel = item.publishedLabel.ifBlank { existing?.publishedLabel.orEmpty() },
                    durationLabel = item.durationLabel.ifBlank { existing?.durationLabel.orEmpty() },
                    thumbnailUrl = item.thumbnailUrl.ifBlank {
                        existing?.thumbnailUrl ?: "https://i.ytimg.com/vi/$cleanId/hqdefault.jpg"
                    },
                    lastPositionMs = resolvedPos.coerceAtLeast(0L),
                    durationMs = resolvedDur.coerceAtLeast(0L),
                    lastWatchedAtMs = System.currentTimeMillis(),
                    watchCount = (existing?.watchCount ?: 0) + 1
                )
            )
            dao.trimYourTubeVideos(MAX_YT_HISTORY)
        }
    }

    /** Persist live Media3 playback progress for a YourTube video atomically in Room. */
    suspend fun updateYourTubeProgress(
        videoId: String,
        positionMs: Long,
        durationMs: Long,
        fallbackTitle: String = ""
    ) = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return@withContext
        ytWriteMutex.withLock {
            val existing = dao.getYourTubeVideoById(cleanId)
            val nextDur = maxOf(durationMs.coerceAtLeast(0L), existing?.durationMs ?: 0L)
            val nextPos = positionMs.coerceAtLeast(0L)
            dao.upsertYourTubeVideo(
                RecentYourTubeVideoEntity(
                    videoId = cleanId,
                    title = existing?.title?.ifBlank { fallbackTitle } ?: fallbackTitle.ifBlank { "YourTube Video ($cleanId)" },
                    channelName = existing?.channelName ?: "YourTube",
                    channelId = existing?.channelId.orEmpty(),
                    publishedLabel = existing?.publishedLabel.orEmpty(),
                    durationLabel = existing?.durationLabel.orEmpty(),
                    thumbnailUrl = existing?.thumbnailUrl ?: "https://i.ytimg.com/vi/$cleanId/hqdefault.jpg",
                    lastPositionMs = nextPos,
                    durationMs = nextDur,
                    lastWatchedAtMs = System.currentTimeMillis(),
                    watchCount = existing?.watchCount ?: 1
                )
            )
            dao.trimYourTubeVideos(MAX_YT_HISTORY)
        }
    }

    /** Fetch the saved resume position (ms) for a YourTube video if still in progress. */
    suspend fun getYourTubeResumePositionMs(videoId: String): Long = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return@withContext 0L
        dao.getYourTubeVideoById(cleanId)?.resumePositionOrZero() ?: 0L
    }

    /** Delete a single YourTube video from Room Continue Watching history. */
    suspend fun removeYourTubeVideo(videoId: String) = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isBlank()) return@withContext
        ytWriteMutex.withLock {
            dao.deleteYourTubeVideo(cleanId)
        }
    }

    /** Clear all YourTube watch history entries in Room. */
    suspend fun clearYourTubeVideos() = withContext(Dispatchers.IO) {
        ytWriteMutex.withLock {
            dao.clearYourTubeVideos()
        }
    }

    companion object {
        private const val MAX_LIVE_HISTORY = 24
        private const val MAX_YT_HISTORY = 24
        private const val PREF_MIGRATION_NAME = "shree_room_migration_v1"
        private const val KEY_MIGRATED_V1 = "room_recent_media_v1_migrated"

        fun create(context: Context): RecentMediaRepository {
            val appCtx = context.applicationContext
            return RecentMediaRepository(
                appContext = appCtx,
                dao = NexusRecentDatabase.getInstance(appCtx).recentMediaDao()
            )
        }
    }
}
