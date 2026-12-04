# Files — 3-in-1 Ultra-Lightweight Android File Manager

A modern, ad-free, high-performance file manager for Android, featuring:
1. **Universal File Manager & Reader**: Fast MediaStore indexing, APK management & installation, native zero-dependency PDF viewer (`PdfRenderer`), code & text viewer, and full file operations (Read, Write, Rename, Delete, Share, Details).
2. **VLC-Grade Video Player**:
   - **300% Volume Boost**: Boosts audio beyond standard system limits up to +20dB using Android's native `LoudnessEnhancer`.
   - **Multi-Audio Track Selection**: Seamless switching between language tracks.
   - **Subtitles**: Embedded tracks + external `.srt` / `.vtt` file loader.
   - **Touch Gestures**: Left vertical swipe (Brightness 0-100%), Right vertical swipe (Volume 0-300%), Double-tap seek (±10s).
   - **Display Modes**: Aspect ratio cycle (Fit, Zoom, Stretch, 16:9, 4:3) & Picture-in-Picture (PiP).
3. **Zero-Idle-Drain Music Player**:
   - Built on AndroidX Media3 `MediaSessionService`.
   - Foreground service runs **strictly when playback is active** and terminates on pause/dismiss to guarantee **0% idle battery consumption**.
   - Docked Mini-Player bar above the bottom navigation bar.

---

## UI Layout & Scrolling Physics
* **Fixed Bottom Navigation**: 4 persistent tabs (`Recents`, `Photos`, `Videos`, `Music`).
* **Recents Screen**:
  * Top Category Hub: 4 distinct card boxes (**APKs**, **Documents**, **Downloads**, **Archives**).
  * The top 4 boxes **scroll with the recents list** (not pinned), naturally scrolling off-screen to maximize file viewing area.

---

## Low-End Device Optimizations
* **Memory**: Thumbnails decoded in `RGB_565` format to cut RAM usage by 50% vs `ARGB_8888`.
* **Zero Bloatware**: No ads, no analytics, no external tracking SDKs.
* **APK Size**: Minified with R8 shrinking and vector drawables.

---

## How to Open in Android Studio
1. Launch **Android Studio**.
2. Select **Open** and choose the `c:\projects\video` directory.
3. Allow Gradle to sync dependencies automatically.
4. Connect an Android device or start an emulator (Android 7.0+ / API 24+).
5. Click **Run ▶ (app)**.
