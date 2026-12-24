package tv.shree.nexus.engine

import android.content.Context
import android.net.Uri
import android.os.Build
import android.webkit.WebSettings
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import tv.shree.nexus.model.BrowserTab
import tv.shree.nexus.model.NexusUserAgents
import java.net.URLEncoder
import java.util.Locale

// ShreeSurf core WebView profile, Client Hints (Sec-CH-UA), challenge bypass, and navigation engine.
object ShreeSurfCoreEngine {

    enum class NavigationAction {
        ALLOW_NATIVE,
        OPEN_TELEGRAM_WEB,
        BLOCK_AD_REDIRECT,
        IGNORE_EXTERNAL_SCHEME
    }

    private data class ChromiumVersionInfo(
        val fullVersion: String,
        val majorVersion: String,
        val cleanMobileUa: String,
        val cleanDesktopTabletUa: String
    )

    private const val UA_CACHE_PREFS = "shree_webview_ua_cache"
    private const val KEY_CACHED_DEFAULT_UA = "default_ua"

    @Volatile
    private var cachedVersionInfo: ChromiumVersionInfo? = null

    private val chromeVersionRegex = Regex("""Chrome/(\d+)\.(\d+)\.(\d+)\.(\d+)""")

    // Challenge, CAPTCHA & auth domains that must stay 100% untouched by injected scripts or interceptors
    private val botChallengeAndAuthHosts = setOf(
        "challenges.cloudflare.com",
        "hcaptcha.com",
        "newassets.hcaptcha.com",
        "recaptcha.net",
        "www.recaptcha.net",
        "accounts.google.com",
        "login.microsoftonline.com",
        "appleid.apple.com",
        "auth0.com",
        "challenges.turnstile.cloudflare.com"
    )

    // Pre-warm cached Chromium UA from SharedPreferences without triggering native WebView/Variations init on cold boot
    fun warmUp(context: Context) {
        readDeviceChromiumInfo(context, allowNativeProbe = false)
    }

    // Returns the real device Chromium UA for background HTTP clients (IPTV, filter lists, ExoPlayer) without outdated hardcodes
    fun cachedHttpUserAgent(desktopPreferred: Boolean = true): String {
        val info = cachedVersionInfo
        if (info != null) {
            return if (desktopPreferred) info.cleanDesktopTabletUa else info.cleanMobileUa
        }
        return if (desktopPreferred) NexusUserAgents.DESKTOP_CHROME else NexusUserAgents.MOBILE_CHROME
    }

