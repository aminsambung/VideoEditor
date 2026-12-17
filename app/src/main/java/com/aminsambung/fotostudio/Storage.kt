package com.aminsambung.fotostudio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import java.io.File

object Storage {
    fun savePhoto(ctx: Context, bmp: Bitmap, format: String = "jpg", quality: Int = 95): Uri? {
        val mime = when (format) { "png" -> "image/png"; "webp" -> "image/webp"; else -> "image/jpeg" }
        val ext = if (format == "jpg") "jpg" else format
        @Suppress("DEPRECATION")
        val cf = when (format) {
            "png" -> Bitmap.CompressFormat.PNG
            "webp" -> if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
            else -> Bitmap.CompressFormat.JPEG
        }
        val r = ctx.contentResolver
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "FotoStudio_${System.currentTimeMillis()}.$ext")
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FotoStudio")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return null
        r.openOutputStream(uri)?.use { bmp.compress(cf, quality, it) }
        cv.clear()
        cv.put(MediaStore.Images.Media.IS_PENDING, 0)
        r.update(uri, cv, null, null)
        return uri
    }

    fun saveVideo(ctx: Context, file: File): Uri? {
        val r = ctx.contentResolver
        val cv = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "FotoStudio_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/FotoStudio")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: return null
        file.inputStream().use { input ->
            r.openOutputStream(uri)?.use { out -> input.copyTo(out) }
        }
        cv.clear()
        cv.put(MediaStore.Video.Media.IS_PENDING, 0)
        r.update(uri, cv, null, null)
        return uri
    }
}
