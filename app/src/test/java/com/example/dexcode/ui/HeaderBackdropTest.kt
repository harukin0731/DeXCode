package com.example.dexcode.ui

import org.junit.Assert.*
import org.junit.Test

class HeaderBackdropTest {
    @Test fun wideStripCropsTheMiddleBandOfALandscapePhoto() {
        // 4000x3000 photo into a 1600x48 header strip.
        val crop = HeaderBackdrop.centerCrop(4000, 3000, 1600, 48)
        assertEquals(0, crop[0]); assertEquals(4000, crop[2])
        val height = crop[3] - crop[1]
        assertEquals(120, height)
        assertEquals((3000 - height) / 2, crop[1])
    }

    @Test fun panoramaWiderThanTheStripCropsTheSides() {
        val crop = HeaderBackdrop.centerCrop(10000, 100, 1000, 50)
        assertEquals(0, crop[1]); assertEquals(100, crop[3])
        assertEquals(2000, crop[2] - crop[0])
        assertEquals(4000, crop[0])
    }

    @Test fun degenerateSizesNeverProduceInvalidRects() {
        assertArrayEquals(intArrayOf(0, 0, 10, 10), HeaderBackdrop.centerCrop(10, 10, 0, 48))
        val crop = HeaderBackdrop.centerCrop(1, 1, 3000, 10)
        assertTrue(crop[2] > crop[0] && crop[3] > crop[1])
    }

    @Test fun sampleSizeKeepsTheLongEdgeAtLeastTheLimit() {
        assertEquals(1, HeaderBackdrop.sampleSize(2048, 1000, 2048))
        assertEquals(2, HeaderBackdrop.sampleSize(4096, 3072, 2048))
        assertEquals(2, HeaderBackdrop.sampleSize(8000, 6000, 2048))
        assertEquals(4, HeaderBackdrop.sampleSize(8192, 6000, 2048))
    }

    @Test fun dimLevelsIncreaseAndAreClamped() {
        for (level in 1 until HeaderBackdrop.dimLevelCount) assertTrue(HeaderBackdrop.dim(level) > HeaderBackdrop.dim(level - 1))
        assertEquals(0f, HeaderBackdrop.dim(-1), 0f)
        assertEquals(HeaderBackdrop.dim(HeaderBackdrop.dimLevelCount - 1), HeaderBackdrop.dim(99), 0f)
    }
}
