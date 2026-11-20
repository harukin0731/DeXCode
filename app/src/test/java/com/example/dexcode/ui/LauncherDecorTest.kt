package com.example.dexcode.ui

import com.example.dexcode.ui.LauncherDecor.Mode
import com.example.dexcode.ui.LauncherDecor.StatusIcons
import org.junit.Assert.*
import org.junit.Test

class LauncherDecorTest {
    @Test fun decoratedTopsUseWhiteTextAndStatusIconsByDefault() {
        for (mode in listOf(Mode.IMAGE, Mode.PATTERN, Mode.SOLID)) {
            val decor = LauncherDecor(mode = mode)
            assertTrue(decor.lightInk)
            assertFalse("white status icons over $mode", decor.darkStatusIcons(surfaceDark = false))
            assertFalse(decor.darkStatusIcons(surfaceDark = true))
        }
    }

    @Test fun plainTopFollowsTheTheme() {
        val plain = LauncherDecor(mode = Mode.NONE)
        assertFalse(plain.lightInk)
        assertTrue(plain.darkStatusIcons(surfaceDark = false))
        assertFalse(plain.darkStatusIcons(surfaceDark = true))
    }

    @Test fun explicitStatusIconChoiceWins() {
        assertTrue(LauncherDecor(mode = Mode.IMAGE, statusIcons = StatusIcons.DARK).darkStatusIcons(true))
        assertFalse(LauncherDecor(mode = Mode.NONE, statusIcons = StatusIcons.LIGHT).darkStatusIcons(false))
    }

    @Test fun everyColorIndexIsValidByDefault() {
        assertTrue(LauncherDecor().color in LauncherDecor.colors.indices)
        assertEquals(5, LauncherDecor.colors.size)
    }
}
