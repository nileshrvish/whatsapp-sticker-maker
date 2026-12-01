package com.stickerstudio.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max

data class Sticker(
    val file: String,
    val emojis: List<String>,
    val accessibilityText: String = "",
    /** 512x512 MP4 with audio – the "sound sticker" source for WhatsApp's built-in creator. */
    val soundVideo: String? = null,
    /** Audio-only clip (m4a) of the same sound. */
    val soundAudio: String? = null,
) {
    val hasSound get() = soundVideo != null
}

data class StickerPack(
    val id: String,
    val name: String,
    val publisher: String,
    val animated: Boolean,
    val trayFile: String? = null,
    val imageDataVersion: Int = 1,
    val publisherEmail: String = "",
    val publisherWebsite: String = "",
    val privacyPolicy: String = "",
    val licenseAgreement: String = "",
    val stickers: List<Sticker> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
)

/** File based storage: filesDir/packs/<id>/pack.json + sticker files. */
class PackRepository private constructor(context: Context) {

    private val root = File(context.filesDir, "packs").apply { mkdirs() }
    private val _packs = MutableStateFlow(loadAll())
    val packs: StateFlow<List<StickerPack>> = _packs

    fun packDir(id: String) = File(root, id)
    fun file(packId: String, name: String) = File(packDir(packId), name)
    fun get(id: String): StickerPack? = _packs.value.firstOrNull { it.id == id }

    @Synchronized
    fun create(name: String, publisher: String, animated: Boolean): StickerPack {
        val id = "pack_" + System.currentTimeMillis().toString(36)
        val pack = StickerPack(id = id, name = name.trim(), publisher = publisher.trim(), animated = animated)
        packDir(id).mkdirs()
        write(pack)
        _packs.value = _packs.value + pack
        return pack
    }

    @Synchronized
    fun update(pack: StickerPack, bumpVersion: Boolean = true) {
        val p = if (bumpVersion) pack.copy(imageDataVersion = pack.imageDataVersion + 1) else pack
        write(p)
        _packs.value = _packs.value.map { if (it.id == p.id) p else it }
    }

    @Synchronized
    fun delete(id: String) {
        packDir(id).deleteRecursively()
        _packs.value = _packs.value.filterNot { it.id == id }
    }

    @Synchronized
    fun addSticker(
        packId: String,
        webp: ByteArray,
        emojis: List<String>,
        accessibilityText: String,
        trayCandidate: Bitmap?,
        soundVideo: File?,
        soundAudio: File?,
    ): Sticker {
        val pack = get(packId) ?: error("Pack not found")
        require(pack.stickers.size < MAX_STICKERS) { "A pack can hold at most $MAX_STICKERS stickers" }
        val base = "st_" + System.currentTimeMillis().toString(36)
        val dir = packDir(packId)
        File(dir, "$base.webp").writeBytes(webp)
        val video = soundVideo?.let { src -> "$base.mp4".also { src.copyTo(File(dir, it), true); src.delete() } }
        val audio = soundAudio?.let { src -> "$base.m4a".also { src.copyTo(File(dir, it), true); src.delete() } }
        val sticker = Sticker("$base.webp", emojis, accessibilityText, video, audio)
        var tray = pack.trayFile
        if (tray == null && trayCandidate != null) {
            tray = TRAY_FILE
            writeTray(File(dir, TRAY_FILE), trayCandidate)
        }
        update(pack.copy(stickers = pack.stickers + sticker, trayFile = tray))
        return sticker
    }

    @Synchronized
    fun removeSticker(packId: String, fileName: String) {
        val pack = get(packId) ?: return
        val s = pack.stickers.firstOrNull { it.file == fileName } ?: return
        listOfNotNull(s.file, s.soundVideo, s.soundAudio).forEach { File(packDir(packId), it).delete() }
        update(pack.copy(stickers = pack.stickers - s))
    }

    @Synchronized
    fun moveSticker(packId: String, fileName: String, delta: Int) {
        val pack = get(packId) ?: return
        val list = pack.stickers.toMutableList()
        val i = list.indexOfFirst { it.file == fileName }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        list.add(j, list.removeAt(i))
        update(pack.copy(stickers = list))
    }

