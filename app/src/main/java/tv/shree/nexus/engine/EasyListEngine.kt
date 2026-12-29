package tv.shree.nexus.engine

import android.content.Context
import android.webkit.WebResourceResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URL
import java.util.Arrays
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

// Protection preset modes for ShreeShield (Balanced / Maximum / Custom)
enum class ShieldFilterPreset(val id: String, val label: String, val subtitle: String) {
    BALANCED(
        id = "balanced",
        label = "Balanced",
        subtitle = "Fast TV-safe blocking (AdGuard DNS, OISD Small, HaGeZi Normal, EasyList, uBlock)"
    ),
    MAXIMUM(
        id = "maximum",
        label = "Maximum",
        subtitle = "1DM-grade heavy shield (+ OISD Big, HaGeZi Pro, 1Hosts Lite, EasyPrivacy & Popups)"
    ),
    CUSTOM(
        id = "custom",
        label = "Custom",
        subtitle = "Personalized filter list selection & manual rules"
    );

    companion object {
        fun fromId(id: String?): ShieldFilterPreset =
            entries.find { it.id == id } ?: BALANCED
    }
}

// Metadata for a single downloadable open-source or custom filter list
data class ShieldFilterListItem(
    val id: String,
    val name: String,
    val category: String,
    val url: String,
    val enabled: Boolean,
    val isBuiltIn: Boolean = true,
    val inBalanced: Boolean = false,
    val inMaximum: Boolean = true,
    val isUnbreakList: Boolean = false,
    val filterCount: Int = 0,
    val sizeBytes: Long = 0L,
    val lastUpdatedMs: Long = 0L,
    val lastError: String = ""
)

// Reactive UI snapshot published to ShreeShieldPanel and ShreeShieldSettingsDialog
data class ShieldEngineState(
    val preset: ShieldFilterPreset = ShieldFilterPreset.BALANCED,
    val lists: List<ShieldFilterListItem> = emptyList(),
    val manualRules: List<String> = emptyList(),
    val totalActiveFilters: Int = 0,
    val isUpdating: Boolean = false,
    val updateStatus: String = "",
    val lastUpdatedMs: Long = 0L
)

// Immutable lock-free snapshot swapped atomically for O(log N) microsecond WebView IO lookups
private class CompiledShieldIndex(
    val blockedDomainHashes: LongArray,
    val popupDomainHashes: LongArray,
    val unbreakDomainHashes: LongArray,
    val dynamicUrlPatterns: List<String>,
    val hostCosmeticRules: Map<String, String>,
    val totalRuleCount: Int
)

/**
 * ShreeShield Pro Engine (v5 — AdGuard HostlistsRegistry + 1DM-Grade Multi-List Binary Engine):
 * - Downloads open-source community lists (AdGuard DNS, OISD, HaGeZi, 1Hosts, uBlock, EasyList, Fanboy)
 *   once on install and caches compiled 64-bit sorted LongArray hashes (~8 MB RAM even for 1,000,000 domains!).
 * - Supports Hosts format (0.0.0.0 / 127.0.0.1), plain domains, ABP/uBlock rules (||domain^, $popup,
 *   $document, $third-party, @@|| allowlists), URL path patterns, and per-host cosmetic CSS (##.selector).
 * - Protects core web/CDN/auth/Telegram infrastructure so sites never break.
 */
object EasyListEngine {
    private const val OLD_CACHE_FILE_V2 = "shree_shield_pro_domains_v2.txt"
    private const val OLD_CACHE_FILE_V3 = "shree_shield_pro_domains_v3.txt"
    private const val OLD_CACHE_FILE_V4 = "shree_shield_pro_domains_v4.txt"
    private const val OLD_UNBREAK_V4 = "shree_shield_unbreak_v4.txt"

    private const val SHIELD_DIR_NAME = "shree_shield_v5"
    private const val CONFIG_FILE_NAME = "shield_config.json"
    private const val COMPILED_BIN_NAME = "shield_index_v5.bin"
    private const val BIN_MAGIC = 0x53485235 // "SHR5"
    private const val CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L

    // RAM-tier scaled bounds so 1 GB ARMv7a TV boxes keep compiled adblock arrays lightweight (~1.5 MB)
    @Volatile var maxUniqueDomains: Int = 450_000
        private set
    @Volatile var maxPopupDomains: Int = 60_000
        private set
    @Volatile var maxUnbreakDomains: Int = 18_000
        private set
    @Volatile var maxDynamicUrlPatterns: Int = 280
        private set
    @Volatile var maxCosmeticHosts: Int = 1_500
        private set
    private const val MAX_SELECTORS_PER_HOST = 12

    fun configureForTier(tier: DeviceRamTier) {
        when (tier) {
            DeviceRamTier.ULTRA_LEAN_1GB -> {
                maxUniqueDomains = 180_000
                maxPopupDomains = 30_000
                maxUnbreakDomains = 10_000
                maxDynamicUrlPatterns = 150
                maxCosmeticHosts = 400
            }
            DeviceRamTier.CONSTRAINED_2GB -> {
                maxUniqueDomains = 450_000
                maxPopupDomains = 60_000
                maxUnbreakDomains = 18_000
                maxDynamicUrlPatterns = 280
                maxCosmeticHosts = 1_500
            }
            DeviceRamTier.STANDARD -> {
                maxUniqueDomains = 900_000
                maxPopupDomains = 120_000
                maxUnbreakDomains = 30_000
                maxDynamicUrlPatterns = 450
                maxCosmeticHosts = 3_500
            }
        }
    }

    // Curated AdGuard HostlistsRegistry + uBlock + EasyList + Fanboy catalog (zero broken mirrors)
    private fun defaultCatalog(): List<ShieldFilterListItem> = listOf(
        ShieldFilterListItem(
            id = "adguard_dns",
            name = "AdGuard DNS Filter",
            category = "AdGuard",
            url = "https://adguardteam.github.io/HostlistsRegistry/assets/filter_1.txt",
            enabled = true,
            inBalanced = true,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "oisd_small",
            name = "OISD Blocklist Small",
            category = "OISD",
            url = "https://adguardteam.github.io/HostlistsRegistry/assets/filter_5.txt",
            enabled = true,
            inBalanced = true,
            inMaximum = false
        ),
        ShieldFilterListItem(
            id = "oisd_big",
            name = "OISD Blocklist Big",
            category = "OISD",
            url = "https://adguardteam.github.io/HostlistsRegistry/assets/filter_27.txt",
            enabled = false,
            inBalanced = false,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "hagezi_normal",
            name = "HaGeZi Multi Normal",
            category = "HaGeZi",
            url = "https://adguardteam.github.io/HostlistsRegistry/assets/filter_34.txt",
            enabled = true,
            inBalanced = true,
            inMaximum = false
        ),
        ShieldFilterListItem(
            id = "hagezi_pro",
            name = "HaGeZi Multi Pro",
            category = "HaGeZi",
            url = "https://adguardteam.github.io/HostlistsRegistry/assets/filter_48.txt",
            enabled = false,
            inBalanced = false,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "hagezi_tif",
            name = "HaGeZi Threat & Popunder Feeds",
            category = "Malware",
            url = "https://adguardteam.github.io/HostlistsRegistry/assets/filter_44.txt",
            enabled = true,
            inBalanced = true,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "onehosts_lite",
            name = "1Hosts (Lite)",
            category = "1Hosts",
            url = "https://adguardteam.github.io/HostlistsRegistry/assets/filter_24.txt",
            enabled = false,
            inBalanced = false,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "easylist",
            name = "EasyList (Web Ads)",
            category = "EasyList",
            url = "https://easylist.to/easylist/easylist.txt",
            enabled = true,
            inBalanced = true,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "easyprivacy",
            name = "EasyPrivacy (Trackers)",
            category = "Privacy",
            url = "https://easylist.to/easylist/easyprivacy.txt",
            enabled = false,
            inBalanced = false,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "ublock_filters",
            name = "uBlock Filters (Popups & Ads)",
            category = "uBlock",
            url = "https://ublockorigin.github.io/uAssets/filters/filters.txt",
            enabled = true,
            inBalanced = true,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "ublock_badware",
            name = "uBlock Badware Risks",
            category = "uBlock",
            url = "https://ublockorigin.github.io/uAssets/filters/badware.txt",
            enabled = true,
            inBalanced = true,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "ublock_unbreak",
            name = "uBlock Unbreak (Compatibility)",
            category = "Unbreak",
            url = "https://ublockorigin.github.io/uAssets/filters/unbreak.txt",
            enabled = true,
            inBalanced = true,
            inMaximum = true,
            isUnbreakList = true
        ),
        ShieldFilterListItem(
            id = "peter_lowe",
            name = "Peter Lowe Ad & Trackers",
            category = "Hosts",
            url = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=0&mimetype=plaintext",
            enabled = true,
            inBalanced = true,
            inMaximum = true
        ),
        ShieldFilterListItem(
            id = "fanboy_indian",
            name = "Fanboy Indian Filter",
            category = "Regional",
            url = "https://easylist-downloads.adblockplus.org/indianlist.txt",
            enabled = true,
            inBalanced = true,
            inMaximum = true
        )
    )

