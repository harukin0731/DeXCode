package com.example.dexcode.ui

import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.HorizontalScrollView
import androidx.core.view.WindowInsetsCompat
import com.example.dexcode.util.dp

/**
 * Lays out a tab's header row the way the editor's header is laid out, so every tab of a window
 * keeps its tabs at the same height: 48dp, and on DeX inside the caption bar, between the window
 * buttons (the same rule as WorkspaceHeader.configureCaption). [padding] is the root's own inset
 * around everything else.
 */
class CaptionHeader(private val root: View, private val header: View, private val padding: Int) {
    var integrated = false
        private set

    init {
        root.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (r - l != oldR - oldL) root.requestApplyInsets()
        }
        // Tabs come and go in the header; the exclusions follow its controls.
        header.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateExclusions() }
    }

    /** Pads [root] for the system bars, places the header and returns its bottom edge within [root]. */
    fun apply(insets: WindowInsetsCompat): Int {
        val context = root.context
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        var captionTop = 0
        var gap: IntRange? = null
        if (Build.VERSION.SDK_INT >= 35) insets.toWindowInsets()?.let { platform ->
            captionTop = platform.getInsets(WindowInsets.Type.captionBar()).top
            val rects = platform.getBoundingRects(WindowInsets.Type.captionBar()).filter { it.top < captionTop && it.bottom > 0 }
            // Missing bounds on older DeX builds must never put controls under the window buttons.
            if (rects.isNotEmpty()) gap = CaptionSpace.widestGap(root.width, rects.map { it.left to it.right })
        }
        val space = gap
        integrated = captionTop > 0 && space != null && space.last - space.first + 1 >= context.dp(360)
        val top = if (integrated) maxOf(0, bars.top - captionTop) else bars.top
        val height = if (integrated) maxOf(context.dp(48), captionTop) else context.dp(48)
        val left = if (integrated) maxOf(0, space!!.first - bars.left - padding) else 0
        val right = if (integrated) maxOf(0, root.width - space!!.last - 1 - bars.right - padding) else 0
        root.setPadding(padding + bars.left, top, padding + bars.right, padding + maxOf(bars.bottom, ime.bottom))
        (header.layoutParams as? ViewGroup.MarginLayoutParams)?.let { params ->
            if (params.height != height || params.leftMargin != left || params.rightMargin != right) {
                params.height = height; params.leftMargin = left; params.rightMargin = right
                header.layoutParams = params
            }
        }
        root.post { updateExclusions() }
        return top + height
    }

    /** In the caption bar, the header's controls must get taps instead of starting a window drag. */
    private fun updateExclusions() {
        if (Build.VERSION.SDK_INT < 35) return
        val rects = mutableListOf<Rect>()
        val origin = Point()
        if (integrated && root.getGlobalVisibleRect(Rect(), origin)) {
            fun visit(view: View) {
                if (view.visibility != View.VISIBLE) return
                if (view.isClickable || view is HorizontalScrollView) {
                    val rect = Rect()
                    if (view.getGlobalVisibleRect(rect)) { rect.offset(-origin.x, -origin.y); rects += rect }
                } else if (view is ViewGroup) {
                    for (index in 0 until view.childCount) visit(view.getChildAt(index))
                }
            }
            visit(header)
        }
        root.systemGestureExclusionRects = rects
    }
}
