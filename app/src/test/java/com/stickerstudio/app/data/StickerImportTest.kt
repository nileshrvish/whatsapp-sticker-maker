package com.stickerstudio.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StickerImportTest {
    @Test
    fun readsAnimatedStickerWithSoundTag() {
        val path = System.getProperty("sticker.file") ?: return
        val info = StickerImport.inspect(File(path).readBytes())
        assertTrue(info.animated)
        assertEquals(512, info.width)
        assertEquals(512, info.height)
        assertTrue(info.hasSoundTag)
    }
}
