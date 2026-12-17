-optimizationpasses 5
-dontusemixedcaseclassnames
-dontskipnonpubliclibraryclasses
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int i(...);
    public static int w(...);
    public static int d(...);
}

# Keep WebView JavascriptInterface methods for Media Sniffer & Element Blocker
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep AndroidX WebKit ProxyController & DocumentStartScript boundary interfaces in release builds
-keep class androidx.webkit.** { *; }
-keep class org.chromium.support_lib_boundary.** { *; }

# Preserve source file names and line numbers so offline crash logs show exact stack locations in release APKs
-keepattributes SourceFile,LineNumberTable

# Keep dynamic YouTube extractor plugin contract intact for runtime DexClassLoader casting
-keep interface tv.shree.nexus.plugin.** { *; }
-keep class tv.shree.nexus.plugin.** { *; }

# Keep WireGuard Android tunnel JNI bindings, VpnService, Config builders, and crypto classes in release builds
-keep class com.wireguard.** { *; }
-keepclassmembers class com.wireguard.** { *; }
-dontwarn sun.misc.Unsafe
-dontwarn com.wireguard.android.backend.GoBackend**


