package com.stickerstudio.app.editor

import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri

enum class SourceKind { NONE, IMAGE, VIDEO, GIF, IMAGES }

/** Every kind of sticker the app can create. Static kinds go to static packs, the rest to animated packs. */
enum class CreateKind(
    val title: String,
    val subtitle: String,
    val animated: Boolean,
    val source: SourceKind,
    val sound: Boolean = false,
) {
    PHOTO("Photo sticker", "Cut out a subject from any photo", false, SourceKind.IMAGE),
    TEXT("Text sticker", "Styled words, quotes & captions", false, SourceKind.NONE),
    EMOJI("Emoji sticker", "Giant emoji & emoji mash-ups", false, SourceKind.NONE),
    DRAW("Doodle sticker", "Draw by hand on a blank canvas", false, SourceKind.NONE),
    VIDEO("Video sticker", "Turn a video clip into an animated sticker", true, SourceKind.VIDEO),
    GIF("GIF sticker", "Convert a GIF", true, SourceKind.GIF),
    SLIDESHOW("Photo slideshow", "Loop several photos with crossfade", true, SourceKind.IMAGES),
    ANIMATED_PHOTO("Animated photo", "Make a photo bounce, spin, pulse, wobble…", true, SourceKind.IMAGE),
    ANIMATED_TEXT("Animated text", "Typewriter, rainbow, bounce, slide-in…", true, SourceKind.NONE),
    ANIMATED_EMOJI("Animated emoji", "Emoji with motion effects", true, SourceKind.NONE),
    SOUND_VIDEO("Sound sticker · video", "Clip + original sound, music or your voice", true, SourceKind.VIDEO, true),
    SOUND_PHOTO("Sound sticker · photo", "Animated photo + music or voice", true, SourceKind.IMAGE, true),
    SOUND_TEXT("Sound sticker · text/emoji", "Animated text or emoji + sound", true, SourceKind.NONE, true),
}

data class EditorArgs(val packId: String, val kind: CreateKind, val uris: List<Uri> = emptyList())

enum class Shape(val label: String) { NONE("None"), CIRCLE("Circle"), ROUNDED("Rounded"), HEART("Heart"), STAR("Star"), HEXAGON("Hexagon"), BURST("Burst") }

enum class FilterPreset(val label: String) {
    NONE("Original"), VIVID("Vivid"), WARM("Warm"), COOL("Cool"), VINTAGE("Vintage"),
    SEPIA("Sepia"), GRAYSCALE("B&W"), NOIR("Noir"), INVERT("Invert"), POP("Pop")
}

enum class Motion(val label: String) {
    NONE("None"), PULSE("Pulse"), HEARTBEAT("Heartbeat"), BOUNCE("Bounce"), FLOAT("Float"),
    SHAKE("Shake"), SWING("Swing"), SPIN("Spin"), JELLY("Jelly"), ZOOM_IN("Pop in"),
    FLASH("Flash"), HUE("Rainbow"), FLIP("Flip")
}

enum class TextMotion(val label: String) {
    NONE("None"), TYPEWRITER("Typewriter"), RAINBOW("Rainbow"), BLINK("Blink"), PULSE("Pulse"),
    BOUNCE("Bounce"), SHAKE("Shake"), SWING("Swing"), SPIN("Spin"), SLIDE_IN("Slide in"), ZOOM_IN("Pop in"),
}

enum class FontChoice(val label: String, private val family: String, private val style: Int) {
    BOLD("Bold", "sans-serif", Typeface.BOLD),
    HEAVY("Heavy", "sans-serif-black", Typeface.NORMAL),
    REGULAR("Regular", "sans-serif", Typeface.NORMAL),
    CONDENSED("Condensed", "sans-serif-condensed", Typeface.BOLD),
    SERIF("Serif", "serif", Typeface.BOLD),
    ITALIC("Italic", "serif", Typeface.BOLD_ITALIC),
    MONO("Mono", "monospace", Typeface.BOLD),
    SCRIPT("Script", "cursive", Typeface.BOLD),
    COMIC("Comic", "casual", Typeface.BOLD),
    SMALLCAPS("Small caps", "sans-serif-smallcaps", Typeface.BOLD);

    val typeface: Typeface by lazy { Typeface.create(family, style) }
}

enum class AudioSource(val label: String) { NONE("No sound"), ORIGINAL("Video's sound"), FILE("Music / audio file"), RECORDING("Record voice") }

class Stroke(val points: FloatArray, val color: Int, val width: Float)

data class BaseLayer(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 0.92f,
    val rotation: Float = 0f,
    val flip: Boolean = false,
    val opacity: Float = 1f,
    val filter: FilterPreset = FilterPreset.NONE,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    /** Eraser strokes in base-local coordinates (they move with the image). */
    val eraseStrokes: List<Stroke> = emptyList(),
    val colorKey: Boolean = false,
    val keyColor: Int? = null,
    val keyTolerance: Float = 0.22f,
)