    // Core web infrastructure, CDNs, auth, search & video hosts that MUST NEVER be blocked by any filter list!
    private val protectedCoreHosts: Set<String> = hashSetOf(
        "google.com", "google.co.in", "googleapis.com", "gstatic.com", "googleusercontent.com",
        "googlevideo.com", "youtube.com", "youtu.be", "ytimg.com", "ggpht.com",
        "cloudflare.com", "cloudflareinsights.com", "challenges.cloudflare.com", "cf-ipfs.com",
        "cloudfront.net", "amazonaws.com", "s3.amazonaws.com",
        "jsdelivr.net", "unpkg.com", "cdnjs.com", "bootstrapcdn.com", "jquery.com",
        "akamaihd.net", "akamaized.net", "fastly.net", "fastlylb.net", "edgecastcdn.net", "stackpathcdn.com",
        "duckduckgo.com", "bing.com", "startpage.com", "yahoo.com", "wikipedia.org", "wikimedia.org",
        "github.com", "githubusercontent.com", "gitlab.com", "reddit.com", "redd.it", "redditstatic.com",
        "vimeo.com", "vimeocdn.com", "dailymotion.com", "dmcdn.net", "twitch.tv", "jtvnw.net",
        "imdb.com", "media-amazon.com", "tmdb.org", "themoviedb.org",
        "apple.com", "icloud.com", "microsoft.com", "live.com", "msn.com", "azureedge.net",
        "hcaptcha.com", "recaptcha.net", "stripe.com", "paypal.com", "gravatar.com", "wp.com",
        "instagram.com", "cdninstagram.com", "fbcdn.net", "twitter.com", "x.com", "twimg.com",
        "telegram.org", "web.telegram.org", "t.me", "telegram.me", "telegram.dog", "telesco.pe", "cdn-telegram.org"
    )

