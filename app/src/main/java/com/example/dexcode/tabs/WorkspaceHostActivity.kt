package com.example.dexcode.tabs

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import com.example.dexcode.R
import com.example.dexcode.util.displayIdOrNull
import java.lang.ref.WeakReference

/**
 * A DeX window holding tabs. CodeActivity, SshCodeActivity, TerminalActivity and
 * ProjectFilesActivity are thin subclasses: each opens with one tab of its kind, so every existing
 * launch path still works, and more tabs can be added, moved between windows or detached.
 */
abstract class WorkspaceHostActivity : AppCompatActivity() {
    /** The kind of the tab a fresh window of this class opens with. */
    protected abstract val initialKind: TabKind

    private val order = ArrayList<String>()
    var selectedId: String? = null
        private set

    val tabs: List<WorkspaceTab> get() = order.mapNotNull { supportFragmentManager.findFragmentByTag(it) as? WorkspaceTab }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Every tab draws its header band behind the status bar; set it for the window up front so a
        // rebuilt window (after a display change) is edge-to-edge before its restored tabs lay out.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(FrameLayout(this).apply {
            id = R.id.tab_container
            // A tab dropped on a window's content is taken (and ignored), so only a drop outside every
            // window counts as unhandled and opens a new window.
            setOnDragListener { _, event ->
                event.action != android.view.DragEvent.ACTION_DRAG_STARTED ||
                    event.clipDescription?.label == com.example.dexcode.ui.TabStrip.DRAG_LABEL
            }
        })
        TabHosts.register(this)
        displayWatch = com.example.dexcode.util.DisplayWatch(this)
        SessionHistory.windowOpened(this, restored = savedInstanceState != null)
        if (savedInstanceState != null) {
            order += savedInstanceState.getStringArrayList(STATE_ORDER).orEmpty()
                .filter { supportFragmentManager.findFragmentByTag(it) != null }
            savedInstanceState.getString(STATE_SELECTED)?.takeIf { it in order }?.let { select(it) }
                ?: order.firstOrNull()?.let { select(it) }
        }
        if (order.isEmpty()) {
            val spec = TabSpec.fromIntent(intent, initialKind)
            if (spec == null) { finish(); return }
            addTab(spec)
            restoreTabs()
            // A tab dragged out of another window: that window drops its copy once this one exists.
            intent.getStringExtra(EXTRA_DETACHED_FROM)?.let { TabHosts.closeTab(it) }
            // A whole window brought over from another display: the original closes now.
            intent.getIntExtra(EXTRA_MOVED_FROM_TASK, -1).takeIf { it != -1 && it != taskId }?.let { TabHosts.closeWindow(it) }
        }
    }

    /** A window reopened from Recent sessions: its other tabs follow the first one, unselected. */
    private fun restoreTabs() {
        @Suppress("DEPRECATION")
        val more = intent.getParcelableArrayListExtra<Bundle>(EXTRA_RESTORE_TABS) ?: return
        more.mapNotNull(TabSpec::fromBundle).forEach { addTab(it, select = false) }
        order.getOrNull(intent.getIntExtra(EXTRA_RESTORE_SELECTED, 0))?.let { select(it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_SELECT_TAB)?.takeIf { it in order }?.let { select(it) }
    }

    private val pendingTabs = ArrayList<Pair<TabSpec, Int?>>()
    private var pendingSelect: String? = null

    /**
     * Takes a tab moved from another window. A window in the background (stopped, its state saved)
     * cannot change its tabs, so it comes to the front and adds the tab once it is shown.
     */
    fun receiveTab(spec: TabSpec, index: Int? = null) {
        if (!supportFragmentManager.isStateSaved) {
            val id = addTab(spec)
            index?.let { moveTab(id, it) }
            return
        }
        pendingTabs += spec to index
        bringToFront()
    }

    override fun onPostResume() {
        super.onPostResume()
        val waiting = pendingTabs.toList()
        pendingTabs.clear()
        waiting.forEach { (spec, index) -> receiveTab(spec, index) }
        pendingSelect?.takeIf { it in order }?.let { select(it) }
        pendingSelect = null
    }

    fun addTab(spec: TabSpec, select: Boolean = true): String {
        val tab = WorkspaceTab.create(spec)
        val id = tab.requireArguments().getString(WorkspaceTab.ARG_TAB_ID)!!
        supportFragmentManager.beginTransaction().apply {
            setReorderingAllowed(true)
            add(R.id.tab_container, tab, id)
            if (!select) hide(tab).setMaxLifecycle(tab, Lifecycle.State.STARTED)
        }.commitNow()
        order += id
        if (select || selectedId == null) select(id) else TabHosts.changed()
        return id
    }

    /** "+": a speed-dial tab after the current one, offering the current tab's connection first. */
    fun newTab(): String {
        val origin = tabs.firstOrNull { it.tabId == selectedId }?.connectionId?.takeIf { it.isNotEmpty() }
        val at = selectedId?.let { order.indexOf(it) + 1 } ?: order.size
        return addTab(TabSpec.newTab(origin)).also { moveTab(it, at) }
    }

    /** Turns tab [id] (a new tab) into [spec] in the same place. */
    fun replaceTab(id: String, spec: TabSpec) {
        val at = order.indexOf(id)
        if (at < 0) return
        val next = addTab(spec)
        moveTab(next, at)
        closeTab(id)
    }

    fun select(id: String) {
        val target = supportFragmentManager.findFragmentByTag(id) as? WorkspaceTab ?: return
        supportFragmentManager.beginTransaction().apply {
            setReorderingAllowed(true)
            tabs.forEach { tab ->
                if (tab === target) show(tab).setMaxLifecycle(tab, Lifecycle.State.RESUMED)
                else hide(tab).setMaxLifecycle(tab, Lifecycle.State.STARTED)
            }
        }.commitNowAllowingStateLoss() // A background window may switch tabs (window list, moves); only the saved state is behind.
        selectedId = id
        target.view?.requestApplyInsets()
        target.onTabShown()
        TabHosts.changed()
    }

    fun closeTab(id: String) {
        val tab = supportFragmentManager.findFragmentByTag(id) ?: return
        val index = order.indexOf(id)
        order.remove(id)
        if (order.isEmpty()) {
            SessionHistory.windowEmptied(this, taskId)
            finishAndRemoveTask()
            return
        }
        supportFragmentManager.beginTransaction().remove(tab).commitNowAllowingStateLoss()
        if (selectedId == id) select(order[index.coerceAtMost(order.lastIndex)]) else TabHosts.changed()
    }

    /** Opens the tab in a new window (it reloads there) and removes it from this one. */
    fun detachTab(id: String) {
        val tab = tabs.firstOrNull { it.tabId == id } ?: return
        startActivity(tab.spec.windowIntent(this).putExtra(EXTRA_DETACHED_FROM, id))
        if (order.size == 1) { SessionHistory.windowEmptied(this, taskId); finishAndRemoveTask() }
    }

    /** Closes the window with all its tabs, leaving the session (they live on in another window). */
    fun closeMoved() {
        SessionHistory.windowEmptied(this, taskId)
        finishAndRemoveTask()
    }

    fun moveTab(id: String, to: Int) {
        if (id !in order) return
        order.remove(id)
        order.add(to.coerceIn(0, order.size), id)
        TabHosts.changed()
    }

    fun indexOf(id: String) = order.indexOf(id)

    /** Brings this window to the front, optionally switching to one of its tabs. */
    fun bringToFront(tabId: String? = null) {
        // A stopped window switches tabs once it is shown again.
        tabId?.let { if (supportFragmentManager.isStateSaved) pendingSelect = it else select(it) }
        runCatching {
            getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
                @Suppress("DEPRECATION")
                (if (Build.VERSION.SDK_INT >= 29) it.taskInfo.taskId else it.taskInfo.id) == taskId
            }?.moveToFront()
        }
    }

    /**
     * Ctrl+Alt+← / → switch tabs and Ctrl+Alt+W closes one. Handled before the page sees the keys;
     * VS Code itself binds Ctrl+Tab, Ctrl+PageUp/Down and Ctrl+W, so those stay with the editor.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.isCtrlPressed && event.isAltPressed && !event.isShiftPressed) {
            val index = selectedId?.let { order.indexOf(it) } ?: -1
            when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> if (order.size > 1 && index >= 0) {
                    val step = if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                    select(order[(index + step + order.size) % order.size])
                    return true
                }
                android.view.KeyEvent.KEYCODE_W -> if (index >= 0) { closeTab(order[index]); return true }
                android.view.KeyEvent.KEYCODE_T -> { newTab(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private lateinit var displayWatch: com.example.dexcode.util.DisplayWatch

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Unplugging DeX moves the window to the phone screen: rebuild it there (tabs are restored).
        if (::displayWatch.isInitialized && displayWatch.changed(newConfig)) recreate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_ORDER, ArrayList(order))
        outState.putString(STATE_SELECTED, selectedId)
    }

    override fun onDestroy() {
        TabHosts.unregister(this)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_DETACHED_FROM = "detached_from_tab"
        const val EXTRA_MOVED_FROM_TASK = "moved_from_task"
        const val EXTRA_SELECT_TAB = "select_tab"
        const val EXTRA_RESTORE_TABS = "restore_tabs"
        const val EXTRA_RESTORE_SELECTED = "restore_selected"
        private const val STATE_ORDER = "tab_order"
        private const val STATE_SELECTED = "tab_selected"
    }
}

/** The open windows of this process, so tabs can be found, selected and moved across windows. */
object TabHosts {
    private val hosts = mutableListOf<WeakReference<WorkspaceHostActivity>>()
    private val listeners = mutableSetOf<() -> Unit>()

