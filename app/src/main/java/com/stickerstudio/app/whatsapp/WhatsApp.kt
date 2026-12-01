package com.stickerstudio.app.whatsapp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.stickerstudio.app.BuildConfig
import com.stickerstudio.app.data.PackRepository
import com.stickerstudio.app.data.StickerPack
import com.stickerstudio.app.util.Graphemes

object WhatsApp {
    const val CONSUMER = "com.whatsapp"
    const val BUSINESS = "com.whatsapp.w4b"

    // WhatsApp sticker limits
    const val STATIC_MAX_BYTES = 100 * 1024
    const val ANIMATED_MAX_BYTES = 500 * 1024
    const val TRAY_MAX_BYTES = 50 * 1024
    const val MAX_ANIMATION_MS = 10_000
    const val MIN_FRAME_MS = 8
    const val MAX_EMOJIS = 3
    const val A11Y_STATIC_MAX = 125
    const val A11Y_ANIMATED_MAX = 255

    fun label(pkg: String) = if (pkg == BUSINESS) "WhatsApp Business" else "WhatsApp"

    fun installed(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun installedApps(ctx: Context) = listOf(CONSUMER, BUSINESS).filter { installed(ctx, it) }

    fun addPackIntent(pack: StickerPack, pkg: String): Intent =
        Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
            putExtra("sticker_pack_id", pack.id)
            putExtra("sticker_pack_authority", BuildConfig.CONTENT_PROVIDER_AUTHORITY)
            putExtra("sticker_pack_name", pack.name)
            setPackage(pkg)
        }

    /** Asks WhatsApp whether the pack is already added. */
    fun isWhitelisted(ctx: Context, pkg: String, packId: String): Boolean = try {
        val uri = Uri.Builder().scheme("content")
            .authority("$pkg.provider.sticker_whitelist_check")
            .appendPath("is_whitelisted")
            .appendQueryParameter("authority", BuildConfig.CONTENT_PROVIDER_AUTHORITY)
            .appendQueryParameter("identifier", packId)
            .build()
        ctx.contentResolver.query(uri, null, null, null, null)?.use {
            it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow("result")) == 1
        } ?: false
    } catch (e: Exception) {
        false
    }

    /** Mirrors WhatsApp's own validation so users get readable errors before handing off. */
    fun validate(ctx: Context, pack: StickerPack): List<String> {
        val repo = PackRepository.get(ctx)
        val errors = mutableListOf<String>()
        val n = pack.stickers.size
        if (n < PackRepository.MIN_STICKERS) errors += "Add at least ${PackRepository.MIN_STICKERS} stickers (currently $n)."
        if (n > PackRepository.MAX_STICKERS) errors += "A pack can have at most ${PackRepository.MAX_STICKERS} stickers."
        if (pack.name.isBlank() || pack.name.length > 128) errors += "Pack name must be 1–128 characters."
        if (pack.publisher.isBlank() || pack.publisher.length > 128) errors += "Publisher must be 1–128 characters."
        val tray = pack.trayFile?.let { repo.file(pack.id, it) }
        if (tray == null || !tray.exists()) errors += "Pack needs a tray icon."
        else if (tray.length() > TRAY_MAX_BYTES) errors += "Tray icon is larger than 50 KB."
        val limit = if (pack.animated) ANIMATED_MAX_BYTES else STATIC_MAX_BYTES
        pack.stickers.forEachIndexed { i, s ->
            val f = repo.file(pack.id, s.file)
            if (!f.exists()) errors += "Sticker ${i + 1} file is missing."
            else if (f.length() > limit) errors += "Sticker ${i + 1} is ${f.length() / 1024} KB (max ${limit / 1024} KB)."
            val ec = s.emojis.sumOf { Graphemes.count(it) }
            if (ec < 1) errors += "Sticker ${i + 1} needs at least one emoji."
            if (ec > MAX_EMOJIS) errors += "Sticker ${i + 1} has more than $MAX_EMOJIS emojis."
        }
        return errors
    }
}
