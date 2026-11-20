package com.example.dexcode.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import androidx.core.graphics.PathParser

/** A rounded connection tile: picked image, 1–2 letters, or a stroke glyph on a palette color. */
class ConnectionIconDrawable(
    private val appearance: ConnectionAppearance.Resolved,
    private val image: Bitmap?,
    private val size: Int,
) : Drawable() {
    private val colors = ConnectionAppearance.palette[appearance.color]
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.second }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = colors.first
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colors.first; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
    }
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glyph: Path = runCatching { PathParser.createPathFromPathData(appearance.glyph.path) }.getOrDefault(Path())
    private val scaled = Path()
    private val box = RectF()
    private val matrix = Matrix()

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        box.set(bounds)
        val radius = box.width() * .28f
        val picture = image?.takeIf { !it.isRecycled && appearance.style == ConnectionAppearance.Style.IMAGE }
        if (picture != null) {
            val shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val side = minOf(picture.width, picture.height).toFloat()
            matrix.setScale(box.width() / side, box.height() / side)
            matrix.preTranslate(-(picture.width - side) / 2f, -(picture.height - side) / 2f)
            matrix.postTranslate(box.left, box.top)
            shader.setLocalMatrix(matrix)
            imagePaint.shader = shader
            canvas.drawRoundRect(box, radius, radius, imagePaint)
            return
        }
        canvas.drawRoundRect(box, radius, radius, fill)
        if (appearance.style == ConnectionAppearance.Style.TEXT) {
            text.textSize = box.height() * if (appearance.text.codePointCount(0, appearance.text.length) > 1) .38f else .48f
            val baseline = box.centerY() - (text.descent() + text.ascent()) / 2f
            canvas.drawText(appearance.text, box.centerX(), baseline, text)
            return
        }
        // 24-unit glyph scaled to ~58% of the tile.
        val scale = box.width() * .58f / 24f
        matrix.setScale(scale, scale)
        matrix.postTranslate(box.centerX() - 12f * scale, box.centerY() - 12f * scale)
        glyph.transform(matrix, scaled)
        stroke.strokeWidth = 2f * scale
        canvas.drawPath(scaled, stroke)
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) { fill.alpha = alpha; stroke.alpha = alpha; text.alpha = alpha; imagePaint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    /** Renders to a bitmap, e.g. for the task description shown by recents and DeX. */
    fun toBitmap(): Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
        setBounds(0, 0, size, size)
        draw(Canvas(it))
    }
}
