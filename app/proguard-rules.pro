-dontusemixedcaseclassnames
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

# Note: androidx.webkit:webkit ships its own minimal consumer proguard.txt rules for
# org.chromium.support_lib_boundary.*, WebViewClientCompat, and ProcessGlobalConfig.

# Preserve source file names and line numbers so offline crash logs show exact stack locations in release APKs
-keepattributes SourceFile,LineNumberTable

# Keep dynamic YouTube extractor plugin contract intact for runtime DexClassLoader casting
-keep interface tv.shree.nexus.plugin.** { *; }
-keep class tv.shree.nexus.plugin.** { *; }

# Keep Media3 streaming factories & FFmpeg audio decoder loaded via reflection in release APKs
-keep class androidx.media3.exoplayer.hls.HlsMediaSource$Factory { <init>(...); }
-keep class androidx.media3.exoplayer.dash.DashMediaSource$Factory { <init>(...); }
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer { <init>(...); }
-keep class androidx.media3.decoder.ffmpeg.FfmpegLibrary { *; }
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder { *; }
