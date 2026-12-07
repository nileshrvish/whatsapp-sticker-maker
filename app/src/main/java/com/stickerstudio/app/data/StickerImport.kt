package com.stickerstudio.app.data

import android.graphics.BitmapFactory

/** Checks a ready-made WebP sticker file so it can be added to a pack byte for byte (tags like sound-sha256 kept). */
object StickerImport {
    class Info(val animated: Boolean, val width: Int, val height: Int, val hasSoundTag: Boolean)

    fun inspect(b: ByteArray): Info {
        require(b.size > 30 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP") {
            "Not a WebP sticker file"
        }
        val first = String(b, 12, 4, Charsets.US_ASCII)
        var animated = false
        var w: Int
        var h: Int
        if (first == "VP8X") {
            val p = 20
            animated = b[p].toInt() and 0x02 != 0
            w = 1 + le24(b, p + 4)
            h = 1 + le24(b, p + 7)
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(b, 0, b.size, o)
            w = o.outWidth; h = o.outHeight
        }
        val tag = "sound-sha256".toByteArray()
        val hasSound = (0..b.size - tag.size).any { i -> tag.indices.all { b[i + it] == tag[it] } }
        return Info(animated, w, h, hasSound)
    }

    private fun le24(b: ByteArray, o: Int) =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or ((b[o + 2].toInt() and 0xFF) shl 16)
}
