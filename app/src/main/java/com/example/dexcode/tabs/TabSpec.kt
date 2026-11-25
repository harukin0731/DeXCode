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
    FILES("Project files"),
    /** The speed dial "+" opens: it turns into whatever is picked on it. */
    NEW_TAB("New tab");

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
        TabKind.NEW_TAB -> com.example.dexcode.NewTabActivity::class.java
    }

    /** A new DeX window whose only tab is this one. */
    fun windowIntent(context: Context): Intent = Intent(context, hostClass)
        .putExtras(extras)
        .putExtra(CodeActivity.EXTRA_CONNECTION_ID, connectionId)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)

    companion object {
        private const val ARG_KIND = "tab_kind"
        private const val ARG_EXTRAS = "tab_extras"
        /** On a new tab: the connection of the tab it was opened from, offered first. */
        const val EXTRA_ORIGIN = "new_tab_origin"

        /** A speed-dial tab; [origin] is the connection the user was working with, if any. */
        fun newTab(origin: String? = null) = TabSpec(TabKind.NEW_TAB, "", Bundle().apply { origin?.let { putString(EXTRA_ORIGIN, it) } })

        fun fromBundle(bundle: Bundle): TabSpec? {
            val kind = bundle.getString(ARG_KIND)?.let { runCatching { TabKind.valueOf(it) }.getOrNull() } ?: return null
            val id = bundle.getString(CodeActivity.EXTRA_CONNECTION_ID) ?: return null
            return TabSpec(kind, id, bundle.getBundle(ARG_EXTRAS) ?: Bundle())
        }

        /** The spec a host window was launched with; host bookkeeping extras are not part of it. */
        fun fromIntent(intent: Intent, kind: TabKind): TabSpec? {
            val id = intent.getStringExtra(CodeActivity.EXTRA_CONNECTION_ID) ?: if (kind == TabKind.NEW_TAB) "" else return null
            val extras = Bundle(intent.extras ?: Bundle()).apply {
                remove(CodeActivity.EXTRA_CONNECTION_ID)
                remove(WorkspaceHostActivity.EXTRA_DETACHED_FROM)
                remove(WorkspaceHostActivity.EXTRA_MOVED_FROM_TASK)
                remove(WorkspaceHostActivity.EXTRA_RESTORE_TABS)
                remove(WorkspaceHostActivity.EXTRA_RESTORE_SELECTED)
            }
            return TabSpec(kind, id, extras)
        }
    }
}
