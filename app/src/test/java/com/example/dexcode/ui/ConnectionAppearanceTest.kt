package com.example.dexcode.ui

import com.example.dexcode.data.Connection
import com.example.dexcode.data.Kind
import org.junit.Assert.*
import org.junit.Test

class ConnectionAppearanceTest {
    @Test fun automaticIconFollowsTheConnectionKindWithAStableColor() {
        val ssh = ConnectionAppearance.resolve(Connection("a", "A", "", Kind.SSH))
        val web = ConnectionAppearance.resolve(Connection("a", "A", "https://x.test"))
        assertEquals(ConnectionAppearance.Style.GLYPH, ssh.style)
        assertEquals("terminal", ssh.glyph.id)
        assertEquals("globe", web.glyph.id)
        assertEquals(ssh.color, ConnectionAppearance.resolve(Connection("a", "Renamed", "", Kind.SSH)).color)
        assertTrue(ssh.color in ConnectionAppearance.palette.indices)
    }

    @Test fun imageThenLettersThenGlyph() {
        fun resolve(text: String, image: Boolean) = ConnectionAppearance.resolve("id", Kind.SSH, "server", text, 2, image)
        assertEquals(ConnectionAppearance.Style.IMAGE, resolve("HS", true).style)
        assertEquals(ConnectionAppearance.Style.TEXT, resolve("hs", false).style)
        assertEquals("HS", resolve("hs", false).text)
        assertEquals(ConnectionAppearance.Style.GLYPH, resolve("  ", false).style)
        assertEquals("server", resolve("", false).glyph.id)
        assertEquals(2, resolve("", false).color)
    }

    @Test fun unknownGlyphAndColorFallBack() {
        val resolved = ConnectionAppearance.resolve("id", Kind.WEB, "removed-glyph", "", 99, false)
        assertEquals("globe", resolved.glyph.id)
        assertTrue(resolved.color in ConnectionAppearance.palette.indices)
    }

    @Test fun lettersKeepAtMostTwoCodePoints() {
        assertEquals("AB", ConnectionAppearance.normalizeText(" abc "))
        assertEquals("開発", ConnectionAppearance.normalizeText("開発用"))
        // A surrogate pair must not be split in half.
        assertEquals("🚀X", ConnectionAppearance.normalizeText("🚀xy"))
        assertEquals("", ConnectionAppearance.normalizeText(""))
    }

    @Test fun folderLabelNamesTheWorkspaceFolder() {
        fun ssh(path: String) = ConnectionAppearance.folderLabel(Connection("i", "Home", "", Kind.SSH, workspacePath = path))
        fun web(url: String) = ConnectionAppearance.folderLabel(Connection("i", "Web", url))
        assertEquals("app", ssh("~/projects/app/"))
        assertEquals("app", ssh("/srv/app"))
        assertEquals("~", ssh(""))
        assertEquals("~", ssh("~"))
        assertEquals("日本語 dir", web("https://code.test/?folder=%2Fhome%2Fu%2F%E6%97%A5%E6%9C%AC%E8%AA%9E%20dir"))
        assertEquals("code.test", web("https://code.test:8080/"))
        assertEquals("Web", web("not a url"))
    }

    @Test fun glyphIdsAreUniqueAndSignatureTracksVisibleChanges() {
        assertEquals(ConnectionAppearance.glyphs.size, ConnectionAppearance.glyphs.map { it.id }.toSet().size)
        val base = Connection("id", "A", "", Kind.SSH)
        assertNotEquals(ConnectionAppearance.signature(base), ConnectionAppearance.signature(base.copy(iconImageVersion = 5)))
        assertEquals(ConnectionAppearance.signature(base), ConnectionAppearance.signature(base.copy(name = "B", backdropDim = 3)))
    }
}
