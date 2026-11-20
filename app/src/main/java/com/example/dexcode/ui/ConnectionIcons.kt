package com.example.dexcode.ui

import android.content.Context
import android.graphics.Bitmap
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionImages
import com.example.dexcode.util.dp

/** Connection icon drawables for tab strips, with picture icons decoded once per version. */
object ConnectionIcons {
    private val images = mutableMapOf<String, Bitmap?>()

    fun drawable(context: Context, connection: Connection, sizeDp: Int): ConnectionIconDrawable {
        val image = if (connection.iconImageVersion == 0L) null else synchronized(images) {
            images.getOrPut("${connection.id}|${connection.iconImageVersion}") {
                ConnectionImages.load(context.applicationContext, connection.id, ConnectionImages.Slot.ICON, connection.iconImageVersion)
            }
        }
        return ConnectionIconDrawable(ConnectionAppearance.resolve(connection), image, context.dp(sizeDp))
    }
}
