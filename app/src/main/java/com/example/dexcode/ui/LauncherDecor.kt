package com.example.dexcode.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** The launcher's decorated top area: none, a solid color, a dot pattern, or a picture. */
data class LauncherDecor(
    val mode: Mode = Mode.PATTERN,
    val color: Int = 0,
    val imageVersion: Long = 0L,
    val dim: Int = HeaderBackdrop.DEFAULT_DIM,
    val statusIcons: StatusIcons = StatusIcons.AUTO,
    val collapse: Boolean = true,
) {
    enum class Mode { IMAGE, PATTERN, SOLID, NONE }
    enum class StatusIcons { AUTO, LIGHT, DARK }

    /** Text and icons on the decoration are white unless the plain background is used. */
    val lightInk get() = mode != Mode.NONE

    /** True when the status bar should draw dark icons (Android's "light status bar"). */
    fun darkStatusIcons(surfaceDark: Boolean) = when (statusIcons) {
        StatusIcons.LIGHT -> false
        StatusIcons.DARK -> true
        StatusIcons.AUTO -> if (mode == Mode.NONE) !surfaceDark else false
    }

    companion object {
        /** Image files live with the connection images under a reserved owner id. */
        const val IMAGE_OWNER = "_launcher"
        val colors = listOf(0xFF3B5BDB, 0xFF0F766E, 0xFF6D28D9, 0xFFC2410C, 0xFF1E2533).map { it.toInt() }

        fun load(context: Context): LauncherDecor {
            val p = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
            return LauncherDecor(
                runCatching { Mode.valueOf(p.getString("mode", Mode.PATTERN.name)!!) }.getOrDefault(Mode.PATTERN),
                p.getInt("color", 0).coerceIn(0, colors.lastIndex),
                p.getLong("image", 0L),
                p.getInt("dim", HeaderBackdrop.DEFAULT_DIM),
                runCatching { StatusIcons.valueOf(p.getString("status_icons", StatusIcons.AUTO.name)!!) }.getOrDefault(StatusIcons.AUTO),
                p.getBoolean("collapse", true),
            )
        }

        fun save(context: Context, decor: LauncherDecor) {
            context.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit()
                .putString("mode", decor.mode.name).putInt("color", decor.color).putLong("image", decor.imageVersion)
                .putInt("dim", decor.dim).putString("status_icons", decor.statusIcons.name).putBoolean("collapse", decor.collapse)
                .apply()
        }
    }
}

/** Paints a [LauncherDecor]; [bottomRadius] rounds the lower corners of the phone hero. */
class LauncherDecorDrawable(
    private val decor: LauncherDecor,
    private val image: Bitmap?,
    private val plain: Int,
    private val density: Float,
    private val bottomRadius: Float = 0f,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clip = Path()
    private val source = Rect()
    private val target = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        canvas.save()
        if (bottomRadius > 0f) {
            clip.reset()
            target.set(b)
            clip.addRoundRect(target, floatArrayOf(0f, 0f, 0f, 0f, bottomRadius, bottomRadius, bottomRadius, bottomRadius), Path.Direction.CW)
            canvas.clipPath(clip)
        }
        val accent = LauncherDecor.colors[decor.color]
        val picture = image?.takeIf { !it.isRecycled }
        when {
            decor.mode == LauncherDecor.Mode.NONE -> canvas.drawColor(plain)
            decor.mode == LauncherDecor.Mode.IMAGE && picture != null -> {
                val crop = HeaderBackdrop.centerCrop(picture.width, picture.height, b.width(), b.height())
                source.set(crop[0], crop[1], crop[2], crop[3])
                target.set(b)
                canvas.drawBitmap(picture, source, target, imagePaint)
                val dim = HeaderBackdrop.dim(decor.dim)
                if (dim > 0f) canvas.drawColor(Color.argb((dim * 255).toInt(), 0, 0, 0))
            }
            else -> {
                // Pattern, solid, or an image mode whose picture is missing.
                canvas.drawColor(accent)
                if (decor.mode != LauncherDecor.Mode.SOLID) {
                    val step = 18f * density
                    paint.color = Color.argb(56, 255, 255, 255)
                    var y = b.top + 4f * density
                    while (y < b.bottom) {
                        var x = b.left + 4f * density
                        while (x < b.right) { canvas.drawCircle(x, y, 1.6f * density, paint); x += step }
                        y += step
                    }
                    paint.color = Color.argb(20, 255, 255, 255)
                    canvas.drawCircle(b.right - 50f * density, b.top + 40f * density, 120f * density, paint)
                }
            }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
