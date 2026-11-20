package com.example.dexcode.data

data class Connection(
    val id: String,
    val name: String,
    val url: String,
    val kind: Kind = Kind.WEB,
    val sshHost: String = "",
    val sshPort: Int = 22,
    val sshUsername: String = "",
    val workspacePath: String = "",
    val remotePort: Int = 8080,
    /** Stable Android-side port keeps the SSH WebView origin stable across reconnects. */
    val sshLocalPort: Int = 0,
    val sshKeyUri: String? = null,
    val remoteCommandPrefix: String = "",
    val lastUsedAt: Long = 0L,
    val fixedPortBindings: Map<Int, Int> = emptyMap(),
    /** Icon: a catalog glyph id, or 1–2 letters; blank for the automatic kind glyph. */
    val iconGlyph: String = "",
    val iconText: String = "",
    /** Palette index, or -1 for a stable color derived from the id. */
    val iconColor: Int = -1,
    /** App-private image versions (0 = none). Local to this device: never exported. */
    val iconImageVersion: Long = 0L,
    val backdropVersion: Long = 0L,
    /** Overlay level over the header image, see HeaderBackdrop. */
    val backdropDim: Int = 2,
)

enum class Kind {
    WEB,
    SSH,
}
