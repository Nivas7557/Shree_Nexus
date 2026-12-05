# 📺 ShreeNexus (`tv.shree.nexus`)

**ShreeNexus** is an all-in-one, open-source Android TV workspace and media suite. Designed with a customizable split-pane interface, it seamlessly integrates a desktop-style ad-blocking browser, a powerful local/network file manager, and a high-performance video player into a single remote-friendly app.

---

## ✨ Key Features

* **🎛️ Customizable Split-Pane UI:** A persistent left navigation rail with adjustable screen ratios (e.g., `25:75`, `30:70`, or auto-hide fullscreen mode) displaying the active workspace on the right.
* **🛡️ Brave-Style Ad-Block Browser:** 
  * Desktop-like multi-tab interface optimized for TV screens.
  * Built-in tracker & ad blocking, including a custom **Element Blocker** to hide unwanted page elements.
  * Virtual mouse cursor controlled via TV remote D-Pad.
* **🎬 Integrated Video Player:** Powered by AndroidX Media3 (ExoPlayer) supporting 4K, HDR, MKV, external subtitles, and gesture/remote playback controls.
* **📁 Smart File Manager:** Browse internal storage, USB drives, and local network shares (SMB/FTP) with one-click playback inside the built-in player.
* **⚙️ Unified & Modular Settings:** Customize global appearance, split ratios, and individual settings for the browser, player, and file manager in one place.

---

## 🛠️ Tech Stack & Architecture

* **Language:** Kotlin
* **UI Framework:** Jetpack Compose for TV (`androidx.tv.material3`)
* **Browser Engine:** Mozilla GeckoView / Custom WebView Engine
* **Media Playback:** AndroidX Media3 (ExoPlayer)
* **Architecture:** Multi-module Clean Architecture + MVVM

---

## 🚀 Getting Started

1. Clone the repository:
   ```bash
   git clone https://github.com<your-username>/ShreeNexus.git
   ```
2. Open the project in **Android Studio** (Ladybug or newer recommended).
3. Select an **Android TV Emulator** (API 30+) or connect a physical Android TV device via ADB.
4. Build and run the `:app` module.

---

## 🗺️ Roadmap

- [ ] **v0.1:** 30:70 Split-Pane Shell + Left Navigation Rail + Global Appearance Settings
- [ ] **v0.2:** Integrated Media3 Video Player & Local File Manager
- [ ] **v0.3:** Multi-Tab Browser with Virtual Cursor & Ad-Blocker
- [ ] **v0.4:** Interactive Element Blocker & Network (SMB) File Support

---

## 🤝 Contributing

Contributions, issues, and feature requests are welcome! Feel free to check the [issues page](https://github.com<your-username>/ShreeNexus/issues).

## 📄 License

This project is licensed under the **MIT License**.
