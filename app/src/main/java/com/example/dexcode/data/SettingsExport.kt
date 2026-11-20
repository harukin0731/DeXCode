package com.example.dexcode.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Versioned, explicit allowlist: never serializes secure_secrets or WebView profile files. */
object SettingsExport {
    fun build(
        connections: List<Connection>, lastUsedId: String?, developerMode: Boolean,
        knownHosts: String, exportedAt: String = Instant.now().toString(), darkHeader: Boolean = true, mergeTitlebar: Boolean = true, selectionCopy: Boolean = true, terminalSelectionMode: Boolean = false, touchControls: Boolean? = null,
    ): JSONObject = JSONObject()
        .put("format", "DeXCode.settings")
        .put("schemaVersion", 1)
        .put("exportedAt", exportedAt)
        .put("connections", connectionsJson(connections, includeLocalImages = false))
        .put("preferences", JSONObject()
            .put("lastUsedConnectionId", lastUsedId ?: JSONObject.NULL)
            .put("portDeveloperMode", developerMode)
            .put("darkHeader", darkHeader)
            .put("mergeTitlebar", mergeTitlebar)
            .put("selectionCopy", selectionCopy)
            .put("terminalSelectionMode", terminalSelectionMode)
            .put("touchControls", touchControls ?: JSONObject.NULL))
        .put("sshKnownHosts", knownHosts)
        .put("excluded", JSONArray(listOf("savedPasswords", "privateKeyContents", "browserLoginState", "connectionImages")))
        .put("keyReferenceNote", "sshKeyUri is a reference only. Reselect private-key files on another device.")

    /** Also the persistence format; [includeLocalImages] is false for exports because image files stay on the device. */
    fun connectionsJson(connections: List<Connection>, includeLocalImages: Boolean = true): JSONArray = JSONArray().apply {
        connections.forEach { connection ->
            put(JSONObject()
                .put("iconGlyph", connection.iconGlyph)
                .put("iconText", connection.iconText)
                .put("iconColor", connection.iconColor)
                .put("backdropDim", connection.backdropDim)
                .apply {
                    if (includeLocalImages) {
                        put("iconImageVersion", connection.iconImageVersion)
                        put("backdropVersion", connection.backdropVersion)
                    }
                }
                .put("id", connection.id)
                .put("name", connection.name)
                .put("url", connection.url)
                .put("kind", connection.kind.name)
                .put("sshHost", connection.sshHost)
                .put("sshPort", connection.sshPort)
                .put("sshUsername", connection.sshUsername)
                .put("workspacePath", connection.workspacePath)
                .put("remotePort", connection.remotePort)
                .put("sshLocalPort", connection.sshLocalPort)
                .put("sshKeyUri", connection.sshKeyUri ?: "")
                .put("remoteCommandPrefix", connection.remoteCommandPrefix)
                .put("lastUsedAt", connection.lastUsedAt)
                .put("fixedPortBindings", PortBindings.encode(connection.fixedPortBindings)))
        }
    }
}
