package com.example.dexcode.ui

import android.app.ActivityManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.dexcode.MainActivity
import com.example.dexcode.R
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionStore
import com.example.dexcode.runtime.RuntimeState
import com.example.dexcode.tabs.TabHosts
import com.example.dexcode.tabs.TabKind
import com.example.dexcode.tabs.TabSpec
import com.example.dexcode.tabs.WorkspaceHostActivity
import com.example.dexcode.tabs.WorkspaceTab
import com.example.dexcode.util.dp

/**
 * The header row of every non-editor tab, built to the same layout as the editor's WorkspaceHeader
 * (docs/tab-layout.md), so switching tabs never moves or restyles the header:
 *
 *   [Connections] [tabs ............] [All windows] [+]  [tab actions] [state pill] [⋯]
 *
 * Narrow windows (< 640dp) swap the tabs for the tab's icon and title, and tab actions that are not
 * marked `compact` move into ⋯. Place [view] with [ConnectionChrome.install] (or [CaptionHeader]) so it
 * sits in the DeX caption bar like the editor's.
 */
class TabHeader(
    private val tab: WorkspaceTab,
    private val surface: AppSurface,
    /** True over a header picture: white ink, as in the editor. */
    private val onImage: Boolean,
    /** Title of the ⋯ menu section holding this tab's own actions. */
    private val kindLabel: String,
) {
    private class Action(val icon: HeaderIcon, val label: String, val compact: Boolean, val run: () -> Unit, val button: ImageButton)

    private val host = tab.requireActivity() as WorkspaceHostActivity
    private fun dp(value: Int) = host.dp(value)

    val ink = if (onImage) Color.WHITE else surface.ink
    val muted = if (onImage) Color.argb(225, 255, 255, 255) else surface.muted
    private val dark = onImage || surface.dark

    private val actions = mutableListOf<Action>()
    /** Extra rows for this tab's section of ⋯ (always listed there). */
    var menuItems: () -> List<WorkspaceMenu.Action> = { emptyList() }
    var shortcuts: () -> Unit = { ShortcutHelp.workspace(host, surface) }

    private val strip = TabStrip(host)
    private val scroll = HorizontalScrollView(host).apply { isHorizontalScrollBarEnabled = false; addView(strip.view) }
    private val home = iconButton(HeaderIcon.CONNECTIONS, host.getString(R.string.header_connections)) { connections() }
    private val chooser = iconButton(HeaderIcon.WORKSPACES, host.getString(R.string.header_all_workspaces)) { showWindows() }
    private val add = iconButton(HeaderIcon.ADD, host.getString(R.string.tab_new) + " (Ctrl+Alt+T)") { host.newTab() }
    private val more = iconButton(HeaderIcon.MORE, host.getString(R.string.header_unified_menu)) { showMore() }
    private val actionBox = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
    private val pillBox = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }

    private val compactIcon = ImageView(host)
    private val compactTitle = TextView(host).apply {
        textSize = 14f; setTypeface(null, Typeface.BOLD); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setTextColor(ink)
    }
    private val compactSubtitle = TextView(host).apply {
        textSize = 11f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setTextColor(muted)
    }
    private val compact = LinearLayout(host).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(8), 0)
        visibility = View.GONE
        addView(compactIcon, LinearLayout.LayoutParams(dp(28), dp(28)))
        addView(LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            addView(compactTitle); addView(compactSubtitle)
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private var narrow = false
    private var openPopups = 0
    private fun popupClosed() { openPopups = (openPopups - 1).coerceAtLeast(0) }
    private val listener: () -> Unit = { host.runOnUiThread { if (tab.isAdded) render() } }

    /** The header row; it is 48dp tall once placed by CaptionHeader. */
    val view: LinearLayout = LinearLayout(host).apply {
        gravity = Gravity.CENTER_VERTICAL
        // Side padding is set in layoutFor, as the editor's Toolbar + row inset.
        setPadding(dp(16), 0, dp(16), 0)
        val workspaces = LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(home, LinearLayout.LayoutParams(dp(36), dp(36)))
            addView(compact, LinearLayout.LayoutParams(0, dp(44), 1f))
            addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
            addView(chooser, LinearLayout.LayoutParams(dp(28), dp(36)))
            addView(add, LinearLayout.LayoutParams(dp(32), dp(36)))
        }
        addView(workspaces, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = dp(8) })
        addView(actionBox, LinearLayout.LayoutParams(-2, -1))
        addView(pillBox, LinearLayout.LayoutParams(-2, -1))
        addView(more, LinearLayout.LayoutParams(dp(36), dp(36)))
        addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ -> if (r - l != oldR - oldL) layoutFor(r - l) }
        // DeX: a window that is not in front fades its header, as the editor's does.
        // Our own menus take window focus too; they must not fade the header behind them.
        viewTreeObserver.addOnWindowFocusChangeListener { focused ->
            if (focused || openPopups == 0) animate().alpha(if (focused) 1f else .6f).setDuration(120).start()
        }
    }

    fun setTitle(title: String, subtitle: String, icon: Drawable?) {
        compactTitle.text = title
        compactSubtitle.text = subtitle
        compactSubtitle.visibility = if (subtitle.isBlank()) View.GONE else View.VISIBLE
        compactIcon.setImageDrawable(icon ?: HeaderIconDrawable(HeaderIcon.WINDOW, ink, dp(20)))
        compactIcon.scaleType = ImageView.ScaleType.CENTER_INSIDE
    }

    fun setSubtitle(text: String) {
        compactSubtitle.text = text
        compactSubtitle.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
    }

    /** A tab action: a 36dp icon button. Without [compact] it moves into ⋯ on narrow windows. */
    fun action(icon: HeaderIcon, label: String, compact: Boolean = false, run: () -> Unit): ImageButton {
        val button = iconButton(icon, label, run)
        actions += Action(icon, label, compact, run, button)
        actionBox.addView(button, LinearLayout.LayoutParams(dp(36), dp(36)))
        return button
    }

    /** The state / primary pill (reconnect, retry); it keeps its label on narrow windows, as in the editor. */
    fun pill(view: View) {
        pillBox.addView(view, LinearLayout.LayoutParams(-2, dp(32)).apply { marginStart = dp(4); marginEnd = dp(4) })
    }

    /** The editor's attention pill: 32dp, 8dp corners, 12sp bold label on the error color, no icon. */
    fun pillButton(label: String, action: () -> Unit) = TextView(host).apply {
        text = label; textSize = 12f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
        maxLines = 1
        setTextColor(if (dark) Color.rgb(20, 23, 30) else Color.WHITE)
        setPadding(dp(12), 0, dp(12), 0)
        background = RippleDrawable(ColorStateList.valueOf(0x337faaff), GradientDrawable().apply {
            setColor(HeaderStatus.color(HeaderStatus.State.ERROR, dark)); cornerRadius = dp(8).toFloat()
        }, null)
        contentDescription = label; tooltipText = label
        isFocusable = true
        setOnClickListener { action() }
    }

    fun start() {
        RuntimeState.store.addListener(listener)
        TabHosts.addListener(listener)
        render()
    }

    fun stop() {
        RuntimeState.store.removeListener(listener)
        TabHosts.removeListener(listener)
    }

    fun render() {
        val saved = ConnectionStore(host).getAll().associateBy { it.id }
        strip.render(RuntimeState.store.snapshotWindows(), saved,
            TabStrip.Style(dark, ink, muted, surface.raised, surface.line, onImage)) { owner: Connection, size -> ConnectionIcons.drawable(host, owner, size) }
    }

    /** Same breakpoints as the editor header (HeaderSizing). */
    private fun layoutFor(widthPx: Int) {
        val sizing = HeaderSizing.forWidth((widthPx / host.resources.displayMetrics.density).toInt())
        narrow = sizing.compactSearch
        // The editor row (8dp) sits in a Toolbar that adds 8dp more on tablet-sized screens (sw600dp, DeX).
        val side = dp(if (host.resources.configuration.smallestScreenWidthDp >= 600) 16 else 8)
        if (view.paddingLeft != side) view.setPadding(side, 0, side, 0)
        compact.visibility = if (narrow) View.VISIBLE else View.GONE
        scroll.visibility = if (narrow) View.GONE else View.VISIBLE
        chooser.visibility = if (narrow) View.GONE else View.VISIBLE
        home.visibility = if (sizing.showHome && !narrow) View.VISIBLE else View.GONE
        add.visibility = if (sizing.showAdd) View.VISIBLE else View.GONE
        actions.forEach { it.button.visibility = if (narrow && !it.compact) View.GONE else View.VISIBLE }
    }

    private fun iconButton(icon: HeaderIcon, label: String, action: () -> Unit) = ImageButton(host).apply {
        contentDescription = label; tooltipText = label
        minimumWidth = 0; minimumHeight = 0
        setPadding(dp(8), dp(8), dp(8), dp(8))
        scaleType = ImageView.ScaleType.CENTER
        setImageDrawable(HeaderIconDrawable(icon, ink, dp(18)))
        background = RippleDrawable(ColorStateList.valueOf(0x337faaff), GradientDrawable().apply {
            setColor(Color.TRANSPARENT); cornerRadius = dp(8).toFloat()
        }, null)
        setOnClickListener { action() }
    }

    private fun menuHeight() = (view.rootView?.height ?: 0) - view.bottom

    private fun showMore() {
        val own = buildList {
            actions.filter { it.button.visibility != View.VISIBLE }.forEach { add(WorkspaceMenu.Action(it.label, it.icon) { it.run() }) }
            addAll(menuItems())
        }
        val tools = listOf(WorkspaceMenu.Action(host.getString(R.string.shortcuts_title), HeaderIcon.KEYBOARD) { shortcuts() })
        val window = buildList {
            if (home.visibility != View.VISIBLE) add(WorkspaceMenu.Action(host.getString(R.string.connections), HeaderIcon.CONNECTIONS) { connections() })
            if (add.visibility != View.VISIBLE) add(WorkspaceMenu.Action(host.getString(R.string.tab_new), HeaderIcon.ADD, "Ctrl+Alt+T") { host.newTab() })
            add(WorkspaceMenu.Action(host.getString(R.string.new_window), HeaderIcon.WINDOW) { newWindow() })
            if (host.tabs.size > 1) add(WorkspaceMenu.Action(host.getString(R.string.tab_detach), HeaderIcon.WINDOW) { host.detachTab(tab.tabId) })
            add(WorkspaceMenu.Action(host.getString(if (host.tabs.size > 1) R.string.tab_close else R.string.header_close_workspace),
                HeaderIcon.CLOSE, "Ctrl+Alt+W", destructive = true) { tab.finish() })
        }
        openPopups++
        WorkspaceMenu(host, dark).show(more, view.width, menuHeight(), compactTitle.text.toString(), compactSubtitle.text.toString(), emptyList(),
            listOfNotNull(
                own.takeIf { it.isNotEmpty() }?.let { WorkspaceMenu.Section(kindLabel, it) },
                WorkspaceMenu.Section(host.getString(R.string.header_more_tools), tools),
                WorkspaceMenu.Section(host.getString(R.string.header_window_menu), window),
            ), onDismiss = ::popupClosed)
    }

    /** Every tab of every window, as the editor's "All windows" list. */
    private fun showWindows() {
        val windows = RuntimeState.store.snapshotWindows().filter { it.type in TabKind.windowTypes }
        openPopups++
        WorkspaceMenu(host, dark).show(chooser, view.width, menuHeight(),
            host.getString(R.string.header_all_workspaces), host.getString(R.string.header_workspace_count, windows.size),
            listOf(WorkspaceMenu.Action(host.getString(R.string.new_window), HeaderIcon.ADD) { newWindow() },
                WorkspaceMenu.Action(host.getString(R.string.connections), HeaderIcon.CONNECTIONS) { connections() }),
            listOf(WorkspaceMenu.Section(host.getString(R.string.header_workspace_label), windows.map { window ->
                WorkspaceMenu.Action(window.title, HeaderIcon.WINDOW, window.phase, selected = window.id == tab.tabId) {
                    if (window.id != tab.tabId && !TabHosts.focus(window.id)) focusTask(window.taskId)
                }
            })), onDismiss = ::popupClosed)
    }

    private fun focusTask(taskId: Int) {
        val moved = runCatching {
            host.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
                @Suppress("DEPRECATION")
                (if (Build.VERSION.SDK_INT >= 29) it.taskInfo.taskId else it.taskInfo.id) == taskId
            }?.also { it.moveToFront() } != null
        }.getOrDefault(false)
        if (!moved) Toast.makeText(host, R.string.header_window_unavailable, Toast.LENGTH_SHORT).show()
    }

    private fun connections() {
        host.startActivity(Intent(host, MainActivity::class.java).putExtra(MainActivity.EXTRA_SHOW_CONNECTIONS, true))
    }

    private fun newWindow() {
        host.startActivity(TabSpec.newTab(tab.connectionId.takeIf { it.isNotEmpty() }).windowIntent(host))
    }
}