    @Synchronized
    fun setTrayFromSticker(packId: String, fileName: String) {
        val pack = get(packId) ?: return
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(packId, fileName))) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        // New file name so WhatsApp refreshes its cache
        val name = "tray_" + System.currentTimeMillis().toString(36) + ".png"
        writeTray(File(packDir(packId), name), bmp)
        pack.trayFile?.let { if (it != name) File(packDir(packId), it).delete() }
        update(pack.copy(trayFile = name))
    }

    private fun writeTray(target: File, src: Bitmap) {
        val out = Bitmap.createBitmap(TRAY_SIZE, TRAY_SIZE, Bitmap.Config.ARGB_8888)
        val s = TRAY_SIZE.toFloat() / max(src.width, src.height)
        val w = src.width * s
        val h = src.height * s
        Canvas(out).drawBitmap(
            src, null,
            RectF((TRAY_SIZE - w) / 2, (TRAY_SIZE - h) / 2, (TRAY_SIZE + w) / 2, (TRAY_SIZE + h) / 2),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        )
        target.outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun write(p: StickerPack) {
        val o = JSONObject()
            .put("id", p.id).put("name", p.name).put("publisher", p.publisher)
            .put("animated", p.animated).put("trayFile", p.trayFile ?: JSONObject.NULL)
            .put("imageDataVersion", p.imageDataVersion)
            .put("publisherEmail", p.publisherEmail).put("publisherWebsite", p.publisherWebsite)
            .put("privacyPolicy", p.privacyPolicy).put("licenseAgreement", p.licenseAgreement)
            .put("createdAt", p.createdAt)
            .put("stickers", JSONArray().apply {
                p.stickers.forEach { s ->
                    put(JSONObject()
                        .put("file", s.file)
                        .put("emojis", JSONArray(s.emojis))
                        .put("a11y", s.accessibilityText)
                        .put("soundVideo", s.soundVideo ?: JSONObject.NULL)
                        .put("soundAudio", s.soundAudio ?: JSONObject.NULL))
                }
            })
        val dir = packDir(p.id).apply { mkdirs() }
        val tmp = File(dir, "pack.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(File(dir, "pack.json"))
    }

    private fun loadAll(): List<StickerPack> =
        (root.listFiles() ?: emptyArray()).mapNotNull { dir ->
            runCatching { parse(JSONObject(File(dir, "pack.json").readText())) }.getOrNull()
        }.sortedBy { it.createdAt }

    private fun parse(o: JSONObject): StickerPack {
        val arr = o.getJSONArray("stickers")
        val stickers = (0 until arr.length()).map { i ->
            val s = arr.getJSONObject(i)
            val em = s.getJSONArray("emojis")
            Sticker(
                file = s.getString("file"),
                emojis = (0 until em.length()).map { em.getString(it) },
                accessibilityText = s.optString("a11y"),
                soundVideo = s.optStringOrNull("soundVideo"),
                soundAudio = s.optStringOrNull("soundAudio"),
            )
        }
        return StickerPack(
            id = o.getString("id"),
            name = o.getString("name"),
            publisher = o.getString("publisher"),
            animated = o.getBoolean("animated"),
            trayFile = o.optStringOrNull("trayFile"),
            imageDataVersion = o.optInt("imageDataVersion", 1),
            publisherEmail = o.optString("publisherEmail"),
            publisherWebsite = o.optString("publisherWebsite"),
            privacyPolicy = o.optString("privacyPolicy"),
            licenseAgreement = o.optString("licenseAgreement"),
            stickers = stickers,
            createdAt = o.optLong("createdAt"),
        )
    }

    private fun JSONObject.optStringOrNull(k: String): String? =
        if (isNull(k) || !has(k)) null else getString(k)

    companion object {
        const val MAX_STICKERS = 30
        const val MIN_STICKERS = 3
        const val TRAY_SIZE = 96
        const val TRAY_FILE = "tray.png"

        @Volatile
        private var instance: PackRepository? = null
        fun get(context: Context): PackRepository =
            instance ?: synchronized(this) {
                instance ?: PackRepository(context.applicationContext).also { instance = it }
            }
    }
}