data class TextLayer(
    val id: Long = System.nanoTime(),
    val text: String,
    val x: Float = 256f,
    val y: Float = 400f,
    val size: Float = 72f,
    val rotation: Float = 0f,
    val color: Int = Color.WHITE,
    val strokeColor: Int = Color.BLACK,
    val strokeWidth: Float = 10f,
    val font: FontChoice = FontChoice.BOLD,
    val bubble: Int = Color.TRANSPARENT,
    val shadow: Boolean = false,
    val motion: TextMotion = TextMotion.NONE,
)

data class AnimSettings(
    val trimStartMs: Long = 0,
    val trimEndMs: Long = 3000,
    val fps: Int = 12,
    val speed: Float = 1f,
    val reverse: Boolean = false,
    val boomerang: Boolean = false,
    /** Length for generated animations (photo / text / emoji). */
    val durationMs: Int = 2000,
    val slideMs: Int = 900,
    val crossfade: Boolean = true,
    val motion: Motion = Motion.NONE,
    val cycles: Int = 1,
    val removeBgFrames: Boolean = false,
)

data class AudioSettings(
    val source: AudioSource = AudioSource.NONE,
    val uri: String? = null,
    val label: String = "",
    val offsetMs: Long = 0,
    val sourceDurationMs: Long = 0,
    val volume: Float = 1f,
    val fadeIn: Boolean = false,
    val fadeOut: Boolean = true,
    /** MP4 has no transparency: colour placed behind the sticker in the sound-sticker video. */
    val videoBackground: Int = Color.WHITE,
)

data class Composition(
    val kind: CreateKind,
    val base: BaseLayer = BaseLayer(),
    val removeBg: Boolean = false,
    val texts: List<TextLayer> = emptyList(),
    val penStrokes: List<Stroke> = emptyList(),
    val shape: Shape = Shape.NONE,
    val outlineWidth: Float = 0f,
    val outlineColor: Int = Color.WHITE,
    val shadow: Boolean = false,
    val background: Int = Color.TRANSPARENT,
    val anim: AnimSettings = AnimSettings(),
    val audio: AudioSettings = AudioSettings(),
    val emojis: String = "😀",
    val accessibilityText: String = "",
) {
    val animated get() = kind.animated
    val hasBase get() = kind.source != SourceKind.NONE

    companion object {
        fun initial(kind: CreateKind): Composition {
            val c = Composition(kind)
            return when (kind) {
                CreateKind.PHOTO -> c.copy(outlineWidth = 0f)
                CreateKind.TEXT -> c.copy(texts = listOf(TextLayer(text = "LOL", y = 256f, size = 140f, font = FontChoice.HEAVY, strokeWidth = 14f)), emojis = "😂")
                CreateKind.EMOJI -> c.copy(texts = listOf(TextLayer(text = "😎", y = 256f, size = 330f, strokeWidth = 0f)), emojis = "😎")
                CreateKind.DRAW -> c.copy(emojis = "🎨")
                CreateKind.VIDEO, CreateKind.GIF -> c.copy(base = BaseLayer(scale = 1f))
                CreateKind.SLIDESHOW -> c.copy(anim = AnimSettings(fps = 10), outlineWidth = 10f)
                CreateKind.ANIMATED_PHOTO -> c.copy(anim = AnimSettings(motion = Motion.BOUNCE, fps = 15), outlineWidth = 10f, shadow = true)
                CreateKind.ANIMATED_TEXT -> c.copy(
                    texts = listOf(TextLayer(text = "WOW!", y = 256f, size = 150f, font = FontChoice.HEAVY, strokeWidth = 14f, motion = TextMotion.RAINBOW)),
                    anim = AnimSettings(fps = 15), emojis = "🤩"
                )
                CreateKind.ANIMATED_EMOJI -> c.copy(
                    texts = listOf(TextLayer(text = "🔥", y = 256f, size = 320f, strokeWidth = 0f, motion = TextMotion.PULSE)),
                    anim = AnimSettings(fps = 15), emojis = "🔥"
                )
                CreateKind.SOUND_VIDEO -> c.copy(base = BaseLayer(scale = 1f), audio = AudioSettings(source = AudioSource.ORIGINAL, label = "Original video sound"), emojis = "🔊")
                CreateKind.SOUND_PHOTO -> c.copy(anim = AnimSettings(motion = Motion.PULSE, fps = 15, durationMs = 3000), outlineWidth = 10f, emojis = "🔊")
                CreateKind.SOUND_TEXT -> c.copy(
                    texts = listOf(TextLayer(text = "😂", y = 256f, size = 320f, strokeWidth = 0f, motion = TextMotion.BOUNCE)),
                    anim = AnimSettings(fps = 15, durationMs = 3000), emojis = "🔊"
                )
            }
        }
    }
}
