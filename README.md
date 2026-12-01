# Sticker Studio – WhatsApp sticker maker (Android)

Create every kind of sticker WhatsApp supports and add them to WhatsApp as sticker packs, including **sound stickers**.

## Sticker types

| Pack type | Sticker kinds |
|---|---|
| **Static** (WebP 512×512, ≤100 KB) | Photo cut-out · Text · Emoji · Doodle |
| **Animated** (animated WebP 512×512, ≤500 KB, ≤10 s) | Video clip · GIF · Photo slideshow · Animated photo · Animated text · Animated emoji |
| **🔊 Sound** (animated + audio) | From a video (original sound) · From a photo · From text/emoji, with sound from the clip, any music/audio file, or a voice recording |

WhatsApp packs hold 3–30 stickers and must be all-static or all-animated, so the app enforces that.

## Editor features

* Layer editor with pinch/drag/twist gestures, undo/redo
* **AI background removal** (ML Kit Subject Segmentation, on-device), also per-frame for videos/GIFs
* Colour-key (green screen) removal with tolerance, manual eraser brush
* Crop shapes (circle, rounded, heart, star, hexagon, burst), sticker border/outline, drop shadow, background colour
* Filters (vivid, warm, cool, vintage, sepia, B&W, noir, invert, pop) + brightness/contrast/saturation/opacity
* Text layers: 10 fonts, outline, speech-bubble label, shadow, rotation; animated text effects (typewriter, rainbow, blink, pulse, bounce, shake, swing, spin, slide-in, pop-in)
* Motion effects for images/clips: pulse, heartbeat, bounce, float, shake, swing, spin, jelly, pop-in, flash, rainbow hue, flip
* Video/GIF: trim (max 10 s), FPS, speed 0.5×–3×, reverse, boomerang
* Freehand drawing
* Emoji tags (1–3) and accessibility description, as required by WhatsApp
* Automatic size fitting: quality, then frame rate, is lowered until the sticker is under WhatsApp's limit

## Sound stickers – how it works

WhatsApp only supports sound stickers through its own built-in creator.
WhatsApp's [sticker repository](https://github.com/WhatsApp/stickers/issues/1163) says a third-party API is planned but not released.
So for each sound sticker the app:

1. adds the **animated sticker** (silent) to your pack through the official sticker API, and
2. creates a matching **512×512 MP4 with the sound** (plus an .m4a audio clip).

From the pack screen tap the 🔊 sticker → *Save sound clip to gallery*. Then in WhatsApp go to the sticker tray → **Create** → pick the clip → keep its sound → send. When WhatsApp releases the API, the stored audio can be sent directly.

## Build

Requires JDK 17+ and the Android SDK (platform 35).

```bash
./gradlew :app:assembleRelease      # app/build/outputs/apk/release/app-release.apk
./gradlew :app:testDebugUnitTest
```

The release build is signed with the local debug key so it can be sideloaded; configure your own keystore before publishing.
GitHub Actions (`.github/workflows/build-apk.yml`) builds the APK on every push and uploads it as an artifact.

## Code map

* `provider/StickerContentProvider.kt` – WhatsApp sticker-pack ContentProvider contract
* `whatsapp/WhatsApp.kt` – add-to-WhatsApp intent, whitelist check, validation
* `media/WebpCodec.kt` – static WebP + animated WebP RIFF muxer with size fitting
* `media/FrameProviders.kt` – video / GIF / slideshow / still frame sources
* `media/AudioTranscoder.kt`, `media/Mp4Exporter.kt` – audio decode/trim/mix → AAC, H.264 MP4 encoder
* `editor/Renderer.kt` – the compositor (layers, cut-out, outline, shadow, motion, text effects)
* `editor/EditorController.kt` – editor state, live preview, gestures, recording, export
