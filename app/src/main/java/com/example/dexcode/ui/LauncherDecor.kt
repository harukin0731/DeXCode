package com.example.dexcode.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.RadialGradient
import android.graphics.Shader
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
                if (decor.mode != LauncherDecor.Mode.SOLID) drawPattern(canvas, b, accent)
            }
        }
        canvas.restore()
    }

    /**
     * A diagonal sweep from the color to a deeper, hue-shifted tone, two soft glows, a dot grid that
     * fades in toward the right, and a large ">_" watermark at the right edge. Bars only 72dp tall
     * get the same look as the phone hero because every size is relative to the bounds.
     */
    private fun drawPattern(canvas: Canvas, b: Rect, accent: Int) {
        val hsv = FloatArray(3).also { Color.colorToHSV(accent, it) }
        val deep = Color.HSVToColor(floatArrayOf((hsv[0] + 28f) % 360f, minOf(1f, hsv[1] * 1.1f), hsv[2] * .62f))
        paint.shader = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            accent, deep, Shader.TileMode.CLAMP)
        canvas.drawRect(b, paint)
        fun glow(x: Float, y: Float, radius: Float, alpha: Int) {
            paint.shader = RadialGradient(x, y, radius, Color.argb(alpha, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y, radius, paint)
        }
        glow(b.left + b.width() * .18f, b.top.toFloat(), maxOf(b.height() * 1.2f, 140f * density), 46)
        glow(b.right - 90f * density, b.bottom.toFloat(), maxOf(b.height() * 1.4f, 180f * density), 30)
        paint.shader = null
        val step = 18f * density
        var y = b.top + 4f * density
        while (y < b.bottom) {
            var x = b.left + 4f * density
            while (x < b.right) {
                val fade = ((x - b.left) / b.width().coerceAtLeast(1)).coerceIn(0f, 1f)
                paint.color = Color.argb((14 + 50 * fade).toInt(), 255, 255, 255)
                canvas.drawCircle(x, y, 1.6f * density, paint)
                x += step
            }
            y += step
        }
        // The app's ">_" mark, slightly cropped by the right edge; a low bar has no room for it.
        if (b.height() < 140f * density) return
        val unit = b.height() * .8f / 48f
        val left = b.right - 34 * unit
        val top = b.top + b.height() * .5f - 24 * unit
        mark.reset()
        mark.moveTo(left + 14 * unit, top + 14 * unit); mark.lineTo(left + 24 * unit, top + 24 * unit); mark.lineTo(left + 14 * unit, top + 34 * unit)
        mark.moveTo(left + 28 * unit, top + 34 * unit); mark.lineTo(left + 38 * unit, top + 34 * unit)
        stroke.strokeWidth = 4.5f * unit
        canvas.drawPath(mark, stroke)
    }

    private val mark = Path()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = Color.argb(26, 255, 255, 255)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
