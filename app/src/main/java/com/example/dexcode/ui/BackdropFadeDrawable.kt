package com.example.dexcode.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * A connection's header picture laid over the top of a screen and faded into [background] below it.
 * Without a picture the connection's icon color is used as a soft wash, so every screen of a
 * connection keeps its identity color.
 *
 * [solid] pixels at the top keep the full picture (for a caption bar or a title drawn over it); below
 * that it fades out until [height]. [cover] veils the picture at the top (0 shows it fully).
 */
class BackdropFadeDrawable(
    private val image: Bitmap?,
    private val dimLevel: Int,
    private val tint: Int,
    private val background: Int,
    private val height: Int,
    private val solid: Int = 0,
    private val cover: Float = 0f,
) : Drawable() {
    private val paint = Paint()
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val source = Rect()
    private val target = RectF()

    val hasImage get() = image != null && !image.isRecycled

    override fun draw(canvas: Canvas) {
        val width = bounds.width()
        val band = minOf(height, bounds.height())
        paint.shader = null
        paint.color = background
        canvas.drawRect(bounds, paint)
        if (width <= 0 || band <= 0) return
        target.set(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), (bounds.top + band).toFloat())
        val picture = image?.takeUnless { it.isRecycled }
        if (picture != null) {
            val crop = HeaderBackdrop.centerCrop(picture.width, picture.height, width, band)
            source.set(crop[0], crop[1], crop[2], crop[3])
            canvas.drawBitmap(picture, source, target, imagePaint)
            val dim = HeaderBackdrop.dim(dimLevel)
            if (dim > 0f) {
                paint.color = Color.argb((dim * 255).toInt(), 0, 0, 0)
                canvas.drawRect(target, paint)
            }
        }
        val top = bounds.top.toFloat()
        val start = top + solid.coerceIn(0, band)
        paint.color = Color.BLACK // a shader is multiplied by the paint alpha, which the dim overlay lowered
        paint.shader = if (picture != null) {
            // Veil the picture with the screen color: light at the top, opaque where the content starts.
            val veil = Color.argb((cover.coerceIn(0f, 1f) * 255).toInt(), Color.red(background), Color.green(background), Color.blue(background))
            LinearGradient(0f, start, 0f, top + band, intArrayOf(veil, withAlpha(background, 190), background),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        } else {
            LinearGradient(0f, top, 0f, top + band, intArrayOf(withAlpha(tint, 70), withAlpha(tint, 28), withAlpha(tint, 0)),
                floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        }
        if (picture != null && start > top) {
            // The solid band keeps the picture as is; only the area below it fades.
            canvas.drawRect(target.left, start, target.right, target.bottom, paint)
        } else canvas.drawRect(target, paint)
        paint.shader = null
    }

    private fun withAlpha(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Suppress("DEPRECATION")
    override fun getOpacity() = PixelFormat.OPAQUE
}
