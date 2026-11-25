package com.example.dexcode.util

import android.app.Activity
import android.content.res.Configuration
import android.os.Build

/**
 * Notices when a window moves to another display or another density, as when a DeX monitor is
 * unplugged and the window lands on the phone screen.
 *
 * Activities here handle density and size changes themselves, so a keyboard or window resize keeps
 * the WebView alive. A display change is different: Chromium keeps the display a WebView was
 * created on (its scale and size), and views built with the old density keep their pixel sizes, so
 * the page renders small in a corner. The only reliable fix is to recreate the activity there.
 */
class DisplayWatch(private val activity: Activity) {
    private var displayId = activity.displayIdOrNull() ?: -1
    private var densityDpi = activity.resources.configuration.densityDpi

    /** True (once) when [config] puts the window on another display or density. */
    fun changed(config: Configuration): Boolean {
        val nextDisplay = activity.displayIdOrNull() ?: -1
        val moved = nextDisplay != displayId || config.densityDpi != densityDpi
        displayId = nextDisplay; densityDpi = config.densityDpi
        return moved
    }
}

/** The display this activity's window is on. */
@Suppress("DEPRECATION")
fun Activity.displayIdOrNull(): Int? = runCatching {
    if (Build.VERSION.SDK_INT >= 30) display?.displayId else windowManager.defaultDisplay.displayId
}.getOrNull()
