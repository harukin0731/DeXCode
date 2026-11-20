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
     * Draws the band behind [root] and pads it for the system bars. [headerDp] is the height of the
     * title row the picture stays sharp behind; it then fades out over [fadeDp].
     */
    fun install(root: View, padding: Int, headerDp: Int, fadeDp: Int = 96, header: View? = null) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        val caption = header?.let { CaptionHeader(root, it, padding) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            if (caption != null) {
                // The header row sits where the editor's does (in the caption bar on DeX), so switching
                // tabs never moves the tabs.
                val bottom = caption.apply(insets)
                val solid = if (hasImage) bottom else 0
                view.background = BackdropFadeDrawable(image, connection.backdropDim, tint, surface.background,
                    solid + activity.dp(fadeDp) + if (hasImage) 0 else bottom, solid)
                return@setOnApplyWindowInsetsListener WindowInsetsCompat.CONSUMED
            }
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(padding + bars.left, padding + bars.top, padding + bars.right, padding + maxOf(bars.bottom, ime.bottom))
            val solid = if (hasImage) bars.top + padding + activity.dp(headerDp) else 0
            view.background = BackdropFadeDrawable(image, connection.backdropDim, tint, surface.background,
                solid + activity.dp(fadeDp) + if (hasImage) 0 else bars.top + activity.dp(headerDp), solid)
            WindowInsetsCompat.CONSUMED
        }
        root.background = BackdropFadeDrawable(image, connection.backdropDim, tint, surface.background, activity.dp(headerDp + fadeDp))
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
