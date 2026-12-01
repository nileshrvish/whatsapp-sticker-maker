package com.stickerstudio.app.provider

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.stickerstudio.app.BuildConfig
import com.stickerstudio.app.data.PackRepository
import com.stickerstudio.app.data.StickerPack
import java.io.File
import java.io.FileNotFoundException

/**
 * Implements the contract WhatsApp uses to read third-party sticker packs
 * (same URIs and column names as WhatsApp's official sample app).
 */
class StickerContentProvider : ContentProvider() {

    private val matcher = UriMatcher(UriMatcher.NO_MATCH)
    private val authority = BuildConfig.CONTENT_PROVIDER_AUTHORITY
    private val repo by lazy { PackRepository.get(context!!) }

    override fun onCreate(): Boolean {
        matcher.addURI(authority, METADATA, CODE_ALL)
        matcher.addURI(authority, "$METADATA/*", CODE_ONE)
        matcher.addURI(authority, "$STICKERS/*", CODE_STICKERS)
        matcher.addURI(authority, "$STICKERS_ASSET/*/*", CODE_ASSET)
        return true
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?,
    ): Cursor {
        val cursor = when (matcher.match(uri)) {
            CODE_ALL -> packCursor(repo.packs.value)
            CODE_ONE -> packCursor(repo.packs.value.filter { it.id == uri.lastPathSegment })
            CODE_STICKERS -> stickerCursor(uri.lastPathSegment)
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
        cursor.setNotificationUri(context!!.contentResolver, uri)
        return cursor
    }

    private fun packCursor(packs: List<StickerPack>): Cursor {
        val c = MatrixCursor(
            arrayOf(
                STICKER_PACK_IDENTIFIER, STICKER_PACK_NAME, STICKER_PACK_PUBLISHER, STICKER_PACK_ICON,
                ANDROID_APP_DOWNLOAD_LINK, IOS_APP_DOWNLOAD_LINK, PUBLISHER_EMAIL, PUBLISHER_WEBSITE,
                PRIVACY_POLICY_WEBSITE, LICENSE_AGREEMENT_WEBSITE, IMAGE_DATA_VERSION,
                AVOID_CACHE, ANIMATED_STICKER_PACK,
            )
        )
        packs.forEach { p ->
            c.newRow()
                .add(p.id).add(p.name).add(p.publisher).add(p.trayFile ?: "")
                .add("").add("")
                .add(p.publisherEmail).add(p.publisherWebsite)
                .add(p.privacyPolicy).add(p.licenseAgreement)
                .add(p.imageDataVersion.toString())
                .add(0)
                .add(if (p.animated) 1 else 0)
        }
        return c
    }

    private fun stickerCursor(packId: String?): Cursor {
        val c = MatrixCursor(arrayOf(STICKER_FILE_NAME, STICKER_FILE_EMOJI, STICKER_ACCESSIBILITY_TEXT))
        repo.get(packId ?: "")?.stickers?.forEach { s ->
            c.addRow(arrayOf<Any>(s.file, s.emojis.joinToString(","), s.accessibilityText))
        }
        return c
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        val f = resolveAsset(uri)
        return AssetFileDescriptor(
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY), 0, f.length()
        )
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(resolveAsset(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    private fun resolveAsset(uri: Uri): File {
        if (matcher.match(uri) != CODE_ASSET) throw FileNotFoundException("Not an asset: $uri")
        val seg = uri.pathSegments
        val packId = seg[seg.size - 2]
        val name = seg.last()
        if (name.contains('/') || name.contains("..") || packId.contains("..")) throw FileNotFoundException(name)
        val pack = repo.get(packId) ?: throw FileNotFoundException("No pack $packId")
        val allowed = name == pack.trayFile || pack.stickers.any { it.file == name }
        if (!allowed) throw FileNotFoundException(name)
        val f = repo.file(packId, name)
        if (!f.exists()) throw FileNotFoundException(name)
        return f
    }

    override fun getType(uri: Uri): String? = when (matcher.match(uri)) {
        CODE_ALL -> "vnd.android.cursor.dir/vnd.$authority.$METADATA"
        CODE_ONE -> "vnd.android.cursor.item/vnd.$authority.$METADATA"
        CODE_STICKERS -> "vnd.android.cursor.dir/vnd.$authority.$STICKERS"
        CODE_ASSET -> if (uri.lastPathSegment?.endsWith(".png") == true) "image/png" else "image/webp"
        else -> null
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    companion object {
        const val METADATA = "metadata"
        const val STICKERS = "stickers"
        const val STICKERS_ASSET = "stickers_asset"
        private const val CODE_ALL = 1
        private const val CODE_ONE = 2
        private const val CODE_STICKERS = 3
        private const val CODE_ASSET = 4

        const val STICKER_PACK_IDENTIFIER = "sticker_pack_identifier"
        const val STICKER_PACK_NAME = "sticker_pack_name"
        const val STICKER_PACK_PUBLISHER = "sticker_pack_publisher"
        const val STICKER_PACK_ICON = "sticker_pack_icon"
        const val ANDROID_APP_DOWNLOAD_LINK = "android_play_store_link"
        const val IOS_APP_DOWNLOAD_LINK = "ios_app_download_link"
        const val PUBLISHER_EMAIL = "sticker_pack_publisher_email"
        const val PUBLISHER_WEBSITE = "sticker_pack_publisher_website"
        const val PRIVACY_POLICY_WEBSITE = "sticker_pack_privacy_policy"
        const val LICENSE_AGREEMENT_WEBSITE = "sticker_pack_license_agreement"
        const val IMAGE_DATA_VERSION = "image_data_version"
        const val AVOID_CACHE = "whatsapp_will_not_cache_stickers"
        const val ANIMATED_STICKER_PACK = "animated_sticker_pack"
        const val STICKER_FILE_NAME = "sticker_file_name"
        const val STICKER_FILE_EMOJI = "sticker_emoji"
        const val STICKER_ACCESSIBILITY_TEXT = "sticker_accessibility_text"
    }
}