    // Thread-safe Chromium UA resolver: loads SharedPreferences first and only probes WebSettings inside live WebView flows
    @Synchronized
    private fun readDeviceChromiumInfo(
        context: Context,
        allowNativeProbe: Boolean = false
    ): ChromiumVersionInfo {
        cachedVersionInfo?.let { return it }
        val appCtx = context.applicationContext
        val prefs = runCatching {
            appCtx.getSharedPreferences(UA_CACHE_PREFS, Context.MODE_PRIVATE)
        }.getOrNull()
        val persistedUa = prefs?.getString(KEY_CACHED_DEFAULT_UA, null)?.takeIf { it.isNotBlank() }

        val defaultUa = persistedUa ?: if (allowNativeProbe) {
            StorageHygieneEngine.markWebViewProcessActive()
            runCatching { WebSettings.getDefaultUserAgent(appCtx) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.also { probed ->
                    prefs?.edit()?.putString(KEY_CACHED_DEFAULT_UA, probed)?.apply()
                }
                ?: NexusUserAgents.MOBILE_CHROME
        } else {
            return buildVersionInfoFromUa(NexusUserAgents.MOBILE_CHROME)
        }

        return buildVersionInfoFromUa(defaultUa).also { cachedVersionInfo = it }
    }

    // Parse major/full Chrome version and build consistent mobile & desktop/TV UAs from a raw WebView UA
    private fun buildVersionInfoFromUa(defaultUa: String): ChromiumVersionInfo {
        val match = chromeVersionRegex.find(defaultUa)
        val major = match?.groupValues?.getOrNull(1) ?: "131"
        val full = match?.let { "${it.groupValues[1]}.${it.groupValues[2]}.${it.groupValues[3]}.${it.groupValues[4]}" }
            ?: "$major.0.0.0"

        // Strip only the "; wv)" Android WebView marker so sites recognize genuine Android Chrome matching the real TLS/GPU fingerprint
        val cleanedMobile = defaultUa
            .replace("; wv)", ")")
            .replace(" wv)", ")")
            .replace(Regex("""\s+Version/\d+\.\d+"""), "")
            .trim()
            .ifBlank { NexusUserAgents.MOBILE_CHROME }

        // Safe Android Tablet / Android TV Desktop UA: removes ONLY the "Mobile" token while keeping genuine Android/ARM identity
        // (Zero x86/Linux spoofing -> 100% consistent with navigator.platform, Adreno/Mali WebGL GPU, and touch capabilities!)
        val cleanedDesktopTablet = cleanedMobile
            .replace(Regex("""\s+Mobile(\s+Safari/)"""), "$1")
            .trim()
            .ifBlank { cleanedMobile }

        return ChromiumVersionInfo(
            fullVersion = full,
            majorVersion = major,
            cleanMobileUa = cleanedMobile,
            cleanDesktopTabletUa = cleanedDesktopTablet
        )
    }

    // Resolve authentic Chromium User-Agent matching the device's real TLS/GPU/CPU fingerprint without spawning WebView off-thread
    fun resolveUserAgent(context: Context, desktopMode: Boolean): String {
        val allowProbe = StorageHygieneEngine.isWebViewProcessActive() ||
            android.os.Looper.myLooper() == android.os.Looper.getMainLooper()
        val info = readDeviceChromiumInfo(context, allowNativeProbe = allowProbe)
        return if (desktopMode) info.cleanDesktopTabletUa else info.cleanMobileUa
    }

    // Synchronize User-Agent AND authentic Android Sec-CH-UA Client Hints so Cloudflare Turnstile/WAF never detects a spoof mismatch
    fun applyBrowserProfile(context: Context, webSettings: WebSettings, desktopMode: Boolean) {
        val info = readDeviceChromiumInfo(context, allowNativeProbe = true)
        val ua = if (desktopMode) info.cleanDesktopTabletUa else info.cleanMobileUa
        webSettings.userAgentString = ua
        webSettings.useWideViewPort = true
        webSettings.loadWithOverviewMode = true

        // Keep Sec-CH-UA-Platform genuinely "Android" in BOTH modes; only toggle Sec-CH-UA-Mobile (?0 desktop/TV vs ?1 mobile)
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                val brands = listOf(
                    UserAgentMetadata.BrandVersion.Builder()
                        .setBrand("Not;A=Brand")
                        .setMajorVersion("99")
                        .setFullVersion("99.0.0.0")
                        .build(),
                    UserAgentMetadata.BrandVersion.Builder()
                        .setBrand("Chromium")
                        .setMajorVersion(info.majorVersion)
                        .setFullVersion(info.fullVersion)
                        .build(),
                    UserAgentMetadata.BrandVersion.Builder()
                        .setBrand("Google Chrome")
                        .setMajorVersion(info.majorVersion)
                        .setFullVersion(info.fullVersion)
                        .build()
                )

                val metadata = UserAgentMetadata.Builder()
                    .setBrandVersionList(brands)
                    .setFullVersion(info.fullVersion)
                    .setPlatform("Android")
                    .setPlatformVersion(Build.VERSION.RELEASE ?: "13")
                    .setArchitecture("")
                    .setModel(if (desktopMode) "" else (Build.MODEL ?: ""))
                    .setMobile(!desktopMode)
                    .setWow64(false)
                    .build()
                WebSettingsCompat.setUserAgentMetadata(webSettings, metadata)
            }
        }
    }

    // Returns true for Cloudflare Turnstile/WAF challenges, CAPTCHAs, and OAuth login frames
    fun isBotChallengeOrAuthUrl(host: String?, url: String?): Boolean {
        val cleanHost = host.orEmpty().lowercase(Locale.US).removePrefix("www.")
        if (cleanHost.isNotBlank()) {
            if (cleanHost in botChallengeAndAuthHosts) return true
            if (cleanHost.endsWith(".cloudflare.com") || cleanHost.endsWith(".hcaptcha.com") || cleanHost.endsWith(".recaptcha.net")) {
                return true
            }
        }
        val lowerUrl = url.orEmpty().lowercase(Locale.US)
        return lowerUrl.contains("/cdn-cgi/challenge-platform") ||
            lowerUrl.contains("/cdn-cgi/l/chk_") ||
            lowerUrl.contains("__cf_chl_") ||
            lowerUrl.contains("challenges.cloudflare.com")
    }

    // Detect same-origin Cloudflare/DDoS interstitial pages by title so we never interfere or record junk history
    fun isBotChallengeTitle(title: String?): Boolean {
        val t = title.orEmpty().trim().lowercase(Locale.US)
        if (t.isBlank()) return false
        return t == "just a moment..." ||
            t.startsWith("just a moment") ||
            t.contains("attention required!") ||
            t.contains("checking your browser") ||
            t.contains("verify you are human") ||
            t.contains("ddos-guard")
    }

    // Resolve omnibox text into either a direct https:// URL or a search engine query URL
    fun resolveNavigationTarget(raw: String, searchUrlPrefix: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == BrowserTab.START_PAGE_URL) return BrowserTab.START_PAGE_URL
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val lower = trimmed.lowercase(Locale.US)
        val domainTlds = listOf(
            "cloud", "com", "org", "net", "in", "co", "io", "tv", "to", "app",
            "xyz", "site", "live", "me", "cc", "gg", "watch", "movie", "mov"
        )
        val spaceDomainMatch = domainTlds.firstOrNull { lower.endsWith(" $it") }
        val effective = if (spaceDomainMatch != null) {
            trimmed.substring(0, trimmed.length - spaceDomainMatch.length - 1).trim() + "." + spaceDomainMatch
        } else {
            trimmed
        }
        val looksLikeDomain = !effective.contains(" ") && (effective.contains(".") || effective.startsWith("localhost"))
        if (looksLikeDomain) return "https://$effective"
        val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrDefault(trimmed)
        return "$searchUrlPrefix$encoded"
    }

    // ShreeSurf navigation gate: never breaks legitimate user links or WAF challenges, while blocking ad popunder hijacks
    fun classifyMainFrameNavigation(
        url: String,
        currentHost: String,
        hasUserGesture: Boolean,
        isRedirect: Boolean,
        shieldEnabled: Boolean,
        isCurrentSitePaused: Boolean,
        blockThirdPartyRedirects: Boolean
    ): NavigationAction {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return NavigationAction.IGNORE_EXTERNAL_SCHEME
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()

        // Route Telegram deep links directly to in-app Telegram Web K
        if (MediaSnifferEngine.isTelegramUrl(url) && !url.contains("embed=1")) {
            return NavigationAction.OPEN_TELEGRAM_WEB
        }

        if (scheme != "http" && scheme != "https") {
            return NavigationAction.IGNORE_EXTERNAL_SCHEME
        }

        val destHost = uri.host.orEmpty()
        if (isBotChallengeOrAuthUrl(destHost, url)) {
            return NavigationAction.ALLOW_NATIVE
        }

        if (shieldEnabled && !isCurrentSitePaused) {
            // 1. Always block strict ad/popunder networks + all downloaded AdGuard/OISD/HaGeZi/uBlock/EasyList domains
            if (EasyListEngine.isStrictAdHost(destHost) || EasyListEngine.isSuspiciousRedirectUrl(url, destHost)) {
                return NavigationAction.BLOCK_AD_REDIRECT
            }
            // 2. Block unsolicited background 3rd-party redirects on streaming sites (even to newly rotated ad domains)
            if (blockThirdPartyRedirects &&
                !hasUserGesture &&
                !isRedirect &&
                currentHost.isNotBlank() &&
                !EasyListEngine.isTrustedNavigationOrigin(currentHost) &&
                !EasyListEngine.isProtectedCoreHost(destHost) &&
                !EasyListEngine.isSameSite(currentHost, destHost)
            ) {
                return NavigationAction.BLOCK_AD_REDIRECT
            }
        }

        return NavigationAction.ALLOW_NATIVE
    }

    enum class PopupDecision {
        ALLOW,
        BLOCK_AD_SILENT,
        BLOCK_CROSS_DOMAIN_PROMPT
    }

    // Classify a popup/new-window destination URL from WebChromeClient.onCreateWindow
    fun classifyPopupDestination(
        url: String,
        currentHost: String,
        shieldEnabled: Boolean,
        isCurrentSitePaused: Boolean,
        popupBlockEnabled: Boolean
    ): PopupDecision {
        if (!shieldEnabled || isCurrentSitePaused || !popupBlockEnabled) return PopupDecision.ALLOW
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return PopupDecision.BLOCK_AD_SILENT
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "http" && scheme != "https") return PopupDecision.BLOCK_AD_SILENT
        val destHost = uri.host.orEmpty()
        if (isBotChallengeOrAuthUrl(destHost, url) || EasyListEngine.isProtectedCoreHost(destHost)) {
            return PopupDecision.ALLOW
        }
        // Known ad/popunder/malware domain in any downloaded filter list -> block silently
        if (EasyListEngine.isStrictAdHost(destHost) || EasyListEngine.isSuspiciousRedirectUrl(url, destHost)) {
            return PopupDecision.BLOCK_AD_SILENT
        }
        // Unknown cross-domain popup from non-search/non-portal sites (e.g. rotating streaming popunders) -> block with Allow Once toast
        if (currentHost.isNotBlank() &&
            !EasyListEngine.isTrustedNavigationOrigin(currentHost) &&
            !EasyListEngine.isSameSite(currentHost, destHost)
        ) {
            return PopupDecision.BLOCK_CROSS_DOMAIN_PROMPT
        }
        return PopupDecision.ALLOW
    }

    // Backward-compatible boolean helper for popup blocking checks
    fun isPopupDestinationBlocked(
        url: String,
        currentHost: String,
        shieldEnabled: Boolean,
        isCurrentSitePaused: Boolean,
        popupBlockEnabled: Boolean
    ): Boolean = classifyPopupDestination(
        url = url,
        currentHost = currentHost,
        shieldEnabled = shieldEnabled,
        isCurrentSitePaused = isCurrentSitePaused,
        popupBlockEnabled = popupBlockEnabled
    ) != PopupDecision.ALLOW
}
