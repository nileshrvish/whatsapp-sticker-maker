package com.stickerstudio.app.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

object Exporter {
    private const val FOLDER = "Sticker Studio"

    /** Copies a file to the public gallery (Movies/ or Music/). Returns a human readable location. */
    fun saveToGallery(context: Context, file: File, video: Boolean): String {
        val name = "sticker_" + System.currentTimeMillis() + if (video) ".mp4" else ".m4a"
        if (Build.VERSION.SDK_INT >= 29) {
            val collection = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val dir = (if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC) + "/" + FOLDER
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "audio/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values) ?: error("Could not create gallery entry")
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "$dir/$name"
        } else {
            val dir = File(context.getExternalFilesDir(if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC), FOLDER).apply { mkdirs() }
            val target = File(dir, name)
            file.copyTo(target, true)
            return target.path
        }
    }

    /** Saves a sticker's sound clip to the gallery once; returns where it lives. */
    fun saveSoundClipOnce(context: Context, key: String, file: File): String {
        val prefs = context.getSharedPreferences("exports", Context.MODE_PRIVATE)
        prefs.getString(key, null)?.let { return it }
        val where = saveToGallery(context, file, true)
        prefs.edit().putString(key, where).apply()
        return where
    }

    fun openWhatsApp(context: Context): Boolean {
        val pkg = com.stickerstudio.app.whatsapp.WhatsApp.installedApps(context).firstOrNull() ?: return false
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    fun share(context: Context, file: File, mime: String, targetPackage: String? = null) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (targetPackage != null) setPackage(targetPackage)
        }
        context.startActivity(if (targetPackage != null) intent else Intent.createChooser(intent, "Share"))
    }
}
