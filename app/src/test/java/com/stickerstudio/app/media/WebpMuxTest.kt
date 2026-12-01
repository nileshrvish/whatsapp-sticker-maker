package com.stickerstudio.app.media

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class WebpMuxTest {
    @Test
    fun muxesFramesIntoAnimatedWebp() {
        val dir = System.getProperty("webp.frames") ?: return
        val frames = (0 until 6).map { File(dir, "f$it.webp").readBytes() } + File(dir, "opaque.webp").readBytes()
        val out = WebpCodec.mux(frames, List(frames.size) { 100 }, 512, 512)
        File(dir, "anim.webp").writeBytes(out)
        assertEquals("RIFF", String(out, 0, 4))
        assertEquals(out.size - 8, (out[4].toInt() and 0xFF) or ((out[5].toInt() and 0xFF) shl 8) or ((out[6].toInt() and 0xFF) shl 16))
    }
}
