package com.example.dexcode.tabs

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.example.dexcode.CodeActivity
import com.example.dexcode.ProjectFilesActivity
import com.example.dexcode.SshCodeActivity
import com.example.dexcode.TerminalActivity

/** What a tab shows. [windowType] is the runtime type string the header and launcher group by. */
enum class TabKind(val windowType: String) {
    WEB_EDITOR("Web editor"),
    SSH_EDITOR("SSH workspace"),
    TERMINAL("SSH terminal"),
    FILES("Project files");

    val editor get() = this == WEB_EDITOR || this == SSH_EDITOR

    companion object {
        val windowTypes = values().map { it.windowType }.toSet()
        fun forType(type: String) = values().firstOrNull { it.windowType == type }
    }
}

/**
 * Everything needed to recreate a tab: in another window (detach), after a drop, or as a new window.
 * The live page itself cannot move between windows, so a moved tab reloads from this.
 */
data class TabSpec(val kind: TabKind, val connectionId: String, val extras: Bundle = Bundle()) {
    fun toBundle() = Bundle().apply {
        putString(ARG_KIND, kind.name)
        putString(CodeActivity.EXTRA_CONNECTION_ID, connectionId)
        putBundle(ARG_EXTRAS, extras)
    }

    val hostClass: Class<out Activity> get() = when (kind) {
        TabKind.WEB_EDITOR -> CodeActivity::class.java
        TabKind.SSH_EDITOR -> SshCodeActivity::class.java
        TabKind.TERMINAL -> TerminalActivity::class.java
        TabKind.FILES -> ProjectFilesActivity::class.java
    }

    /** A new DeX window whose only tab is this one. */
    fun windowIntent(context: Context): Intent = Intent(context, hostClass)
        .putExtras(extras)
        .putExtra(CodeActivity.EXTRA_CONNECTION_ID, connectionId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)

    companion object {
        private const val ARG_KIND = "tab_kind"
        private const val ARG_EXTRAS = "tab_extras"

        fun fromBundle(bundle: Bundle): TabSpec? {
            val kind = bundle.getString(ARG_KIND)?.let { runCatching { TabKind.valueOf(it) }.getOrNull() } ?: return null
            val id = bundle.getString(CodeActivity.EXTRA_CONNECTION_ID) ?: return null
            return TabSpec(kind, id, bundle.getBundle(ARG_EXTRAS) ?: Bundle())
        }

        /** The spec a host window was launched with; host bookkeeping extras are not part of it. */
        fun fromIntent(intent: Intent, kind: TabKind): TabSpec? {
            val id = intent.getStringExtra(CodeActivity.EXTRA_CONNECTION_ID) ?: return null
            val extras = Bundle(intent.extras ?: Bundle()).apply {
                remove(CodeActivity.EXTRA_CONNECTION_ID)
                remove(WorkspaceHostActivity.EXTRA_DETACHED_FROM)
            }
            return TabSpec(kind, id, extras)
        }
    }
}