    fun register(host: WorkspaceHostActivity) { hosts += WeakReference(host) }
    fun unregister(host: WorkspaceHostActivity) { hosts.removeAll { it.get() == null || it.get() === host }; changed() }

    fun all(): List<WorkspaceHostActivity> = hosts.mapNotNull { it.get() }.filter { !it.isDestroyed }

    fun hostOf(tabId: String) = all().firstOrNull { host -> host.tabs.any { it.tabId == tabId } }

    fun closeTab(tabId: String) { hostOf(tabId)?.closeTab(tabId) }

    /** Shows a tab wherever it lives; false when it no longer exists. */
    fun focus(tabId: String): Boolean {
        val host = hostOf(tabId) ?: return false
        host.bringToFront(tabId)
        return true
    }

    /** Moves a tab into [target]: it reloads there, and its old copy closes. */
    fun move(tabId: String, target: WorkspaceHostActivity, index: Int? = null) {
        val source = hostOf(tabId) ?: return
        if (source === target) { index?.let { target.moveTab(tabId, it) }; return }
        val spec = source.tabs.first { it.tabId == tabId }.spec
        target.receiveTab(spec, index)
        source.closeTab(tabId)
    }

    fun closeWindow(task: Int) { all().filter { it.taskId == task && !it.isFinishing }.forEach { it.closeMoved() } }

