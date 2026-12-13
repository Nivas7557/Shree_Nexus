<div align="center">

# ShreeNexus (`shree.nexustv`)

### The All-in-One Open-Source Android TV, Google TV & Mobile Media Workspace

**Live TV (IPTV) • 4K Cinema Video Player (AI+ Enhance) • YourTube Zero-RAM Hub • Ad-Free TV Browser • File Manager**

[![Latest Release](https://img.shields.io/github/v/release/Nivas7557/Shree_Nexus?style=for-the-badge&color=10B981&label=Latest%20APK)](https://github.com/Nivas7557/Shree_Nexus/releases/latest)
[![Total Downloads](https://img.shields.io/github/downloads/Nivas7557/Shree_Nexus/total?style=for-the-badge&color=0EA5E9&label=Downloads)](https://github.com/Nivas7557/Shree_Nexus/releases)
[![GitHub Stars](https://img.shields.io/github/stars/Nivas7557/Shree_Nexus?style=for-the-badge&color=F59E0B)](https://github.com/Nivas7557/Shree_Nexus/stargazers)
[![Android API](https://img.shields.io/badge/Android-8.0%2B%20%7C%20TV%20%26%20Mobile-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Nivas7557/Shree_Nexus/releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](#tech-stack--architecture)
[![License: MIT](https://img.shields.io/badge/License-MIT-94A3B8?style=for-the-badge)](#license)

[**Download Latest APK**](https://github.com/Nivas7557/Shree_Nexus/releases/latest) • [**Report a Bug**](https://github.com/Nivas7557/Shree_Nexus/issues) • [**Request a Feature**](https://github.com/Nivas7557/Shree_Nexus/issues/new) • [**Install Guide**](#-installation-android-tv-google-tv-fire-tv--phone)

</div>

---

## Why ShreeNexus?

Most Android TV & Google TV boxes struggle with low RAM (1.5–2 GB) and cluttered launchers when you install separate apps for IPTV, a TV web browser, a 4K video player, an ad-free video client, and a USB file manager.

**ShreeNexus** replaces all five with **one fast, remote-first Jetpack Compose workspace** engineered for zero idle RAM bloat, smooth D-Pad navigation, and crisp glassmorphic visuals across **Android TV, Google TV, Fire TV, Nvidia Shield, Mi Box, Tablets, and Phones**.

| What You Normally Need | Replaced Inside ShreeNexus | Key Advantage |
| :--- | :--- | :--- |
| IPTV / M3U Player | **Live TV Cinema Engine** | 4 switchable TV layouts, instant channel zapping & custom headers |
| 4K Local & Network Video Player | **Cinema Media3 Player + AI+ Enhance** | 4K/2K/1080p switching, GPU Enhance presets, Voice Boost & offline downloads |
| Ad-Free TV Video Client | **YourTube Dual-Mode Hub** | 0 MB RAM SmartTube Hybrid mode **or** ~15 MB hot-swap `.dex` in-app playback |
| Android TV Web Browser | **ShreeSurf + ShreeShield** | Multi-tab TV browser, EasyList ad-blocker, D-Pad virtual cursor & stream capture |
| USB / Storage File Explorer | **Smart File Manager + Phone QR Bridge** | Direct internal/USB browsing + scan QR on phone to type URLs/searches on TV |

---

## Key Features

### 1. Live TV (IPTV Cinema Engine)
- **4 Live TV Layouts:** Switch seamlessly between **Cinema Stage**, **Ambient Curtain**, **Zen 2-Pane**, and **Classic 3-Col** views.
- **Fast Channel Zapping:** Configurable buffer presets (**Ultra-Fast Zap**, **Balanced Live**, **Anti-Freeze**), favorite channels, categories, and custom stream User-Agent/Referer headers.
- **Clean Collapsible Controls:** Organized side drawer that stays out of the way while watching live broadcasts.

### 2. Fullscreen Cinema Video Player (AndroidX Media3 / ExoPlayer)
- **Cinema-First HUD:** Centered **Rewind / Play-Pause / Forward** transport controls on remote hover, ultra-slim hairline progress bar, and an evenly spread bottom bar (**Lock • Tools • Enhance • Download • Quality • Audio • Subtitles • Exit**).
- **Enhance Video (AI+):** Live picture enhancement presets, adjustable strength, split-screen compare, and **Voice Clarity Boost**.
- **True Multi-Resolution Selector:** Switch smoothly between **4K (2160p), 2K (1440p), 1080p, 720p, 480p, 360p, 240p, 144p**, or **Auto**.
- **Offline Downloads & Telegram Streaming:** Save network streams with customizable retention validity and resume local/network playback cleanly.
- **Touch + Remote Friendly:** Left-edge swipe for brightness (up to 100% MAX), right-edge swipe for volume, double-tap seek, and full Android TV D-Pad media key support.

### 3. YourTube Dual-Mode Hub
- **Zero-RAM Hybrid Mode:** Lightweight public RSS feeds + fast search that hands off 4K playback to SmartTube with built-in updater support.
- **In-App `.dex` Engine (~15 MB Active RAM):** CloudStream-style dynamically synced `.dex` extractor plugin (`yt-plugin-latest`) that plays full HD/4K video + synced audio directly inside the ShreeNexus Video Player.
- **Clean Home Workspace:** Dedicated **Continue Watching** (up to 6 thumbnails, 3 per row with synced audio resume), **Recent Searches** (up to 6), pinned channel RSS feeds, and natural Back-navigation state memory.

### 4. ShreeSurf TV Browser + ShreeShield Ad-Blocker
- **Desktop-Grade Multi-Tab TV Browsing:** Built specifically for TV remotes with smooth virtual mouse cursor acceleration and pointer-state feedback over links.
- **ShreeShield Protection:** Built-in EasyList ad/tracker filtering, popup suppression, and interactive element blocking.
- **Stream Sniffer & VPN/DNS Tools:** Detect playable video streams directly from web pages and send them to the Cinema Video Player in one click.

### 5. Smart File Manager, Phone QR Bridge & Auto-Updater
- **Local & USB Playback:** Scan and play local videos (`MKV`, `MP4`, `WEBM`, `HLS`, `DASH`) with external/embedded subtitle and multi-audio track selection.
- **Phone-to-TV QR Bridge:** Hate typing on a TV remote? Scan the local Wi-Fi QR code from your phone to send searches, playlist URLs, or stream links straight to your TV.
- **Seamless In-App Updates:** Permanently signed universal ARM APK (`armeabi-v7a` + `arm64-v8a`) with built-in GitHub Releases update checking and one-click upgrade.

---

## Installation (Android TV, Google TV, Fire TV & Phone)

### Method 1: Direct APK Download (Recommended)
1. Open the [**Latest Release**](https://github.com/Nivas7557/Shree_Nexus/releases/latest) page.
2. Download the `ShreeNexus-*.apk` file.
3. Install the APK (enable **Install from Unknown Sources** if prompted).
4. Future updates can be installed directly from **Settings → App Updates** inside ShreeNexus.

### Method 2: Install on Android TV / Fire TV via Downloader App
1. Install **Downloader** from the Play Store / Amazon Appstore on your TV.
2. Open Downloader and enter:
   ```text
   https://github.com/Nivas7557/Shree_Nexus/releases/latest
   ```
3. Download and install the latest universal APK.

### Method 3: Sideload via ADB (PC / Mac / Linux)
```bash
adb connect <TV_IP_ADDRESS>:5555
adb install -r ShreeNexus-release.apk
```

---

## Tech Stack & Architecture

- **Language:** Kotlin 2.0
- **UI Toolkit:** Jetpack Compose (Material 3 + Custom Responsive 10-Foot TV Design System)
- **Media Engine:** AndroidX Media3 / ExoPlayer (Hardware + Software Decoder Fallback, `MergingMediaSource` for adaptive DASH video+audio)
- **Plugin System:** Child-first `DexClassLoader` with SHA-256 verification and Android 14+ read-only `.dex` enforcement
- **Networking & Bridge:** Local HTTP Phone-to-TV QR Bridge, M3U/Atom XML Parsers, Redirect-Safe Stream Resolver
- **CI/CD:** Automated GitHub Actions APK builds, Release publishing, and dynamic `.dex` plugin builds

---

## Build From Source

```bash
git clone https://github.com/Nivas7557/Shree_Nexus.git
cd Shree_Nexus/android
./gradlew :app:assembleRelease
```

> **Requirements:** JDK 17+, Android SDK 35 (Android 15), Min SDK 26 (Android 8.0 Oreo+).

---

## Frequently Asked Questions (FAQ)

**Does ShreeNexus work on Google TV, Chromecast, Fire TV Stick, Mi Box, and Nvidia Shield?**
Yes. ShreeNexus targets Android 8.0+ (`minSdk 26`) with universal `armeabi-v7a` and `arm64-v8a` support and automatic Leanback TV / Phone / Tablet scaling.

**Can I use ShreeNexus with a standard TV remote (no mouse or keyboard)?**
Yes. Every screen, collapsible drawer, browser cursor, seekbar, and popup modal is built for full Android TV D-Pad navigation, plus a Phone QR Bridge for effortless text entry.

**Why does ShreeNexus use a separate `.dex` plugin for in-app YourTube playback?**
Keeping the extractor in an auto-updating `.dex` plugin keeps the core APK tiny, uses **0 MB RAM** when idle, and lets stream extraction updates ship automatically without needing a full app reinstall.

---

## Contributing & Community

Contributions, bug reports, translations, and feature ideas are always welcome!
- Star the repo if ShreeNexus improved your Android TV setup.
- Open an issue in [GitHub Issues](https://github.com/Nivas7557/Shree_Nexus/issues) with device model and crash logs (built-in **Settings → Crash Logs** viewer makes sharing logs easy).

---

## Disclaimer

ShreeNexus is an open-source media player, browser, and TV workspace utility. It does **not** host, provide, or bundle any copyrighted media content, IPTV playlists, or streams. Users are solely responsible for the playlists, URLs, and content they access.

## License

Released under the **MIT License**.