    // Built-in strict ad, popunder, push-spam, and streaming-redirect networks active immediately even offline
    private val strictAdHosts: Set<String> = hashSetOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "googletagservices.com", "google-analytics.com", "adnxs.com",
        "adsafeprotected.com", "advertising.com", "taboola.com", "outbrain.com",
        "criteo.com", "pubmatic.com", "rubiconproject.com", "openx.net",
        "scorecardresearch.com", "zedo.com", "popads.net", "popcash.net",
        "propellerads.com", "adsterra.com", "exoclick.com", "juicyads.com",
        "trafficjunky.net", "mgid.com", "revcontent.com", "smartadserver.com",
        "unityads.unity3d.com", "applovin.com", "vungle.com", "inmobi.com",
        "chartboost.com", "moatads.com", "amazon-adsystem.com", "adcolony.com",
        "mediavine.com", "adthrive.com", "yieldmo.com", "bidswitch.net",
        "casalemedia.com", "indexww.com", "sharethrough.com", "33across.com",
        "histats.com", "statcounter.com", "hotjar.com", "adskeeper.com",
        "hilltopads.net", "clickadu.com", "monetag.com", "acscdn.com",
        "onclickmax.com", "realsrv.com", "tsyndicate.com", "wpadmngr.com",
        "adcash.com", "admaven.com", "richpush.co", "pushub.net",
        "betteradsystem.com", "highperformanceformat.com", "topcreativeformat.com",
        "profitablegate.com", "effectivegatecpm.com", "pemsrv.com", "magsrv.com",
        "bidgear.com", "galaksion.com", "evadav.com", "twinrdsrv.com",
        "a-ads.com", "coinzilla.com", "dtscout.com", "trafficstars.com",
        "ero-advertising.com", "plugrush.com", "zeroredirect1.com", "adsco.re",
        "adspyglass.com", "onclkds.com", "clkmon.com", "o333o.com",
        "mybestclick.net", "notifpush.com", "pushame.com", "pushwhy.com",
        "alwingulla.com", "glizauvo.net", "whugesto.net", "dolohen.com",
        "aucdn.net", "mndsrv.com", "exosrv.com", "adtng.com", "juicyads.in",
        "adxadserv.com", "swettry.com", "betwinner.com", "1xbet.com"
    )

    // Standard ad subresource URL markers (never matched against media files)
    private val standardAdUrlPatterns = listOf(
        "/pagead/", "/popunder", "popunder.js", "/adserver/", "/vast.xml",
        "/vpaid", "googlesyndication", "doubleclick", "banner_ad", "/ad_banner",
        "/popads", "/adsterra", "/exoclick", "/clickadu", "/pu.js", "/pop.js"
    )

    // Extra aggressive tracker, telemetry & click-hijack URL patterns
    private val aggressiveAdUrlPatterns = listOf(
        "/ads.js", "/ad.js", "/prebid", "/analytics.js", "fbevents.js",
        "gtm.js", "/pixel?", "/beacon", "/collect?", "/telemetry", "/click.php",
        "/out.php", "/redirect.php", "/interstitial", "/push-sw",
        "serviceworker-push", "zoneid=", "popunder"
    )

    // Trusted search engines & portals where cross-domain outbound links/popups are intentional user clicks
    private val searchAndPortalRoots: Set<String> = hashSetOf(
        "google.com", "google.co.in", "duckduckgo.com", "bing.com",
        "startpage.com", "yahoo.com", "wikipedia.org",
        "github.com", "reddit.com", "youtube.com", "youtu.be", "imdb.com",
        "telegram.org", "web.telegram.org", "t.me", "telegram.me", "telegram.dog"
    )

    // Common two-part public suffixes so sites like foo.co.in and ad.co.in are never misclassified as same-site
    private val multiPartSuffixes: Set<String> = hashSetOf(
        "co.in", "org.in", "net.in", "ac.in", "gov.in", "edu.in", "gen.in", "ind.in",
        "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk",
        "com.au", "net.au", "org.au", "co.nz", "co.jp", "ne.jp", "or.jp",
        "com.br", "com.sg", "com.my", "com.pk", "com.bd", "com.tr", "com.mx", "co.za", "co.id"
    )

    private val syncMutex = Mutex()

    @Volatile
    private var initialized = false

    // Atomic compiled lookup snapshot read lock-free by Chromium IO thread
    @Volatile
    private var activeIndex: CompiledShieldIndex = CompiledShieldIndex(
        blockedDomainHashes = buildSortedHashes(strictAdHosts),
        popupDomainHashes = LongArray(0),
        unbreakDomainHashes = LongArray(0),
        dynamicUrlPatterns = emptyList(),
        hostCosmeticRules = emptyMap(),
        totalRuleCount = strictAdHosts.size
    )

    private val _state = MutableStateFlow(
        ShieldEngineState(
            preset = ShieldFilterPreset.BALANCED,
            lists = defaultCatalog(),
            totalActiveFilters = strictAdHosts.size
        )
    )
    val state: StateFlow<ShieldEngineState> = _state.asStateFlow()

    // 64-bit FNV-1a hash for ultra-compact zero-String-allocation domain storage (~8 bytes per domain!)
    private fun hashDomain64(domain: String): Long {
        var h = -3750763034362895579L // 0xcbf29ce484222325
        for (i in 0 until domain.length) {
            h = h xor domain[i].code.toLong()
            h *= 1099511628211L // 0x100000001b3
        }
        return h
    }

    private fun buildSortedHashes(domains: Collection<String>): LongArray {
        val arr = LongArray(domains.size)
        var i = 0
        for (d in domains) {
            arr[i++] = hashDomain64(d)
        }
        Arrays.sort(arr)
        return arr
    }

    // O(log N) binary search across host + every parent domain suffix (e.g. a.b.swettry.com -> b.swettry.com -> swettry.com)
    private fun matchesHashArray(host: String?, sortedHashes: LongArray): Boolean {
        if (host.isNullOrBlank() || sortedHashes.isEmpty()) return false
        val clean = host.lowercase(Locale.US).removePrefix("www.")
        if (Arrays.binarySearch(sortedHashes, hashDomain64(clean)) >= 0) return true
        var idx = clean.indexOf('.')
        while (idx != -1) {
            val parent = clean.substring(idx + 1)
            if (parent.contains('.') && Arrays.binarySearch(sortedHashes, hashDomain64(parent)) >= 0) {
                return true
            }
            idx = clean.indexOf('.', idx + 1)
        }
        return false
    }

    private fun matchesSet(host: String?, domainSet: Set<String>): Boolean {
        if (host.isNullOrBlank()) return false
        val clean = host.lowercase(Locale.US).removePrefix("www.")
        if (domainSet.contains(clean)) return true
        var idx = clean.indexOf('.')
        while (idx != -1) {
            if (domainSet.contains(clean.substring(idx + 1))) return true
            idx = clean.indexOf('.', idx + 1)
        }
        return false
    }

    private fun shieldDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, SHIELD_DIR_NAME)
        if (!dir.exists()) runCatching { dir.mkdirs() }
        return dir
    }

    private fun rawListFile(context: Context, listId: String): File {
        val safe = listId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(shieldDir(context), "list_$safe.txt")
    }

    // Initialize local compiled binary index immediately on boot, then run one-time/scheduled background download if needed
    suspend fun syncEasyListLight(context: Context) {
        syncWithCadence(context = context, maxAgeMs = CACHE_TTL_MS, forceRedownload = false)
    }

    // Fast disk-only initialization (~50ms) with zero network traffic so callers like applyPreset never fetch stale lists
    private suspend fun ensureInitializedFromDisk(appCtx: Context) {
        syncMutex.withLock {
            if (!initialized) {
                // Clean up legacy v2/v3/v4 flat text caches automatically
                runCatching { File(appCtx.filesDir, OLD_CACHE_FILE_V2).delete() }
                runCatching { File(appCtx.filesDir, OLD_CACHE_FILE_V3).delete() }
                runCatching { File(appCtx.filesDir, OLD_CACHE_FILE_V4).delete() }
                runCatching { File(appCtx.filesDir, OLD_UNBREAK_V4).delete() }

                val loadedConfig = loadConfig(appCtx)
                _state.value = loadedConfig

                // Fast binary boot (~50ms) from previously compiled 64-bit hash cache
                val binLoaded = loadCompiledBinaryIndex(appCtx)
                if (binLoaded != null) {
                    activeIndex = binLoaded
                    _state.value = _state.value.copy(totalActiveFilters = binLoaded.totalRuleCount)
                }
                initialized = true
            }
        }
    }

    // Boot from disk and refresh enabled lists only if missing or older than the requested cadence TTL
    suspend fun syncWithCadence(
        context: Context,
        maxAgeMs: Long = CACHE_TTL_MS,
        forceRedownload: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        ensureInitializedFromDisk(appCtx)

        // Check if any enabled list is missing on disk or older than configured cadence -> background download
        val snap = _state.value
        val now = System.currentTimeMillis()
        val effectiveTtlMs = maxAgeMs.coerceAtLeast(1L * 60L * 60L * 1000L)
        val needsDownload = forceRedownload || snap.lists.any { list ->
            list.enabled && (!rawListFile(appCtx, list.id).exists() || (now - list.lastUpdatedMs) > effectiveTtlMs)
        }
        if (needsDownload) {
            refreshEnabledLists(
                context = appCtx,
                forceRedownload = forceRedownload,
                maxAgeMs = effectiveTtlMs
            )
        } else if (activeIndex.totalRuleCount <= strictAdHosts.size) {
            recompileFromLocalFiles(appCtx)
        }
    }

    // Switch between Balanced and Maximum presets, persist config, download missing lists & recompile index
    suspend fun applyPreset(context: Context, preset: ShieldFilterPreset) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        // Load persisted state from disk without triggering an unnecessary network download for the old preset
        ensureInitializedFromDisk(appCtx)
        syncMutex.withLock {
            val current = _state.value
            val updatedLists = current.lists.map { item ->
                if (!item.isBuiltIn) {
                    item
                } else {
                    val enable = when (preset) {
                        ShieldFilterPreset.BALANCED -> item.inBalanced
                        ShieldFilterPreset.MAXIMUM -> item.inMaximum
                        ShieldFilterPreset.CUSTOM -> item.enabled
                    }
                    item.copy(enabled = enable)
                }
            }
            val next = current.copy(preset = preset, lists = updatedLists)
            _state.value = next
            saveConfig(appCtx, next)
        }
        refreshEnabledLists(appCtx, forceRedownload = false)
    }

    // Toggle a single filter list ON/OFF inside the Settings glass popup and recompile cleanly
    suspend fun toggleListEnabled(context: Context, listId: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        var needsFetch = false
        syncMutex.withLock {
            val current = _state.value
            val updated = current.lists.map { item ->
                if (item.id == listId) {
                    if (enabled && !rawListFile(appCtx, item.id).exists()) needsFetch = true
                    item.copy(enabled = enabled)
                } else {
                    item
                }
            }
            val next = current.copy(preset = inferPreset(updated), lists = updated)
            _state.value = next
            saveConfig(appCtx, next)
        }
        if (needsFetch) {
            refreshEnabledLists(appCtx, forceRedownload = false)
        } else {
            recompileFromLocalFiles(appCtx)
        }
    }

    // Add a user-supplied open-source filter/hosts URL (e.g., GitHub raw or AdGuard registry URL)
    suspend fun addCustomFilterList(context: Context, name: String, url: String): Boolean = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext false
        }
        val appCtx = context.applicationContext
        val cleanName = name.trim().ifBlank {
            runCatching { URL(cleanUrl).host.orEmpty() }.getOrDefault("Custom List").ifBlank { "Custom Filter List" }
        }
        syncMutex.withLock {
            val current = _state.value
            if (current.lists.any { it.url.equals(cleanUrl, ignoreCase = true) }) {
                return@withContext false
            }
            val newItem = ShieldFilterListItem(
                id = "custom_${System.currentTimeMillis()}",
                name = cleanName,
                category = "Custom",
                url = cleanUrl,
                enabled = true,
                isBuiltIn = false,
                inBalanced = false,
                inMaximum = true
            )
            val next = current.copy(
                preset = ShieldFilterPreset.CUSTOM,
                lists = listOf(newItem) + current.lists
            )
            _state.value = next
            saveConfig(appCtx, next)
        }
        refreshEnabledLists(appCtx, forceRedownload = false)
        true
    }

    // Remove a custom filter list and delete its cached file
    suspend fun removeCustomFilterList(context: Context, listId: String) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        syncMutex.withLock {
            val current = _state.value
            val target = current.lists.find { it.id == listId && !it.isBuiltIn } ?: return@withContext
            runCatching { rawListFile(appCtx, target.id).delete() }
            val updated = current.lists.filterNot { it.id == listId }
            val next = current.copy(preset = inferPreset(updated), lists = updated)
            _state.value = next
            saveConfig(appCtx, next)
        }
        recompileFromLocalFiles(appCtx)
    }

    // Add a manual block/allow rule (e.g. "swettry.com", "||ads.site.com^", or "@@||safe.com^")
    suspend fun addManualRule(context: Context, rawRule: String): Boolean = withContext(Dispatchers.IO) {
        val trimmed = rawRule.trim()
        if (trimmed.length < 3 || trimmed.startsWith("!") || trimmed.startsWith("#")) return@withContext false
        val appCtx = context.applicationContext
        syncMutex.withLock {
            val current = _state.value
            if (current.manualRules.any { it.equals(trimmed, ignoreCase = true) }) return@withContext false
            val next = current.copy(manualRules = (listOf(trimmed) + current.manualRules).take(200))
            _state.value = next
            saveConfig(appCtx, next)
        }
        recompileFromLocalFiles(appCtx)
        true
    }

    // Remove a manual rule and immediately recompile the active hash index
    suspend fun removeManualRule(context: Context, rule: String) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        syncMutex.withLock {
            val current = _state.value
            val next = current.copy(manualRules = current.manualRules.filterNot { it == rule })
            _state.value = next
            saveConfig(appCtx, next)
        }
        recompileFromLocalFiles(appCtx)
    }

    // Download missing or stale enabled open-source filter lists concurrently (max 3 sockets), then compile compact binary hash index
    suspend fun refreshEnabledLists(
        context: Context,
        forceRedownload: Boolean = true,
        maxAgeMs: Long = CACHE_TTL_MS
    ) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val effectiveMaxAge = maxAgeMs.coerceAtLeast(1L * 60L * 60L * 1000L)
        syncMutex.withLock {
            val current = _state.value
            val nowCheck = System.currentTimeMillis()
            val targets = current.lists.filter { item ->
                item.enabled && (forceRedownload || !rawListFile(appCtx, item.id).exists() ||
                    (nowCheck - item.lastUpdatedMs) > effectiveMaxAge)
            }
            _state.value = current.copy(
                isUpdating = true,
                updateStatus = if (targets.isEmpty()) "Compiling active filters..." else "Downloading 0/${targets.size} lists..."
            )

            val updatedById = current.lists.associateBy { it.id }.toMutableMap()
            val completedCount = AtomicInteger(0)
            val downloadGate = Semaphore(permits = 3)
            val downloadedItems = coroutineScope {
                targets.map { item ->
                    async(Dispatchers.IO) {
                        downloadGate.withPermit {
                            val dl = downloadSingleList(appCtx, item)
                            val done = completedCount.incrementAndGet()
                            _state.value = _state.value.copy(
                                updateStatus = "Downloaded ${item.name} ($done/${targets.size})..."
                            )
                            dl
                        }
                    }
                }.awaitAll()
            }
            downloadedItems.forEach { dl -> updatedById[dl.id] = dl }

            val mergedLists = current.lists.map { updatedById[it.id] ?: it }
            _state.value = _state.value.copy(
                lists = mergedLists,
                updateStatus = "Compiling binary filter index..."
            )

            val compiled = compileAndPersistIndex(appCtx, mergedLists, current.manualRules)
            val updatedListsWithCounts = mergedLists.map { item ->
                val f = rawListFile(appCtx, item.id)
                if (f.exists()) item.copy(sizeBytes = f.length()) else item
            }
            val now = System.currentTimeMillis()
            val finalState = _state.value.copy(
                lists = updatedListsWithCounts,
                totalActiveFilters = compiled.totalRuleCount,
                isUpdating = false,
                updateStatus = "",
                lastUpdatedMs = now
            )
            activeIndex = compiled
            _state.value = finalState
            saveConfig(appCtx, finalState)
        }
    }

    // Recompile locally cached enabled lists without hitting the network (instant toggle feedback)
    private suspend fun recompileFromLocalFiles(appCtx: Context) {
        syncMutex.withLock {
            val current = _state.value
            _state.value = current.copy(isUpdating = true, updateStatus = "Applying filter rules...")
            val compiled = compileAndPersistIndex(appCtx, current.lists, current.manualRules)
            activeIndex = compiled
            val next = _state.value.copy(
                totalActiveFilters = compiled.totalRuleCount,
                isUpdating = false,
                updateStatus = ""
            )
            _state.value = next
            saveConfig(appCtx, next)
        }
    }

    // Stream-download a single remote filter list safely to temp file then atomically rename
    private fun downloadSingleList(appCtx: Context, item: ShieldFilterListItem): ShieldFilterListItem {
        val destFile = rawListFile(appCtx, item.id)
        val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
        return runCatching {
            val conn = NexusHttpUtils.openRedirectSafeConnection(
                initialUrl = item.url,
                headers = mapOf(
                    "User-Agent" to ShreeSurfCoreEngine.cachedHttpUserAgent(),
                    "Accept" to "text/plain,*/*"
                ),
                connectTimeoutMs = 9_000,
                readTimeoutMs = 20_000
            )
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    return item.copy(lastError = "HTTP $code")
                }
                var lineCount = 0
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    tmpFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            val t = line.trim()
                            if (t.isEmpty() || t.startsWith("!") || t.startsWith("# ") || t.startsWith("[Adblock")) {
                                continue
                            }
                            writer.write(t)
                            writer.newLine()
                            lineCount++
                        }
                    }
                }
                if (tmpFile.exists() && tmpFile.length() > 0L) {
                    if (destFile.exists()) destFile.delete()
                    tmpFile.renameTo(destFile)
                }
                item.copy(
                    filterCount = lineCount,
                    sizeBytes = destFile.length(),
                    lastUpdatedMs = System.currentTimeMillis(),
                    lastError = ""
                )
            } finally {
                conn.disconnect()
                if (tmpFile.exists()) runCatching { tmpFile.delete() }
            }
        }.getOrElse { err ->
            runCatching { tmpFile.delete() }
            item.copy(lastError = err.message?.take(48) ?: "Download failed")
        }
    }

    // Primitive open-addressing 64-bit hash set to compile hundreds of thousands of domains without boxed Long objects
    private class LongOpenHashSet(expectedElements: Int) {
        private var table: LongArray
        private var used: BooleanArray
        private var mask: Int
        private var resizeThreshold: Int
        var size: Int = 0
            private set

        init {
            var cap = 16
            val needed = ((expectedElements.coerceAtLeast(8) * 10L) / 7L).toInt()
            while (cap < needed && cap < (1 shl 24)) cap = cap shl 1
            table = LongArray(cap)
            used = BooleanArray(cap)
            mask = cap - 1
            resizeThreshold = (cap * 7) / 10
        }

        fun isNotEmpty(): Boolean = size > 0

        fun add(key: Long): Boolean {
            if (size >= resizeThreshold) rehash()
            var idx = mix64(key) and mask
            while (used[idx]) {
                if (table[idx] == key) return false
                idx = (idx + 1) and mask
            }
            used[idx] = true
            table[idx] = key
            size++
            return true
        }

        fun remove(key: Long): Boolean {
            var idx = mix64(key) and mask
            while (used[idx]) {
                if (table[idx] == key) {
                    shiftDelete(idx)
                    size--
                    return true
                }
                idx = (idx + 1) and mask
            }
            return false
        }

        fun removeAll(other: LongOpenHashSet) {
            if (other.size == 0 || size == 0) return
            for (i in other.table.indices) {
                if (other.used[i]) remove(other.table[i])
            }
        }

        fun toSortedLongArray(): LongArray {
            val out = LongArray(size)
            var outIdx = 0
            for (i in table.indices) {
                if (used[i]) out[outIdx++] = table[i]
            }
            Arrays.sort(out)
            return out
        }

        private fun shiftDelete(startIdx: Int) {
            var gap = startIdx
            var curr = (gap + 1) and mask
            while (used[curr]) {
                val home = mix64(table[curr]) and mask
                val shouldShift = if (curr > gap) (home <= gap || home > curr) else (home <= gap && home > curr)
                if (shouldShift) {
                    table[gap] = table[curr]
                    used[gap] = true
                    gap = curr
                }
                curr = (curr + 1) and mask
            }
            used[gap] = false
            table[gap] = 0L
        }

        private fun rehash() {
            val oldTable = table
            val oldUsed = used
            val newCap = oldTable.size shl 1
            table = LongArray(newCap)
            used = BooleanArray(newCap)
            mask = newCap - 1
            resizeThreshold = (newCap * 7) / 10
            size = 0
            for (i in oldTable.indices) {
                if (oldUsed[i]) add(oldTable[i])
            }
        }

        private fun mix64(v: Long): Int {
            var z = v xor (v ushr 33)
            z *= -0xae502812aa7333L
            z = z xor (z ushr 33)
            return z.toInt()
        }
    }

    // Streaming multi-format parser compiling Hosts + ABP + uBlock + Cosmetic rules into compact 64-bit hash arrays
    private fun compileAndPersistIndex(
        appCtx: Context,
        lists: List<ShieldFilterListItem>,
        manualRules: List<String>
    ): CompiledShieldIndex {
        val uniqueCap = maxUniqueDomains
        val popupCap = maxPopupDomains
        val unbreakCap = maxUnbreakDomains
        val urlCap = maxDynamicUrlPatterns
        val cosmeticCap = maxCosmeticHosts

        val isUltraLean = uniqueCap <= 200_000
        val blockedSet = LongOpenHashSet(if (isUltraLean) 16_384 else 65_536)
        val popupSet = LongOpenHashSet(if (isUltraLean) 2_048 else 8_192)
        val unbreakSet = LongOpenHashSet(if (isUltraLean) 512 else 2_048)
        val urlPatterns = LinkedHashSet<String>(urlCap)
        val cosmeticByHost = LinkedHashMap<String, MutableList<String>>(if (isUltraLean) 64 else 256)

        // Seed built-in strict ad hosts first
        strictAdHosts.forEach { d ->
            if (!matchesSet(d, protectedCoreHosts)) {
                blockedSet.add(hashDomain64(d))
            }
        }

        fun ingestLine(rawLine: String, forceUnbreakList: Boolean) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return

            // 1. Cosmetic CSS filter rules: example.com##.ad-banner (skip procedural :has/:has-text/scriptlets ##+js)
            val cosmeticIdx = line.indexOf("##")
            if (cosmeticIdx > 0 && !line.startsWith("#@") && !line.contains("#?#") && !line.contains("##+js")) {
                val domainsPart = line.substring(0, cosmeticIdx)
                val selector = line.substring(cosmeticIdx + 2).trim()
                if (selector.length in 3..120 &&
                    !selector.contains(":has(") &&
                    !selector.contains(":has-text") &&
                    !selector.contains(":-abp-") &&
                    !selector.contains("{") &&
                    !selector.contains("}")
                ) {
                    domainsPart.split(',').forEach { rawHost ->
                        val h = rawHost.trim().lowercase(Locale.US).removePrefix("www.")
                        if (h.isNotBlank() && !h.startsWith("~") && h.contains('.') &&
                            !matchesSet(h, protectedCoreHosts)
                        ) {
                            val bucket = cosmeticByHost[h]
                            if (bucket != null) {
                                if (bucket.size < MAX_SELECTORS_PER_HOST && selector !in bucket) {
                                    bucket.add(selector)
                                }
                            } else if (cosmeticByHost.size < cosmeticCap) {
                                cosmeticByHost[h] = mutableListOf(selector)
                            }
                        }
                    }
                }
                return
            }
            if (line.startsWith("##") || line.startsWith("#")) return

            // 2. Allowlist / Unbreak exception rules: @@||domain.com^
            if (line.startsWith("@@||") || forceUnbreakList) {
                val stripped = line.removePrefix("@@").removePrefix("||")
                val domain = extractPureDomain(stripped.substringBefore('^').substringBefore('$').substringBefore('/'))
                if (domain != null && unbreakSet.size < unbreakCap) {
                    unbreakSet.add(hashDomain64(domain))
                }
                return
            }

            // 3. ABP / uBlock network rule: ||domain.com^ or ||domain.com^$popup,third-party,document
            if (line.startsWith("||")) {
                val body = line.substring(2)
                val optIdx = body.indexOf('$')
                val patternPart = if (optIdx >= 0) body.substring(0, optIdx) else body
                val optionsPart = if (optIdx >= 0) body.substring(optIdx + 1).lowercase(Locale.US) else ""

                // Skip domain-scoped conditional rules ($domain=foo.com) to avoid blocking shared CDNs globally
                if (optionsPart.contains("domain=") || optionsPart.contains("badfilter") || optionsPart.contains("csp=")) {
                    return
                }
                val isPopupOrDoc = optionsPart.contains("popup") || optionsPart.contains("document") || optionsPart.contains("popunder")

                val slashIdx = patternPart.indexOf('/')
                if (slashIdx < 0) {
                    val domain = extractPureDomain(patternPart.removeSuffix("^"))
                    if (domain != null && !matchesSet(domain, protectedCoreHosts)) {
                        val h = hashDomain64(domain)
                        if (isPopupOrDoc && popupSet.size < popupCap) {
                            popupSet.add(h)
                        }
                        if (blockedSet.size < uniqueCap) {
                            blockedSet.add(h)
                        }
                    }
                } else if (urlPatterns.size < urlCap && !patternPart.contains('*')) {
                    val cleanPattern = patternPart.replace("^", "/").lowercase(Locale.US)
                    if (cleanPattern.length in 10..64 && !isMediaResourceUrl(cleanPattern)) {
                        urlPatterns.add(cleanPattern)
                    }
                }
                return
            }

            // 4. Hosts file format: "0.0.0.0 ad.domain.com" or "127.0.0.1\tad.domain.com # inline comment"
            if (line.startsWith("0.0.0.0 ") || line.startsWith("0.0.0.0\t") ||
                line.startsWith("127.0.0.1 ") || line.startsWith("127.0.0.1\t")
            ) {
                // Strip inline comment first, then parse second whitespace-delimited token cleanly
                val body = line.substringBefore('#').trim()
                val firstWs = body.indexOfFirst { it == ' ' || it == '\t' }
                val token = if (firstWs > 0) {
                    body.substring(firstWs + 1).trimStart(' ', '\t').substringBefore(' ').substringBefore('\t')
                } else ""
                val domain = extractPureDomain(token)
                if (domain != null && !matchesSet(domain, protectedCoreHosts) && blockedSet.size < uniqueCap) {
                    blockedSet.add(hashDomain64(domain))
                }
                return
            }

            // 5. Plain domain line (used by OISD/HaGeZi/manual entries)
            val plainDomain = extractPureDomain(line.substringBefore('#').trim())
            if (plainDomain != null && !matchesSet(plainDomain, protectedCoreHosts) && blockedSet.size < uniqueCap) {
                blockedSet.add(hashDomain64(plainDomain))
            }
        }

        // Parse enabled lists streaming line-by-line (zero giant String heap spikes)
        for (item in lists) {
            if (!item.enabled) continue
            val file = rawListFile(appCtx, item.id)
            if (!file.exists()) continue
            runCatching {
                file.bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        ingestLine(line, forceUnbreakList = item.isUnbreakList)
                    }
                }
            }
        }

        // Apply user's manual rules last so manual @@|| exceptions override remote lists cleanly
        for (rule in manualRules) {
            ingestLine(rule, forceUnbreakList = false)
        }

        // Remove allowlisted/unbreak hashes from blocked sets
        if (unbreakSet.isNotEmpty()) {
            blockedSet.removeAll(unbreakSet)
            popupSet.removeAll(unbreakSet)
        }

        val blockedArr = blockedSet.toSortedLongArray()
        val popupArr = popupSet.toSortedLongArray()
        val unbreakArr = unbreakSet.toSortedLongArray()

        val joinedCosmetics = HashMap<String, String>(cosmeticByHost.size)
        cosmeticByHost.forEach { (host, sels) ->
            if (sels.isNotEmpty()) joinedCosmetics[host] = sels.joinToString(",")
        }

        val totalCount = blockedArr.size + popupArr.size + unbreakArr.size + urlPatterns.size + joinedCosmetics.size
        val compiled = CompiledShieldIndex(
            blockedDomainHashes = blockedArr,
            popupDomainHashes = popupArr,
            unbreakDomainHashes = unbreakArr,
            dynamicUrlPatterns = urlPatterns.toList(),
            hostCosmeticRules = joinedCosmetics,
            totalRuleCount = totalCount
        )
        saveCompiledBinaryIndex(appCtx, compiled)
        return compiled
    }

    private fun extractPureDomain(raw: String): String? {
        val clean = raw.trim().lowercase(Locale.US).removePrefix("www.")
        if (clean.length !in 4..100) return null
        if (!clean.contains('.') || clean.startsWith('.') || clean.endsWith('.')) return null
        for (i in 0 until clean.length) {
            val c = clean[i]
            val valid = (c in 'a'..'z') || (c in '0'..'9') || c == '.' || c == '-'
            if (!valid) return null
        }
        if (clean == "localhost" || clean.endsWith(".local") || clean.endsWith(".localhost")) return null
        return clean
    }

    private fun saveCompiledBinaryIndex(appCtx: Context, index: CompiledShieldIndex) {
        val binFile = File(shieldDir(appCtx), COMPILED_BIN_NAME)
        val tmpFile = File(shieldDir(appCtx), "$COMPILED_BIN_NAME.tmp")
        runCatching {
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmpFile), 32_768)).use { out ->
                out.writeInt(BIN_MAGIC)
                out.writeInt(index.totalRuleCount)
                out.writeInt(index.blockedDomainHashes.size)
                for (h in index.blockedDomainHashes) out.writeLong(h)
                out.writeInt(index.popupDomainHashes.size)
                for (h in index.popupDomainHashes) out.writeLong(h)
                out.writeInt(index.unbreakDomainHashes.size)
                for (h in index.unbreakDomainHashes) out.writeLong(h)
                out.writeInt(index.dynamicUrlPatterns.size)
                for (p in index.dynamicUrlPatterns) out.writeUTF(p)
                out.writeInt(index.hostCosmeticRules.size)
                for ((host, sel) in index.hostCosmeticRules) {
                    out.writeUTF(host)
                    out.writeUTF(sel)
                }
            }
            if (binFile.exists()) binFile.delete()
            tmpFile.renameTo(binFile)
        }.onFailure {
            runCatching { tmpFile.delete() }
        }
    }

    private fun loadCompiledBinaryIndex(appCtx: Context): CompiledShieldIndex? {
        val binFile = File(shieldDir(appCtx), COMPILED_BIN_NAME)
        if (!binFile.exists() || binFile.length() < 16L) return null
        return runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(binFile), 32_768)).use { inp ->
                if (inp.readInt() != BIN_MAGIC) return null
                val totalCount = inp.readInt()
                val bLen = inp.readInt().coerceIn(0, maxUniqueDomains + strictAdHosts.size)
                val bArr = LongArray(bLen) { inp.readLong() }
                val pLen = inp.readInt().coerceIn(0, maxPopupDomains)
                val pArr = LongArray(pLen) { inp.readLong() }
                val uLen = inp.readInt().coerceIn(0, maxUnbreakDomains)
                val uArr = LongArray(uLen) { inp.readLong() }
                val patLen = inp.readInt().coerceIn(0, maxDynamicUrlPatterns)
                val patterns = ArrayList<String>(patLen)
                repeat(patLen) { patterns.add(inp.readUTF()) }
                val cosLen = inp.readInt().coerceIn(0, maxCosmeticHosts)
                val cosmetics = HashMap<String, String>(cosLen)
                repeat(cosLen) {
                    val h = inp.readUTF()
                    val s = inp.readUTF()
                    cosmetics[h] = s
                }
                CompiledShieldIndex(bArr, pArr, uArr, patterns, cosmetics, totalCount)
            }
        }.getOrNull()
    }

    private fun loadConfig(appCtx: Context): ShieldEngineState {
        val cfgFile = File(shieldDir(appCtx), CONFIG_FILE_NAME)
        val defaults = defaultCatalog()
        if (!cfgFile.exists()) {
            return ShieldEngineState(preset = ShieldFilterPreset.BALANCED, lists = defaults, totalActiveFilters = strictAdHosts.size)
        }
        return runCatching {
            val root = JSONObject(cfgFile.readText(Charsets.UTF_8))
            val preset = ShieldFilterPreset.fromId(root.optString("preset"))
            val lastUpdated = root.optLong("lastUpdatedMs", 0L)
            val savedArr = root.optJSONArray("lists")
            val savedById = HashMap<String, JSONObject>()
            val customItems = mutableListOf<ShieldFilterListItem>()
            if (savedArr != null) {
                for (i in 0 until savedArr.length()) {
                    val o = savedArr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isBlank()) continue
                    if (o.optBoolean("isBuiltIn", true)) {
                        savedById[id] = o
                    } else {
                        customItems.add(
                            ShieldFilterListItem(
                                id = id,
                                name = o.optString("name", "Custom List"),
                                category = o.optString("category", "Custom"),
                                url = o.optString("url"),
                                enabled = o.optBoolean("enabled", true),
                                isBuiltIn = false,
                                filterCount = o.optInt("filterCount", 0),
                                sizeBytes = o.optLong("sizeBytes", 0L),
                                lastUpdatedMs = o.optLong("lastUpdatedMs", 0L)
                            )
                        )
                    }
                }
            }
            val mergedDefaults = defaults.map { def ->
                val s = savedById[def.id]
                if (s != null) {
                    def.copy(
                        enabled = s.optBoolean("enabled", def.enabled),
                        filterCount = s.optInt("filterCount", 0),
                        sizeBytes = s.optLong("sizeBytes", 0L),
                        lastUpdatedMs = s.optLong("lastUpdatedMs", 0L)
                    )
                } else {
                    def
                }
            }
            val manual = mutableListOf<String>()
            val mArr = root.optJSONArray("manualRules")
            if (mArr != null) {
                for (i in 0 until mArr.length()) {
                    val r = mArr.optString(i).trim()
                    if (r.isNotBlank()) manual.add(r)
                }
            }
            ShieldEngineState(
                preset = preset,
                lists = customItems + mergedDefaults,
                manualRules = manual,
                totalActiveFilters = activeIndex.totalRuleCount,
                lastUpdatedMs = lastUpdated
            )
        }.getOrElse {
            ShieldEngineState(preset = ShieldFilterPreset.BALANCED, lists = defaults, totalActiveFilters = strictAdHosts.size)
        }
    }

    private fun saveConfig(appCtx: Context, state: ShieldEngineState) {
        val cfgFile = File(shieldDir(appCtx), CONFIG_FILE_NAME)
        runCatching {
            val root = JSONObject().apply {
                put("preset", state.preset.id)
                put("lastUpdatedMs", state.lastUpdatedMs)
                put("lists", JSONArray().apply {
                    state.lists.forEach { item ->
                        put(JSONObject().apply {
                            put("id", item.id)
                            put("name", item.name)
                            put("category", item.category)
                            put("url", item.url)
                            put("enabled", item.enabled)
                            put("isBuiltIn", item.isBuiltIn)
                            put("filterCount", item.filterCount)
                            put("sizeBytes", item.sizeBytes)
                            put("lastUpdatedMs", item.lastUpdatedMs)
                        })
                    }
                })
                put("manualRules", JSONArray().apply {
                    state.manualRules.forEach { put(it) }
                })
            }
            cfgFile.writeText(root.toString(), Charsets.UTF_8)
        }
    }

    private fun inferPreset(lists: List<ShieldFilterListItem>): ShieldFilterPreset {
        val builtIns = lists.filter { it.isBuiltIn }
        val hasEnabledCustom = lists.any { !it.isBuiltIn && it.enabled }
        if (hasEnabledCustom) return ShieldFilterPreset.CUSTOM
        if (builtIns.all { it.enabled == it.inBalanced }) return ShieldFilterPreset.BALANCED
        if (builtIns.all { it.enabled == it.inMaximum }) return ShieldFilterPreset.MAXIMUM
        return ShieldFilterPreset.CUSTOM
    }

    // Extract registrable eTLD+1 root while respecting multi-part TLDs like .co.in and .co.uk
    private fun extractSiteRoot(host: String): String {
        val parts = host.split(".").filter { it.isNotBlank() }
        if (parts.size <= 2) return host
        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in multiPartSuffixes) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    // Check if two hosts share the same registrable site (first-party check)
    fun isSameSite(hostA: String?, hostB: String?): Boolean {
        if (hostA.isNullOrBlank() || hostB.isNullOrBlank()) return false
        val a = hostA.lowercase(Locale.US).removePrefix("www.")
        val b = hostB.lowercase(Locale.US).removePrefix("www.")
        if (a == b) return true
        val rootA = extractSiteRoot(a)
        val rootB = extractSiteRoot(b)
        return rootA.isNotBlank() && rootA == rootB
    }

    // Check if host is a protected core web/CDN/search/auth site that must never be blocked
    fun isProtectedCoreHost(host: String?): Boolean = matchesSet(host, protectedCoreHosts)

    // Check if the current page is a search engine / portal where external outbound clicks are expected
    fun isTrustedNavigationOrigin(pageHost: String?): Boolean = matchesSet(pageHost, searchAndPortalRoots)

    // Strict check against built-in ad hosts PLUS all downloaded AdGuard/OISD/HaGeZi/uBlock/EasyList filter hashes
    fun isStrictAdHost(host: String?): Boolean {
        if (host.isNullOrBlank() || isProtectedCoreHost(host)) return false
        val idx = activeIndex
        if (matchesHashArray(host, idx.unbreakDomainHashes)) return false
        return matchesSet(host, strictAdHosts) ||
            matchesHashArray(host, idx.popupDomainHashes) ||
            matchesHashArray(host, idx.blockedDomainHashes)
    }

    // Check if a navigation URL is an ad / popunder redirect (uses full compiled filter lists + URL heuristics!)
    fun isSuspiciousRedirectUrl(url: String?, destHost: String?): Boolean {
        if (isProtectedCoreHost(destHost)) return false
        if (isStrictAdHost(destHost)) return true
        val lower = url.orEmpty().lowercase(Locale.US)
        if (lower.contains("/popunder") ||
            lower.contains("/click.php") ||
            lower.contains("/out.php") ||
            lower.contains("/redirect.php") ||
            lower.contains("/oversea/activity/") ||
            lower.contains("zoneid=") ||
            lower.contains("clickid=") ||
            lower.contains("aff_id=")
        ) {
            return true
        }
        val patterns = activeIndex.dynamicUrlPatterns
        for (i in patterns.indices) {
            if (lower.contains(patterns[i])) return true
        }
        return false
    }

    // Check if a third-party sub-resource request should be blocked BEFORE network load
    fun isBlockedSubresource(
        requestHost: String?,
        requestUrl: String?,
        pageHost: String?,
        aggressive: Boolean
    ): Boolean {
        if (requestHost.isNullOrBlank()) return false
        val idx = activeIndex
        // Never block core web infrastructure/CDNs, compatibility allowlist hosts, or playable media files
        if (isProtectedCoreHost(requestHost) || matchesHashArray(requestHost, idx.unbreakDomainHashes)) return false
        if (isMediaResourceUrl(requestUrl)) return false

        val sameSite = isSameSite(requestHost, pageHost)
        val lowerUrl = requestUrl.orEmpty().lowercase(Locale.US)

        if (!sameSite && matchesHashArray(requestHost, idx.blockedDomainHashes)) return true
        if (!sameSite && standardAdUrlPatterns.any { lowerUrl.contains(it) }) return true
        if (!sameSite) {
            val patterns = idx.dynamicUrlPatterns
            for (i in patterns.indices) {
                if (lowerUrl.contains(patterns[i])) return true
            }
        }

        if (aggressive) {
            if (!sameSite && aggressiveAdUrlPatterns.any { lowerUrl.contains(it) }) return true
            if (sameSite && (lowerUrl.contains("popunder") || lowerUrl.contains("/vast.xml") || lowerUrl.contains("/pu.js"))) {
                return true
            }
        }
        return false
    }

    // Lookup site-specific cosmetic CSS rules parsed from EasyList/uBlock for the current host
    fun getCosmeticSelectorsForHost(host: String?): String {
        if (host.isNullOrBlank() || isProtectedCoreHost(host)) return ""
        val clean = host.lowercase(Locale.US).removePrefix("www.")
        val map = activeIndex.hostCosmeticRules
        return map[clean] ?: map[extractSiteRoot(clean)].orEmpty()
    }

    // Detect if a URL is a video/stream asset that must NEVER be blocked by ad filters
    fun isMediaResourceUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val path = url.lowercase(Locale.US).substringBefore("?").substringBefore("#")
        return path.endsWith(".m3u8") ||
            path.endsWith(".mpd") ||
            path.endsWith(".mp4") ||
            path.endsWith(".mkv") ||
            path.endsWith(".webm") ||
            path.endsWith(".mov") ||
            path.endsWith(".avi") ||
            path.endsWith(".ts") ||
            path.endsWith(".m4s") ||
            path.endsWith(".vtt") ||
            path.endsWith(".srt") ||
            url.lowercase(Locale.US).contains("videoplayback")
    }

    fun isBlockedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = runCatching { URL(url).host }.getOrNull()
        return isStrictAdHost(host)
    }

    private val corsNoopHeaders = mapOf(
        "Access-Control-Allow-Origin" to "*",
        "Cache-Control" to "no-store"
    )

    // CORS-safe typed noop stubs (prevents "Disable Adblock" & CORS crashes on blocked scripts/CSS/pixels)
    fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "UTF-8", 200, "OK", corsNoopHeaders, ByteArrayInputStream(ByteArray(0)))

    private val noopJsBytes = "/* ShreeShield noop */(function(){})();".toByteArray(Charsets.UTF_8)
    private val noopCssBytes = "/* ShreeShield noop */".toByteArray(Charsets.UTF_8)
    // 1x1 transparent GIF (43 bytes)
    private val transparentGifBytes = byteArrayOf(
        0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00, 0x80.toByte(), 0x00, 0x00,
        0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x21, 0xF9.toByte(), 0x04,
        0x01, 0x00, 0x00, 0x00, 0x00, 0x2C, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00,
        0x00, 0x02, 0x01, 0x44, 0x00, 0x3B
    )

    fun blockedResponseForUrl(requestUrl: String?): WebResourceResponse {
        val path = requestUrl.orEmpty().lowercase(Locale.US).substringBefore("?").substringBefore("#")
        return when {
            path.endsWith(".js") || path.endsWith(".mjs") ->
                WebResourceResponse("application/javascript", "UTF-8", 200, "OK", corsNoopHeaders, ByteArrayInputStream(noopJsBytes))
            path.endsWith(".css") ->
                WebResourceResponse("text/css", "UTF-8", 200, "OK", corsNoopHeaders, ByteArrayInputStream(noopCssBytes))
            path.endsWith(".gif") || path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".webp") ->
                WebResourceResponse("image/gif", null, 200, "OK", corsNoopHeaders, ByteArrayInputStream(transparentGifBytes))
            else -> emptyResponse()
        }
    }

    // SHREESHIELD PRE-LOAD SCRIPTLET (Injected at DOCUMENT_START via WebViewCompat.addDocumentStartJavaScript!)
    // Includes: Per-Site Pause check, Cosmetic CSS, Anti-Adblock Defuser, Active Popunder Guard & Invisible Click-Trap Killer.
    fun getDocumentStartShieldJs(
        blockPopups: Boolean,
        savedSelectorsByHost: Map<String, Set<String>>,
        pausedHosts: Set<String> = emptySet(),
        extraCosmeticSelectorsForHost: String = ""
    ): String {
        val hostRulesJson = JSONObject().apply {
            savedSelectorsByHost.forEach { (host, sels) ->
                if (host.isNotBlank() && sels.isNotEmpty()) {
                    put(host.lowercase(Locale.US), sels.joinToString(","))
                }
            }
        }.toString()

        val pausedJson = JSONObject().apply {
            pausedHosts.forEach { h ->
                val clean = h.lowercase(Locale.US).removePrefix("www.")
                if (clean.isNotBlank()) put(clean, true)
            }
        }.toString()

        val baseCosmeticSelectors = listOf(
            "[id*='google_ads']", "[class*='adsbygoogle']", "[class*='ad-container']",
            "[id*='banner_ad']", "[class*='ad-banner']", "[id*='ad_overlay']",
            "iframe[src*='doubleclick']", "iframe[src*='googlesyndication']",
            "iframe[src*='exoclick']", "iframe[src*='adsterra']", "iframe[src*='popads']",
            "iframe[src*='hilltopads']", "iframe[src*='clickadu']", "iframe[src*='realsrv']",
            ".ytp-ad-module", ".video-ads", ".popunder-overlay", ".ad-overlay",
            ".adsbox", "#popunder", "[data-ad-slot]", "[data-ad-client]"
        ).joinToString(",")

        val extraCosmeticCss = if (extraCosmeticSelectorsForHost.isNotBlank()) {
            "$extraCosmeticSelectorsForHost { display: none !important; visibility: hidden !important; pointer-events: none !important; }"
        } else {
            ""
        }

        return """
        (function() {
            if (window.__shreeShieldStartInstalled) return;
            window.__shreeShieldStartInstalled = true;
            var PAUSED_HOSTS = $pausedJson;
            var BLOCK_POPUPS = ${if (blockPopups) "true" else "false"};
            var curHost = (location.hostname || '').toLowerCase().replace(/^www\./, '');
            var curHref = (location.href || '').toLowerCase();
            // Never inject shield scripts into Cloudflare Turnstile/WAF challenges, CAPTCHAs, OAuth logins, or Telegram Web
            if (!curHost ||
                PAUSED_HOSTS[curHost] ||
                curHost === 'web.telegram.org' || curHost.endsWith('.telegram.org') ||
                curHost === 'challenges.cloudflare.com' || curHost.endsWith('.cloudflare.com') ||
                curHost === 'hcaptcha.com' || curHost.endsWith('.hcaptcha.com') ||
                curHost === 'recaptcha.net' || curHost.endsWith('.recaptcha.net') ||
                curHost === 'accounts.google.com' || curHost === 'login.microsoftonline.com' ||
                curHref.indexOf('/cdn-cgi/challenge-platform') !== -1 ||
                curHref.indexOf('/cdn-cgi/l/chk_') !== -1 ||
                curHref.indexOf('__cf_chl_') !== -1
            ) return;

            var HOST_RULES = $hostRulesJson;
            var BASE_CSS = ${JSONObject.quote("$baseCosmeticSelectors { display: none !important; visibility: hidden !important; pointer-events: none !important; }")};
            var LIST_COSMETIC_CSS = ${JSONObject.quote(extraCosmeticCss)};

            function isWafChallengeDocument() {
                try {
                    var t = (document.title || '').toLowerCase();
                    if (t.indexOf('just a moment') !== -1 || t.indexOf('attention required') !== -1 || t.indexOf('checking your browser') !== -1) return true;
                    if (document.getElementById('challenge-running') ||
                        document.getElementById('challenge-stage') ||
                        document.getElementById('cf-wrapper') ||
                        document.querySelector('.cf-turnstile, script[src*="cdn-cgi/challenge-platform"], form[action*="__cf_chl"]')) {
                        return true;
                    }
                } catch (e) {}
                return false;
            }

            function injectStyle(id, cssText) {
                if (!cssText) return;
                var root = document.head || document.documentElement;
                if (!root) return;
                var el = document.getElementById(id);
                if (!el) {
                    el = document.createElement('style');
                    el.id = id;
                    root.appendChild(el);
                }
                el.textContent = cssText;
            }

            var isCorePortal = /(^|\.)(google\.|youtube\.com|duckduckgo\.com|bing\.com|wikipedia\.org|github\.com|reddit\.com|vimeo\.com|twitch\.tv|imdb\.com)$/.test(curHost);

            // Neutralize stealth synthetic popunders (window.open & synthetic hidden-anchor clicks) when Popup Blocker is ON
            if (BLOCK_POPUPS && !isCorePortal) {
                try {
                    var origOpen = window.open;
                    window.open = function(u, target, features) {
                        try {
                            if (u && typeof u === 'string') {
                                var parsed = new URL(u, location.href);
                                var targetHost = (parsed.hostname || '').toLowerCase().replace(/^www\./, '');
                                var sameRoot = targetHost === curHost || targetHost.endsWith('.' + curHost) || curHost.endsWith('.' + targetHost);
                                if (!sameRoot && parsed.protocol && parsed.protocol.indexOf('http') === 0) {
                                    if (window.ShreeBridge && window.ShreeBridge.onOverlayKilled) {
                                        window.ShreeBridge.onOverlayKilled();
                                    }
                                    return null;
                                }
                            }
                        } catch (e) {}
                        return origOpen ? origOpen.apply(window, arguments) : null;
                    };
                } catch (e) {}
            }

            function isInvisibleClickTrap(el) {
                if (isCorePortal || !el || el.nodeType !== 1) return false;
                var id = el.id || '';
                if (id.indexOf('shree-picker') === 0) return false;
                var tag = el.tagName;
                if (tag === 'VIDEO' || tag === 'AUDIO' || tag === 'HTML' || tag === 'BODY' || tag === 'HEAD' || tag === 'SCRIPT' || tag === 'STYLE' || tag === 'INPUT' || tag === 'BUTTON') return false;
                try {
                    var cs = getComputedStyle(el);
                    if (cs.display === 'none' || cs.pointerEvents === 'none') return false;
                    var pos = cs.position;
                    if (pos !== 'fixed' && pos !== 'absolute') return false;
                    var z = parseInt(cs.zIndex, 10);
                    if (isNaN(z) || z < 9999) return false;
                    var rect = el.getBoundingClientRect();
                    var vw = window.innerWidth || 1;
                    var vh = window.innerHeight || 1;
                    if (rect.width < vw * 0.55 || rect.height < vh * 0.40) return false;
                    if (el.querySelector && el.querySelector('video, iframe, input, form, button, nav')) return false;
                    var opacity = parseFloat(cs.opacity || '1');
                    var bg = cs.backgroundColor || '';
                    var isTransparentBg = (bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)' || opacity <= 0.08);
                    var textLen = (el.innerText || '').trim().length;
                    var hasExternalHref = (tag === 'A' && el.href && el.hostname && el.hostname !== location.hostname);
                    return isTransparentBg && (textLen === 0 || hasExternalHref);
                } catch (e) {}
                return false;
            }

            function activateShieldSafely() {
                if (window.__shreeShieldActivated || isWafChallengeDocument()) return;
                window.__shreeShieldActivated = true;
                injectStyle('shree-easylist-css', BASE_CSS);
                if (LIST_COSMETIC_CSS) {
                    injectStyle('shree-list-cosmetic-css', LIST_COSMETIC_CSS);
                }
                var h = (location.hostname || '').toLowerCase();
                var customSel = HOST_RULES[h] || HOST_RULES[h.replace(/^www\./, '')] || '';
                if (customSel) {
                    injectStyle('shree-custom-block-css', customSel + ' { display: none !important; visibility: hidden !important; pointer-events: none !important; }');
                }
                if (!isCorePortal) {
                    try {
                        Object.defineProperty(window, 'canRunAds', { get: function() { return true; }, set: function() {}, configurable: true });
                        Object.defineProperty(window, 'isAdBlockActive', { get: function() { return false; }, set: function() {}, configurable: true });
                        Object.defineProperty(window, 'adblock', { get: function() { return false; }, set: function() {}, configurable: true });
                        Object.defineProperty(window, 'google_ad_status', { get: function() { return 1; }, set: function() {}, configurable: true });
                        if (!window.adsbygoogle) {
                            window.adsbygoogle = { loaded: true, push: function() {} };
                        }
                    } catch (e) {}
                    document.addEventListener('click', function(e) {
                        if (window.__shreePickerActive) return;
                        try {
                            var target = e.target;
                            if (isInvisibleClickTrap(target)) {
                                e.preventDefault();
                                e.stopImmediatePropagation();
                                target.style.setProperty('pointer-events', 'none', 'important');
                                target.style.setProperty('display', 'none', 'important');
                                if (window.ShreeBridge && window.ShreeBridge.onOverlayKilled) {
                                    window.ShreeBridge.onOverlayKilled();
                                }
                            }
                        } catch (err) {}
                    }, true);
                }
            }

            if (document.readyState === 'interactive' || document.readyState === 'complete') {
                activateShieldSafely();
            } else {
                document.addEventListener('DOMContentLoaded', activateShieldSafely, true);
            }
        })();
        """.trimIndent()
    }

    // Apply live custom cosmetic CSS immediately when user blocks an element or a host has list-based cosmetic rules
    fun getApplyCustomSelectorsJs(savedSelectors: Set<String>, host: String = ""): String {
        val listRules = if (host.isNotBlank()) getCosmeticSelectorsForHost(host) else ""
        val joined = listOf(savedSelectors.joinToString(","), listRules)
            .filter { it.isNotBlank() }
            .joinToString(",")
        return """
        (function() {
            var root = document.head || document.documentElement;
            if (!root) return;
            var cs = document.getElementById('shree-custom-block-css');
            if (!cs) {
                cs = document.createElement('style');
                cs.id = 'shree-custom-block-css';
                root.appendChild(cs);
            }
            cs.textContent = ${JSONObject.quote(if (joined.isBlank()) "" else "$joined { display: none !important; visibility: hidden !important; pointer-events: none !important; }")};
        })();
        """.trimIndent()
    }

    // SHREESHIELD INTERACTIVE ELEMENT PICKER PRO
    fun getInteractiveElementPickerJs(active: Boolean): String {
        if (!active) {
            return "if (window.__shreePickerStop) window.__shreePickerStop();"
        }
        return """
        (function() {
            if (window.__shreePickerStop) window.__shreePickerStop();
            window.__shreePickerActive = true;

            var shield = document.createElement('div');
            shield.id = 'shree-picker-shield';
            shield.style.cssText = 'position:fixed;inset:0;z-index:2147483645;background:rgba(4,12,18,0.10);cursor:crosshair;touch-action:none;';

            var highlight = document.createElement('div');
            highlight.id = 'shree-picker-box';
            highlight.style.cssText = 'position:fixed;z-index:2147483646;pointer-events:none;border:2.5px solid #2EE58D;background:rgba(46,229,141,0.18);box-shadow:0 0 0 1px rgba(0,0,0,0.6),0 0 18px rgba(46,229,141,0.55);border-radius:6px;display:none;transition:all 80ms ease-out;';

            var root = document.documentElement || document.body;
            root.appendChild(shield);
            root.appendChild(highlight);

            var currentEl = null;
            var historyStack = [];

            function buildSmartSelector(el) {
                if (!el || el === document.body || el === document.documentElement) return '';
                if (el.id && !/^\d/.test(el.id) && el.id.length <= 48) {
                    return '#' + CSS.escape(el.id);
                }
                var tag = el.tagName.toLowerCase();
                if (typeof el.className === 'string' && el.className.trim()) {
                    var classes = el.className.trim().split(/\s+/).filter(function(c) {
                        return c.length >= 2 && c.length <= 36 && !/^\d/.test(c);
                    }).slice(0, 2);
                    if (classes.length > 0) {
                        return tag + '.' + classes.map(function(c) { return CSS.escape(c); }).join('.');
                    }
                }
                if (el.getAttribute && el.getAttribute('src')) {
                    var src = el.getAttribute('src');
                    try {
                        var u = new URL(src, location.href);
                        if (u.hostname && u.hostname !== location.hostname) {
                            return tag + '[src*="' + u.hostname.replace(/"/g, '') + '"]';
                        }
                    } catch (e) {}
                }
                if (el.parentElement && el.parentElement !== document.body) {
                    var p = el.parentElement;
                    var pTag = p.tagName.toLowerCase();
                    var pId = p.id ? ('#' + CSS.escape(p.id)) : pTag;
                    var siblings = Array.prototype.slice.call(p.children);
                    var idx = siblings.indexOf(el) + 1;
                    return pId + ' > ' + tag + ':nth-child(' + idx + ')';
                }
                return tag;
            }

            function updateHighlightAndReport(el) {
                currentEl = el;
                if (!el) {
                    highlight.style.display = 'none';
                    return;
                }
                var r = el.getBoundingClientRect();
                highlight.style.display = 'block';
                highlight.style.left = Math.max(0, r.left) + 'px';
                highlight.style.top = Math.max(0, r.top) + 'px';
                highlight.style.width = Math.max(12, r.width) + 'px';
                highlight.style.height = Math.max(12, r.height) + 'px';

                var sel = buildSmartSelector(el);
                var count = 1;
                try { if (sel) count = document.querySelectorAll(sel).length; } catch (e) {}
                var canExpand = !!(el.parentElement && el.parentElement !== document.body && el.parentElement !== document.documentElement);
                var canShrink = historyStack.length > 0;
                var tagLabel = el.tagName.toLowerCase() + ' (' + Math.round(r.width) + 'x' + Math.round(r.height) + ')';
                if (window.ShreeBridge && window.ShreeBridge.onPickerSelection) {
                    window.ShreeBridge.onPickerSelection(sel, tagLabel, count, canExpand, canShrink);
                }
            }

            function pickAtPoint(x, y) {
                shield.style.pointerEvents = 'none';
                var list = document.elementsFromPoint ? document.elementsFromPoint(x, y) : [document.elementFromPoint(x, y)];
                shield.style.pointerEvents = 'auto';
                for (var i = 0; i < list.length; i++) {
                    var candidate = list[i];
                    if (!candidate) continue;
                    var cid = candidate.id || '';
                    if (cid === 'shree-picker-shield' || cid === 'shree-picker-box') continue;
                    if (candidate === document.documentElement || candidate === document.body) continue;
                    historyStack = [];
                    updateHighlightAndReport(candidate);
                    return;
                }
            }

            function handleShieldTouch(e) {
                e.preventDefault();
                e.stopImmediatePropagation();
                var pt = (e.changedTouches && e.changedTouches[0]) || (e.touches && e.touches[0]) || e;
                if (pt && typeof pt.clientX === 'number') {
                    pickAtPoint(pt.clientX, pt.clientY);
                }
            }

            shield.addEventListener('touchstart', function(e) { e.preventDefault(); e.stopImmediatePropagation(); }, true);
            shield.addEventListener('touchend', handleShieldTouch, true);
            shield.addEventListener('mousedown', function(e) { e.preventDefault(); e.stopImmediatePropagation(); }, true);
            shield.addEventListener('click', handleShieldTouch, true);

            window.__shreePickerExpand = function() {
                if (currentEl && currentEl.parentElement && currentEl.parentElement !== document.body && currentEl.parentElement !== document.documentElement) {
                    historyStack.push(currentEl);
                    updateHighlightAndReport(currentEl.parentElement);
                }
            };

            window.__shreePickerShrink = function() {
                if (historyStack.length > 0) {
                    var prev = historyStack.pop();
                    updateHighlightAndReport(prev);
                }
            };

            window.__shreePickerBlockSelected = function() {
                if (!currentEl) return;
                var sel = buildSmartSelector(currentEl);
                try {
                    if (sel) {
                        var matches = document.querySelectorAll(sel);
                        matches.forEach(function(m) {
                            m.style.setProperty('display', 'none', 'important');
                            m.style.setProperty('pointer-events', 'none', 'important');
                        });
                    } else {
                        currentEl.style.setProperty('display', 'none', 'important');
                    }
                } catch (e) {
                    currentEl.style.setProperty('display', 'none', 'important');
                }
                if (sel && window.ShreeBridge && window.ShreeBridge.onElementBlocked) {
                    window.ShreeBridge.onElementBlocked(location.hostname, sel);
                }
                currentEl = null;
                historyStack = [];
                highlight.style.display = 'none';
            };

            window.__shreePickerStop = function() {
                window.__shreePickerActive = false;
                currentEl = null;
                historyStack = [];
                var s = document.getElementById('shree-picker-shield');
                if (s && s.parentNode) s.parentNode.removeChild(s);
                var b = document.getElementById('shree-picker-box');
                if (b && b.parentNode) b.parentNode.removeChild(b);
            };
        })();
        """.trimIndent()
    }
}
