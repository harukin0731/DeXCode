package com.example.dexcode.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * The window background every tab uses (see docs/tab-layout.md): the header band ([band] pixels from
 * the top, under the DeX caption) shows the connection's picture, center-cropped and dimmed, or the
 * header color; everything below is the content color. The editor header draws the same band.
 */
class HeaderBandDrawable(
    private val image: Bitmap?,
    private val dimLevel: Int,
    private val header: Int,
    private val content: Int,
    private val band: Int,
) : Drawable() {
    private val paint = Paint()
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val source = Rect()
    private val target = RectF()

    override fun draw(canvas: Canvas) {
        val width = bounds.width().toFloat()
        paint.color = content
        canvas.drawRect(0f, 0f, width, bounds.height().toFloat(), paint)
        if (band <= 0) return
        target.set(0f, 0f, width, band.toFloat())
        val picture = image?.takeUnless { it.isRecycled }
        if (picture == null) {
            paint.color = header
            canvas.drawRect(target, paint)
            return
        }
        val crop = HeaderBackdrop.centerCrop(picture.width, picture.height, bounds.width(), band)
        source.set(crop[0], crop[1], crop[2], crop[3])
        canvas.drawBitmap(picture, source, target, imagePaint)
        val dim = HeaderBackdrop.dim(dimLevel)
        if (dim > 0f) {
            paint.color = Color.argb((dim * 255).toInt(), 0, 0, 0)
            canvas.drawRect(target, paint)
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Suppress("DEPRECATION")
    override fun getOpacity() = PixelFormat.OPAQUE
}
