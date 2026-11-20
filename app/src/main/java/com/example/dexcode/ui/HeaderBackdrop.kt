package com.example.dexcode.ui

/** Geometry and contrast rules for the optional header image; Android-free so they stay unit-tested. */
object HeaderBackdrop {
    /** Black overlay strength per user level: off, light, medium, strong. */
    private val dimLevels = floatArrayOf(0f, .2f, .35f, .5f)
    const val DEFAULT_DIM = 2
    val dimLevelCount get() = dimLevels.size

    fun dim(level: Int) = dimLevels[level.coerceIn(0, dimLevels.lastIndex)]

    fun dimLabel(level: Int): Int = when (level.coerceIn(0, dimLevels.lastIndex)) {
        0 -> com.example.dexcode.R.string.header_dim_off
        1 -> com.example.dexcode.R.string.header_dim_light
        2 -> com.example.dexcode.R.string.header_dim_medium
        else -> com.example.dexcode.R.string.header_dim_strong
    }

    /**
     * Source rectangle (left, top, right, bottom) that fills a [targetW]x[targetH] strip like centerCrop.
     * The header is a wide, thin strip, so most photos are cropped vertically around their middle.
     */
    fun centerCrop(srcW: Int, srcH: Int, targetW: Int, targetH: Int): IntArray {
        if (srcW <= 0 || srcH <= 0 || targetW <= 0 || targetH <= 0) return intArrayOf(0, 0, srcW.coerceAtLeast(0), srcH.coerceAtLeast(0))
        // Integer cross-multiplication: floating ratios round 120 down to 119 for common sizes.
        return if (srcW.toLong() * targetH > srcH.toLong() * targetW) {
            val width = (srcH.toLong() * targetW / targetH).toInt().coerceIn(1, srcW)
            val left = (srcW - width) / 2
            intArrayOf(left, 0, left + width, srcH)
        } else {
            val height = (srcW.toLong() * targetH / targetW).toInt().coerceIn(1, srcH)
            val top = (srcH - height) / 2
            intArrayOf(0, top, srcW, top + height)
        }
    }

    /** Largest power-of-two decode step that keeps the longer edge at or above [maxEdge]. */
    fun sampleSize(srcW: Int, srcH: Int, maxEdge: Int): Int {
        var sample = 1
        while (maxOf(srcW, srcH) / (sample * 2) >= maxEdge) sample *= 2
        return sample
    }

    /**
     * Over a photo the header always uses white text and white DeX caption buttons: an average-brightness
     * guess picked black for busy images, which then vanished on their dark parts. The dim overlay keeps
     * white readable on bright pictures instead.
     */
    const val IMAGE_USES_LIGHT_INK = true
}
