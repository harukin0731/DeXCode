package com.example.dexcode.ui

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipDescription
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.DragEvent
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import com.example.dexcode.R
import com.example.dexcode.data.Connection
import com.example.dexcode.runtime.RuntimeWindow
import com.example.dexcode.tabs.TabHosts
import com.example.dexcode.tabs.TabKind
import com.example.dexcode.tabs.WorkspaceHostActivity
import com.example.dexcode.util.dp
import kotlin.math.abs

/**
 * The window's tabs followed by the app's other windows, as two-line chips (folder, then connection)
 * with the connection icon and a state dot. A tab can be clicked to switch to it, closed with
 * middle-click or its menu (right-click / long-press), reordered or moved to another window by
 * dragging it onto that window's strip, and dragged anywhere else to open it in a new window.
 */
class TabStrip(private val host: WorkspaceHostActivity, private val showAdd: Boolean = true) {
    class Style(val dark: Boolean, val ink: Int, val muted: Int, val raised: Int, val line: Int, val onImage: Boolean)

    val view = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
    private var signature: Any? = null

    init {
        view.setOnDragListener { _, event -> onDrag(event) }
    }

    private fun dp(value: Int) = host.dp(value)

    fun invalidate() { signature = null }

    fun render(windows: List<RuntimeWindow>, saved: Map<String, Connection>, style: Style, icon: (Connection, Int) -> Drawable) {
        val ownTask = host.taskId
        val order = host.tabs.map { it.tabId }
        val own = windows.filter { it.taskId == ownTask && it.id in order }.sortedBy { order.indexOf(it.id) }
        val others = windows.filter { it.taskId != ownTask && TabKind.forType(it.type) != null }.groupBy { it.taskId }.values.toList()
        val next = listOf(own.map { it.id to it.title to it.phase to it.connectionId?.let(saved::get)?.let(ConnectionAppearance::signature) },
            others.map { group -> group.map { it.id to it.visibility to it.phase } }, host.selectedId, style.dark, style.onImage, style.ink)
        if (next == signature) return
        signature = next
        view.removeAllViews()
        own.forEach { window -> view.addView(chip(window, own, saved, style, icon, ownWindow = true, groupSize = 1), chipParams()) }
        if (showAdd) view.addView(ImageView(host).apply {
            setImageDrawable(HeaderIconDrawable(HeaderIcon.ADD, if (style.onImage) Color.WHITE else style.ink, dp(18)))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = host.getString(R.string.tab_new); tooltipText = "${contentDescription} (Ctrl+Alt+T)"
            background = RippleDrawable(ColorStateList.valueOf(0x337faaff), null, GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.WHITE)
            })
            isFocusable = true
            setOnClickListener { host.newTab() }
        }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginStart = dp(2) })
        if (others.isNotEmpty()) {
            view.addView(View(host).apply { setBackgroundColor(if (style.onImage) Color.argb(90, 255, 255, 255) else style.line) },
                LinearLayout.LayoutParams(dp(1), dp(24)).apply { leftMargin = dp(6); rightMargin = dp(6) })
            others.forEach { group ->
                val shown = group.firstOrNull { it.visibility == "Active" } ?: group.first()
                view.addView(chip(shown, group, saved, style, icon, ownWindow = false, groupSize = group.size), chipParams())
            }
        }
        view.post {
            for (index in 0 until view.childCount) {
                val tab = view.getChildAt(index)
                if (tab.isSelected) tab.requestRectangleOnScreen(Rect(0, 0, tab.width, tab.height), true)
            }
        }
    }

    private fun chipParams() = LinearLayout.LayoutParams(-2, dp(40)).apply { leftMargin = dp(2); rightMargin = dp(2) }

    private fun firstLine(window: RuntimeWindow, owner: Connection?) = when (TabKind.forType(window.type)) {
        TabKind.TERMINAL -> host.getString(R.string.tab_terminal)
        TabKind.FILES -> host.getString(R.string.tab_files)
        TabKind.NEW_TAB -> host.getString(R.string.tab_new)
        else -> owner?.let(ConnectionAppearance::folderLabel) ?: window.title
    }

    private fun chip(window: RuntimeWindow, group: List<RuntimeWindow>, saved: Map<String, Connection>, style: Style,
                     icon: (Connection, Int) -> Drawable, ownWindow: Boolean, groupSize: Int): View {
        val selected = ownWindow && window.id == host.selectedId
        val owner = window.connectionId?.let(saved::get)
        val folder = firstLine(window, owner)
        val duplicates = ownWindow && group.count { firstLine(it, it.connectionId?.let(saved::get)) == folder } > 1
        val first = folder + if (duplicates) " · ${group.indexOf(window) + 1}" else ""
        val secondary = if (style.onImage) Color.argb(210, 255, 255, 255) else style.muted
        val title = if (TabKind.forType(window.type) == TabKind.NEW_TAB) host.getString(R.string.tab_new_hint) else window.title
        val subtitle = title + if (groupSize > 1) " · +${groupSize - 1}" else ""
        val state = HeaderStatus.classify(window.phase)
        val label = TextView(host).apply {
            text = SpannableStringBuilder(first).apply {
                if (selected) setSpan(StyleSpan(Typeface.BOLD), 0, length, 0)
                val start = length
                append("\n").append(subtitle)
                setSpan(RelativeSizeSpan(.8f), start, length, 0)
                setSpan(ForegroundColorSpan(secondary), start, length, 0)
            }
            textSize = 13f
            maxLines = 2
            maxWidth = dp(200)
            setLineSpacing(0f, .92f)
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setTextColor(when {
                selected -> style.ink
                style.onImage -> Color.argb(225, 255, 255, 255)
                else -> style.muted
            })
            val start: Drawable = owner?.let { icon(it, 24) } ?: HeaderIconDrawable(HeaderIcon.WINDOW, style.ink, dp(14))
            start.setBounds(0, 0, start.intrinsicWidth, start.intrinsicHeight)
            val dot = HeaderIconDrawable(HeaderIcon.STATUS, HeaderStatus.color(state, style.dark), dp(12))
            dot.setBounds(0, 0, dot.intrinsicWidth, dot.intrinsicHeight)
            setCompoundDrawablesRelative(start, null, dot, null)
            compoundDrawablePadding = dp(8)
        }
        return LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumWidth = dp(96)
            setPadding(dp(6), 0, dp(if (ownWindow && host.tabs.size > 1) 2 else 8), 0)
            isSelected = selected
            isFocusable = true
            background = RippleDrawable(ColorStateList.valueOf(0x337faaff), GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(if (selected) style.raised else Color.TRANSPARENT)
                if (selected) setStroke(dp(1), style.line)
            }, null)
            addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            if (ownWindow && host.tabs.size > 1) addView(ImageView(host).apply {
                setImageDrawable(HeaderIconDrawable(HeaderIcon.CLOSE, if (selected) style.ink else secondary, dp(12)))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = host.getString(R.string.tab_close); tooltipText = contentDescription
                background = RippleDrawable(ColorStateList.valueOf(0x337faaff), null, GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Color.WHITE)
                })
                setOnClickListener { host.closeTab(window.id) }
            }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(2) })
            tooltipText = "$folder · $subtitle · ${host.getString(state.label)}"
            contentDescription = "${host.getString(R.string.header_switch_workspace, window.title)} · $folder · ${host.getString(state.label)}"
            setOnClickListener { open(window, ownWindow) }
            setOnLongClickListener { if (ownWindow) startDrag(this, window) else showMenu(this, window, ownWindow); true }
            setOnContextClickListener { showMenu(this, window, ownWindow); true }
            setOnGenericMotionListener { _, event ->
                // Middle-click closes a tab, as in browsers.
                if (ownWindow && event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS &&
                    event.actionButton == MotionEvent.BUTTON_TERTIARY) { host.closeTab(window.id); true } else false
            }
            if (ownWindow) setOnTouchListener(mouseDrag(window))
        }
    }

    private fun open(window: RuntimeWindow, ownWindow: Boolean) {
        if (ownWindow) { if (window.id != host.selectedId) host.select(window.id); return }
        if (TabHosts.focus(window.id)) return
        val moved = runCatching {
            host.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
                @Suppress("DEPRECATION")
                (if (Build.VERSION.SDK_INT >= 29) it.taskInfo.taskId else it.taskInfo.id) == window.taskId
            }?.also { it.moveToFront() } != null
        }.getOrDefault(false)
        if (!moved) Toast.makeText(host, R.string.header_window_unavailable, Toast.LENGTH_SHORT).show()
    }

    private fun showMenu(anchor: View, window: RuntimeWindow, ownWindow: Boolean) = PopupMenu(host, anchor).apply {
        if (ownWindow) {
            if (host.tabs.size > 1) menu.add(0, 1, 0, R.string.tab_detach)
            val index = host.indexOf(window.id)
            if (index > 0) menu.add(0, 3, 1, R.string.tab_move_left)
            if (index in 0 until host.tabs.size - 1) menu.add(0, 4, 2, R.string.tab_move_right)
            menu.add(0, 2, 3, R.string.tab_close)
        } else {
            menu.add(0, 5, 0, R.string.tab_show)
            if (TabHosts.hostOf(window.id) != null) menu.add(0, 6, 1, R.string.tab_move_here)
        }
        setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> host.detachTab(window.id)
                2 -> host.closeTab(window.id)
                3 -> host.moveTab(window.id, host.indexOf(window.id) - 1)
                4 -> host.moveTab(window.id, host.indexOf(window.id) + 1)
                5 -> open(window, false)
                6 -> TabHosts.move(window.id, host)
            }
            true
        }
    }.show()

    // ---------- drag and drop ----------

    /** A mouse drag starts at once (no long-press), like browser tabs. Clicks pass through untouched. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun mouseDrag(window: RuntimeWindow) = object : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var armed = false
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
            val slop = ViewConfiguration.get(host).scaledTouchSlop
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; armed = event.isButtonPressed(MotionEvent.BUTTON_PRIMARY) }
                MotionEvent.ACTION_MOVE -> if (armed && (abs(event.x - downX) > slop || abs(event.y - downY) > slop)) {
                    armed = false
                    v.isPressed = false
                    startDrag(v, window)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> armed = false
            }
            return false
        }
    }

    private fun startDrag(chip: View, window: RuntimeWindow) {
        val tab = host.tabs.firstOrNull { it.tabId == window.id } ?: return
        var flags = View.DRAG_FLAG_GLOBAL
        val item = if (Build.VERSION.SDK_INT >= 35 && host.tabs.size > 1) {
            // Dropped where no window takes it (the desktop): the system opens this tab as a new window there.
            val launch = PendingIntent.getActivity(host, window.id.hashCode(),
                tab.spec.windowIntent(host).putExtra(WorkspaceHostActivity.EXTRA_DETACHED_FROM, window.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_ONE_SHOT)
            flags = flags or View.DRAG_FLAG_START_INTENT_SENDER_ON_UNHANDLED_DRAG
            ClipData.Item.Builder().setText(window.id).setIntentSender(launch.intentSender).build()
        } else ClipData.Item(window.id)
        val data = ClipData(ClipDescription(DRAG_LABEL, arrayOf(DRAG_MIME)), item)
        chip.startDragAndDrop(data, View.DragShadowBuilder(chip), window.id, flags)
    }

    private fun onDrag(event: DragEvent): Boolean {
        val ours = event.clipDescription?.label == DRAG_LABEL
        when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> return ours
            DragEvent.ACTION_DRAG_ENTERED -> if (ours) view.alpha = .75f
            DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> view.alpha = 1f
            DragEvent.ACTION_DROP -> {
                view.alpha = 1f
                if (!ours) return false
                val tabId = event.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() ?: return false
                val index = dropIndex(event.x)
                val current = host.indexOf(tabId)
                when {
                    // A touch long-press that ends where it began opens the tab's menu instead.
                    current >= 0 && (index == current || index == current + 1) -> {
                        val window = com.example.dexcode.runtime.RuntimeState.store.snapshotWindows().firstOrNull { it.id == tabId }
                        if (window != null && current < view.childCount) showMenu(view.getChildAt(current), window, ownWindow = true)
                    }
                    current >= 0 -> host.moveTab(tabId, if (index > current) index - 1 else index)
                    else -> TabHosts.move(tabId, host, index)
                }
                return true
            }
        }
        return ours
    }

    /** Insertion index among this window's tabs for a drop at [x]. */
    private fun dropIndex(x: Float): Int {
        val count = host.tabs.size
        for (index in 0 until minOf(count, view.childCount)) {
            val child = view.getChildAt(index)
            if (x < child.left + child.width / 2f) return index
        }
        return count
    }

    companion object {
        const val DRAG_LABEL = "dexcode-tab"
        // Not text/plain: a WebView under the pointer would otherwise take the drop and type the id.
        const val DRAG_MIME = "application/x-dexcode-tab"
    }
}
