package com.example.dexcode.ui

import com.example.dexcode.data.Connection
import com.example.dexcode.data.Kind

/** Per-connection icon rules; Android-free so the resolution order stays unit-tested. */
object ConnectionAppearance {
    /** A 24x24 stroke glyph in SVG path syntax (drawn with round caps and joins). */
    class Glyph(val id: String, val path: String)

    val glyphs = listOf(
        Glyph("terminal", "M4 5h16v14H4z M8 10l3 2-3 2 M13 15h3"),
        Glyph("server", "M4 4h16v6H4z M4 14h16v6H4z M8 7h.01 M8 17h.01"),
        Glyph("globe", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z M3 12h18 M12 3c3 3 3 15 0 18 M12 3c-3 3-3 15 0 18"),
        Glyph("cloud", "M7 18h10a4 4 0 0 0 0-8a6 6 0 0 0-11.5 1.5A3.5 3.5 0 0 0 7 18z"),
        Glyph("cpu", "M7 7h10v10H7z M10 10h4v4h-4z M9 3v4 M15 3v4 M9 17v4 M15 17v4 M3 9h4 M3 15h4 M17 9h4 M17 15h4"),
        Glyph("database", "M4 6c0-2 16-2 16 0v12c0 2-16 2-16 0z M4 6c0 2 16 2 16 0 M4 12c0 2 16 2 16 0"),
        Glyph("home", "M3 11l9-7 9 7 M5 10v10h14V10 M10 20v-6h4v6"),
        Glyph("laptop", "M5 5h14v10H5z M2 19h20"),
        Glyph("box", "M12 3l8 4.5v9L12 21l-8-4.5v-9z M4 7.5l8 4.5 8-4.5 M12 12v9"),
        Glyph("flask", "M9 3h6 M10 3v6l-5 9a2 2 0 0 0 2 3h10a2 2 0 0 0 2-3l-5-9V3 M7 15h10"),
        Glyph("branch", "M6 3v12 M6 15a3 3 0 1 0 0 6a3 3 0 1 0 0-6z M18 3a3 3 0 1 0 0 6a3 3 0 1 0 0-6z M18 9a9 9 0 0 1-9 9"),
        Glyph("bolt", "M13 2L4 14h7l-1 8 9-12h-7z"),
    )

    /** Foreground and tile background (ARGB). Every pair keeps at least 4.5:1 contrast. */
    val palette: List<Pair<Int, Int>> = listOf(
        0xFF3B5BDB to 0xFFE7ECFC, // blue
        0xFF0F766E to 0xFFD9F0EC, // teal
        0xFF9A3412 to 0xFFFBE6DA, // orange
        0xFF6D28D9 to 0xFFEDE5FD, // purple
        0xFFBE185D to 0xFFFBE3EE, // pink
        0xFF1F7A4D to 0xFFE3F3EA, // green
        0xFF334155 to 0xFFE5E8EE, // slate
        0xFF854D0E to 0xFFFBEFD0, // amber
    ).map { (fg, bg) -> fg.toInt() to bg.toInt() }

    enum class Style { GLYPH, TEXT, IMAGE }

    data class Resolved(val style: Style, val glyph: Glyph, val text: String, val color: Int)

    fun defaultGlyph(kind: Kind): Glyph = glyph(if (kind == Kind.SSH) "terminal" else "globe")!!

    fun glyph(id: String): Glyph? = glyphs.firstOrNull { it.id == id }

    /** Image wins, then letters, then the chosen glyph, then the connection kind's glyph. */
    fun resolve(id: String, kind: Kind, iconGlyph: String, iconText: String, iconColor: Int, hasImage: Boolean): Resolved {
        val text = normalizeText(iconText)
        val color = if (iconColor in palette.indices) iconColor else Math.floorMod(id.hashCode(), palette.size)
        val style = when {
            hasImage -> Style.IMAGE
            text.isNotEmpty() -> Style.TEXT
            else -> Style.GLYPH
        }
        return Resolved(style, glyph(iconGlyph) ?: defaultGlyph(kind), text, color)
    }

    fun resolve(connection: Connection) = resolve(connection.id, connection.kind, connection.iconGlyph,
        connection.iconText, connection.iconColor, connection.iconImageVersion != 0L)

    /** At most two characters (code points, so emoji and CJK are not split) in upper case. */
    fun normalizeText(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return ""
        val end = trimmed.offsetByCodePoints(0, minOf(2, trimmed.codePointCount(0, trimmed.length)))
        return trimmed.substring(0, end).uppercase()
    }

    /** The folder a workspace tab names first: the SSH path's last segment, or a web URL's folder/host. */
    fun folderLabel(connection: Connection): String {
        if (connection.kind == Kind.SSH) {
            val path = connection.workspacePath.trim().trimEnd('/')
            return path.substringAfterLast('/').ifBlank { if (path.isBlank()) "~" else path }
        }
        val uri = runCatching { java.net.URI(connection.url.trim()) }.getOrNull() ?: return connection.name
        val folder = uri.rawQuery.orEmpty().split('&')
            .firstOrNull { it.startsWith("folder=") || it.startsWith("workspace=") }
            ?.substringAfter('=')
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.trimEnd('/')?.substringAfterLast('/')
        return folder?.takeIf { it.isNotBlank() } ?: uri.host ?: connection.name
    }

    /** Changes whenever anything visible about the icon changes; used to refresh cached drawables. */
    fun signature(connection: Connection) = listOf(connection.id, connection.kind, connection.iconGlyph, connection.iconText,
        connection.iconColor, connection.iconImageVersion).joinToString("|")
}
