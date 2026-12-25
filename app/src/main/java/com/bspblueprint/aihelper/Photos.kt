package com.bspblueprint.aihelper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** The photos in chats, as small copies in the app's own folder. They never leave the phone, and go when their chat is deleted. */
class Photos(private val context: Context) {
    private val dir = File(context.filesDir, "photos").apply { mkdirs() }
    private val shot = File(context.cacheDir, "camera").apply { mkdirs() }.let { File(it, "shot.jpg") }

    fun file(name: String): File = File(dir, name)

    /** Where the camera app puts the picture it takes. */
    fun forCamera(): Uri { shot.delete(); return FileProvider.getUriForFile(context, "${context.packageName}.photos", shot) }
    fun fromCamera(): String? = if (shot.length() > 0) add(Uri.fromFile(shot)).also { shot.delete() } else null

    /** Makes a copy that is as large as the model can make use of, turned the right way up. Its name, or null when it isn't a picture. Slow. */
    fun add(uri: Uri): String? {
        if (Build.VERSION.SDK_INT < 28) return null
        return try {
            val from = if (uri.scheme == "file") ImageDecoder.createSource(File(uri.path!!)) else ImageDecoder.createSource(context.contentResolver, uri)
            val b = ImageDecoder.decodeBitmap(from) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val long = maxOf(info.size.width, info.size.height)
                if (long > LONGEST) d.setTargetSize((info.size.width.toLong() * LONGEST / long).toInt().coerceAtLeast(1), (info.size.height.toLong() * LONGEST / long).toInt().coerceAtLeast(1))
            }
            val name = "${UUID.randomUUID()}.jpg"
            file(name).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            b.recycle()
            name
        } catch (e: Exception) { Log.w("AiHelper", "photo", e); null }
    }

    fun delete(names: List<String>) = names.forEach { file(it).delete() }

    private companion object { const val LONGEST = 1024 }
}
