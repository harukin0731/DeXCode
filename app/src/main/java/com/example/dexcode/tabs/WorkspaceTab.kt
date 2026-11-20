package com.example.dexcode.tabs

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.example.dexcode.data.ConnectionStore
import com.example.dexcode.runtime.RuntimeState
import com.example.dexcode.runtime.RuntimeWindow
import java.util.UUID

/**
 * One tab of a [WorkspaceHostActivity]: an editor, a terminal or the file manager. Hidden tabs keep
 * running (their pages and SSH sessions stay connected); only the selected one is shown.
 *
 * Each tab is its own runtime "window" (keyed by [tabId], tagged with the host's task), so the
 * header and the launcher list tabs and windows from one place.
 */
abstract class WorkspaceTab : Fragment() {
    val tabId: String get() = requireArguments().getString(ARG_TAB_ID)!!
    val spec: TabSpec get() = TabSpec.fromBundle(requireArguments())!!
    val connectionId: String get() = spec.connectionId

    /** The launch extras of this tab, like an Activity's intent extras. */
    val extras: Bundle get() = spec.extras

    /** An Activity-like intent view of [extras], so code moved from Activities reads the same. */
    val intent: Intent get() = Intent().putExtras(extras).putExtra(com.example.dexcode.CodeActivity.EXTRA_CONNECTION_ID, connectionId)

    val host: WorkspaceHostActivity get() = requireActivity() as WorkspaceHostActivity
    val activityContext: AppCompatActivity get() = requireActivity() as AppCompatActivity
    val isSelectedTab get() = isAdded && host.selectedId == tabId

    private val backCallbacks = mutableListOf<OnBackPressedCallback>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val title = if (spec.kind == TabKind.NEW_TAB) getString(com.example.dexcode.R.string.tab_new)
            else ConnectionStore(requireContext()).get(connectionId)?.name ?: spec.kind.windowType
        RuntimeState.store.putWindow(RuntimeWindow(tabId, requireActivity().taskId, title, spec.kind.windowType, connectionId))
        // Back closes only this tab, never the whole window with its other tabs. Subclasses register
        // their own handlers after this one (page history, popups), which take precedence.
        onBack { finish() }
    }

    override fun onDestroy() {
        RuntimeState.store.removeWindow(tabId)
        super.onDestroy()
    }

    /** Back is handled by the selected tab only. */
    protected fun onBack(handler: () -> Unit) {
        val callback = object : OnBackPressedCallback(!isHidden) {
            override fun handleOnBackPressed() = handler()
        }
        backCallbacks += callback
        requireActivity().onBackPressedDispatcher.addCallback(this, callback)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        backCallbacks.forEach { it.isEnabled = !hidden }
        RuntimeState.store.updateWindow(tabId, visibility = if (hidden) "Hidden" else "Active")
        if (hidden) onTabHidden()
    }

    /** Called by the host after this tab became the visible one (also for the first tab). */
    open fun onTabShown() {}
    open fun onTabHidden() {}

    /** Reports this tab's state (shown as the dot on its tab and in the launcher). */
    fun phase(value: String) = RuntimeState.store.updateWindow(tabId, phase = value)

    /** Closes this tab; the window closes with its last tab. */
    fun finish() = host.closeTab(tabId)

    fun runOnUiThread(action: () -> Unit) { activity?.runOnUiThread { if (isAdded) action() } }

    val isDestroyedOrDetached get() = !isAdded || activity == null || requireActivity().isDestroyed

    companion object {
        const val ARG_TAB_ID = "tab_id"

        fun create(spec: TabSpec, id: String = UUID.randomUUID().toString()): WorkspaceTab = when (spec.kind) {
            TabKind.WEB_EDITOR -> com.example.dexcode.CodeTab()
            TabKind.SSH_EDITOR -> com.example.dexcode.SshCodeTab()
            TabKind.TERMINAL -> com.example.dexcode.TerminalTab()
            TabKind.FILES -> com.example.dexcode.FilesTab()
            TabKind.NEW_TAB -> com.example.dexcode.NewTabTab()
        }.apply { arguments = spec.toBundle().apply { putString(ARG_TAB_ID, id) } }
    }
}

/** Context helper for code moved out of Activities. */
val WorkspaceTab.ctx: Context get() = requireContext()
