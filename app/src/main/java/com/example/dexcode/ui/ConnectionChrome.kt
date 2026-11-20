package com.example.dexcode.ui

import android.app.Activity
import android.app.ActivityManager
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.WindowInsetsController
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionImages
import com.example.dexcode.util.dp

/**
 * Gives a non-editor window (files, terminal) the same identity as the connection's editor: its header
 * picture or icon color behind the top, drawn edge to edge under a transparent DeX caption bar, and its
 * icon in the task switcher.
 */
class ConnectionChrome(
    private val activity: Activity,
    val connection: Connection,
    val surface: AppSurface,
) {
    private val image = ConnectionImages.load(activity.applicationContext, connection.id, ConnectionImages.Slot.BACKDROP, connection.backdropVersion)
    private val iconImage = ConnectionImages.load(activity.applicationContext, connection.id, ConnectionImages.Slot.ICON, connection.iconImageVersion)

    val hasImage get() = image != null

    /** Text and icons drawn over the top band: white over a picture, the theme colors otherwise. */
    val ink get() = if (hasImage) Color.WHITE else surface.ink
    val muted get() = if (hasImage) Color.argb(225, 255, 255, 255) else surface.muted
    val accent get() = if (hasImage) Color.WHITE else surface.accent

    val tint: Int get() {
        val color = ConnectionAppearance.palette[ConnectionAppearance.resolve(connection).color].first
        return if (surface.dark) Color.rgb((Color.red(color) + 255) / 2, (Color.green(color) + 255) / 2, (Color.blue(color) + 255) / 2) else color
    }

    fun icon(sizeDp: Int) = ConnectionIconDrawable(ConnectionAppearance.resolve(connection), iconImage, activity.dp(sizeDp))

    /**
     * Lays out a tab's window as every tab does (docs/tab-layout.md): [header] in the 48dp band (in the
     * DeX caption bar where it fits), the picture or header color behind that band only, and the
     * content color below. [padding] insets the content only; the header row has its own.
     */
    fun install(root: View, header: View, padding: Int = 0) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        val caption = CaptionHeader(root, header, padding)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val band = caption.apply(insets)
            view.background = HeaderBandDrawable(image, connection.backdropDim, surface.chrome, surface.background, band)
            WindowInsetsCompat.CONSUMED
        }
        root.background = HeaderBandDrawable(image, connection.backdropDim, surface.chrome, surface.background, activity.dp(48))
        applyWindow()
        ViewCompat.requestApplyInsets(root)
    }

    /** Window-wide colors (status and caption bars); a tab re-applies them whenever it is shown. */
    fun applyWindow() {
        val light = !hasImage && !surface.dark
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = !surface.dark
        }
        if (Build.VERSION.SDK_INT >= 35) {
            val mask = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
            activity.window.insetsController?.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or
                if (light) WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS else 0, mask)
        }
    }

    fun setTaskDescription(label: String) {
        // The Builder only accepts icon resources; the bitmap constructor is the one way to pass a drawn icon.
        @Suppress("DEPRECATION")
        activity.setTaskDescription(ActivityManager.TaskDescription(label, icon(48).toBitmap()))
    }
}
