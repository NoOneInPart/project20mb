# project 20mb (android)

I got slightly annoyed that Discord (on Android) refuses to touch any video clip above 20 MB despite recompressing them down regardless, so I negotiated with Gemini 4 Helium to toss this together.

This is a smol Android app that uses **Jetpack Media3** and **MediaCodec** to compress videos to fit within 20 MB (or any size/bitrate) using hardware codecs and whatever else is provided by Android.

Pick a clip directly or share one from your Gallery via the Android share sheet, choose a target size, and export a ready-to-share MP4.

It doesn't bundle in a copy of ffmpeg to keep things smol and simple, this is either a good thing or a bad thing depending on what you're trying to do lol I just wanted it to be fast and there seemingly aren't a lot of options for apps that hardware encode videos on Android

## Features

- **Target size & bitrate presets:** 20 MB, 10 MB, 50 MB, Custom MB, or fixed bitrate. (I wanted to also include fixed QP/CRF but that's apparently not exposed through Media3 so 🤷)
- **Codec support:** AVC (`avc1`), HEVC (`hvc1`), and AV1 (`av01`) using your device's hardware or software encoders, with optional 10-bit SDR (Main10) for supported HEVC/AV1 encoders.
- **Smart bitrate & resolution planning:** Accounts for audio bitrate and container overhead, applies a BPP-based downscale threshold, supports max resolution caps (Source, 4K, 1440p, 1080p, 720p, 480p), and never upsizes clips.
- **Max resolution cap**: Since Discord re-compresses to 720p ("Best Quality" [lmao]), 480p ("Standard"), or 360p ("Data Saver") anyway, you can choose to downscale directly to that resolution here to avoid an extra resampling step. Speaking of which...
- **Custom GPU scaling:** Lanczos3, Bicubic Catmull-Rom, and Bilinear (OpenGL ES) shaders. No more aliasing! 🎉  (unless you want it, then you can pick bilinear with a high downscaling ratio)
- **HDR handling:** Either tone-map HDR to SDR or pass through HLG/HDR10.
- **Audio options:** Auto (copies source audio when it fits your bitrate, otherwise encodes AAC for AVC/HEVC or Opus for AV1), direct stream copy, (HE-)AAC(v2), Opus, or mute. Defaults to 64kbps because it's a disposable social media clip it's nbd, you can turn it up higher tho
- **Auto-retry & safety-margin calibration:** Automatically retries once at a tighter bitrate if pass 1 overshoots the target size, and calibrates & saves the safety margin in Advanced for future clips.
- **Metadata preservation:** Copies MP4 `mvhd` timestamps, `©xyz` GPS coordinates, Adobe XMP `uuid` (excluding Motion Photo offset XMP), and filtered `mdta` tags while stripping stale encoder/bitrate metadata and auxiliary track offset keys.
- **Background execution:** Runs inside a foreground service with live progress, speed, ETA, and projected file size.
- **Share & save:** Share outputs directly or save to `Movies/20mb`.
- **Optional debug log:** Off by default; enable in **Advanced** to inspect encoder capabilities and filtered codec/muxer logs, and tap-and-hold after encoding finishes to save them to `Download/20mb`.
- **Persistent settings:** Remembers your preset, codec, and Advanced options across sessions (HDR handling is chosen per clip).

## Requirements

- Android 10+ (`minSdk = 29`)
- Android Studio with JDK 11+ (Gradle uses the configured toolchain)
- AGP `9.5.3` / Kotlin `2.2.10` / `compileSdk = 37` / `targetSdk = 37`
- Jetpack Media3 `1.11.2` / Compose BOM `2026.02.01`

## Build & Test

```bash
# Build debug APK
./gradlew :app:assembleDebug

# Run JVM unit tests
./gradlew :app:testDebugUnitTest
```

On Windows, replace `./gradlew` with `.\gradlew.bat`.

## Project Structure

```text
app/src/main/java/com/betsuni/proj20mb/
├── MainActivity.kt                  # Entry point, Photo Picker & share-sheet intent handling
├── model/CompressionModels.kt       # Config, metadata, plan, and job state models
├── media/
│   ├── BitratePlanner.kt            # Size/bitrate math, resolution ladder, margin calibration
│   ├── CodecDiscovery.kt            # Hardware/software encoder discovery & capability inspection
│   ├── CompressionCoordinator.kt    # Shared job state flow across UI and foreground service
│   ├── CompressionRunner.kt         # Media3 Transformer pipeline, retry loop, debug log capture
│   ├── Mp4MetadataReader.kt         # ISO BMFF / QuickTime box reader for metadata passthrough
│   ├── ResamplingGlEffect.kt        # Custom Lanczos3 / Bicubic OpenGL ES scaling shader
│   └── VideoProbe.kt                # Source video metadata & thumbnail extraction
├── service/CompressionService.kt    # Foreground service with notification progress
├── ui/
│   ├── CompressionScreen.kt         # Jetpack Compose Material 3 UI
│   ├── CompressionViewModel.kt      # State management, settings persistence, auto-calibration
│   └── theme/                       # Material 3 theme definitions
└── util/
    ├── Formatters.kt                # Size, bitrate, and duration formatting
    ├── SettingsStore.kt             # SharedPreferences persistence
    └── ShareHelper.kt               # FileProvider sharing & MediaStore saving
```