    /** True when [window] is on another display than [viewer], as with a phone window seen from DeX. */
    fun elsewhere(window: WorkspaceHostActivity, viewer: Activity): Boolean {
        val there = window.displayIdOrNull() ?: return false
        return there != (viewer.displayIdOrNull() ?: return false)
    }

    /**
     * Brings [window] to [viewer]'s display. Android does not let an app move a task to another
     * display, so a new window opens here with the same tabs (they reload) and closes the old one
     * once it exists: if it cannot open, nothing is lost.
     */
    fun moveWindowHere(window: WorkspaceHostActivity, viewer: Activity) {
        val tabs = window.tabs
        val specs = tabs.map { it.spec }
        val first = specs.firstOrNull() ?: return
        val intent = first.windowIntent(viewer).apply {
            if (specs.size > 1) putParcelableArrayListExtra(WorkspaceHostActivity.EXTRA_RESTORE_TABS, ArrayList(specs.drop(1).map { it.toBundle() }))
            putExtra(WorkspaceHostActivity.EXTRA_RESTORE_SELECTED, tabs.indexOfFirst { it.tabId == window.selectedId }.coerceAtLeast(0))
            putExtra(WorkspaceHostActivity.EXTRA_MOVED_FROM_TASK, window.taskId)
        }
        val options = viewer.displayIdOrNull()?.let { ActivityOptions.makeBasic().setLaunchDisplayId(it).toBundle() }
        runCatching { viewer.startActivity(intent, options) }.onFailure {
            Toast.makeText(viewer, R.string.header_window_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }
    fun changed() {
        all().firstOrNull()?.let { SessionHistory.update(it.applicationContext) }
        listeners.toList().forEach { it() }
    }
}
