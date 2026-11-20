package com.example.dexcode.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.example.dexcode.ui.HeaderBackdrop
import java.io.File

/**
 * Per-connection icon and header images, copied into app-private storage so a picked URI's
 * temporary grant is never needed again. Each import gets a new version (its file name), so an
 * editor that is cancelled can drop its new files while windows keep drawing the saved ones.
 */
object ConnectionImages {
    enum class Slot(val prefix: String, val maxEdge: Int) {
        ICON("icon", 256),
        BACKDROP("backdrop", 2048),
    }

    private fun directory(context: Context, id: String) =
        File(File(context.filesDir, "connections"), id.replace(Regex("[^A-Za-z0-9_-]"), "_"))

    private fun file(context: Context, id: String, slot: Slot, version: Long) =
        File(directory(context, id), "${slot.prefix}-$version.jpg")

    /** Blocking: call off the main thread. Returns the new version, or 0 when the image cannot be used. */
    fun import(context: Context, uri: Uri, id: String, slot: Slot): Long = runCatching {
        var bitmap = decode(context, uri, if (slot == Slot.ICON) slot.maxEdge * 2 else slot.maxEdge) ?: return 0L
        if (slot == Slot.ICON) bitmap = squareIcon(bitmap, slot.maxEdge)
        val version = System.currentTimeMillis()
        val target = file(context, id, slot, version)
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, "${target.name}.tmp")
        try {
            temporary.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) return 0L }
        } finally {
            bitmap.recycle()
        }
        if (!temporary.renameTo(target)) return 0L
        version
    }.getOrDefault(0L)

    private fun squareIcon(source: Bitmap, edge: Int): Bitmap {
        val side = minOf(source.width, source.height)
        val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
        val scaled = if (side > edge) Bitmap.createScaledBitmap(square, edge, edge, true) else square
        if (square !== source) source.recycle()
        if (scaled !== square) square.recycle()
        return scaled
    }

    private fun decode(context: Context, uri: Uri, maxEdge: Int): Bitmap? {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= 28) {
            // ImageDecoder applies EXIF rotation, so camera photos keep their orientation.
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.setTargetSampleSize(HeaderBackdrop.sampleSize(info.size.width, info.size.height, maxEdge))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = HeaderBackdrop.sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    /** Blocking. Header images use RGB_565 to halve memory in every open window. */
    fun load(context: Context, id: String, slot: Slot, version: Long): Bitmap? {
        if (version == 0L) return null
        val source = file(context, id, slot, version)
        if (!source.isFile) return null
        return runCatching {
            BitmapFactory.decodeFile(source.path, BitmapFactory.Options().apply {
                if (slot == Slot.BACKDROP) inPreferredConfig = Bitmap.Config.RGB_565
            })
        }.getOrNull()
    }

    /** Deletes every image of [id] except the given versions (0 keeps nothing for that slot). */
    fun prune(context: Context, id: String, keepIcon: Long, keepBackdrop: Long) {
        val keep = setOfNotNull(
            if (keepIcon != 0L) file(context, id, Slot.ICON, keepIcon).name else null,
            if (keepBackdrop != 0L) file(context, id, Slot.BACKDROP, keepBackdrop).name else null,
        )
        directory(context, id).listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    fun delete(context: Context, id: String) {
        directory(context, id).deleteRecursively()
    }
}
