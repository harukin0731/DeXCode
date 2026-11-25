package com.example.dexcode.ui

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.example.dexcode.R
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionStore
import com.example.dexcode.runtime.RuntimeState
import com.example.dexcode.tabs.TabHosts
import com.example.dexcode.tabs.TabKind
import com.example.dexcode.tabs.WorkspaceHostActivity
import com.example.dexcode.tabs.WorkspaceTab
import com.example.dexcode.util.dp
import kotlin.math.abs

/**
 * The window list behind the header's first button: one box per open window listing its sessions
 * (tabs) with their icons, then "Create new window". Sessions can be clicked to show them, and
 * dragged onto another window's box to move there, or onto "Create new window" to split off into a
 * window of their own. The connections page is one tap away at the top.
 */
class WindowsPanel(
    private val host: WorkspaceHostActivity,
    dark: Boolean,
    private val onConnections: () -> Unit,
    private val onNewWindow: () -> Unit,
) {
    private val tokens = AppSurface(host, dark)
    private fun dp(value: Int) = host.dp(value)

    private lateinit var popup: PopupWindow
    private val grid = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
    private val summary = text("", 11f, tokens.muted)
    private var columns = 1
    private var boxWidth = 0
    private val changed: () -> Unit = { host.runOnUiThread { if (popup.isShowing) render() } }

    fun show(anchor: View, availableWidth: Int, availableHeight: Int, onDismiss: () -> Unit = {}) {
        val count = TabHosts.all().size
        val usable = (availableWidth - dp(16)).coerceAtLeast(dp(260))
        columns = (usable / dp(272)).coerceIn(1, minOf(3, maxOf(1, count)))
        val width = minOf(usable, columns * dp(264) + dp(24) + (columns - 1) * dp(8)).coerceAtLeast(minOf(usable, dp(320)))
        boxWidth = (width - dp(24) - (columns - 1) * dp(8)) / columns
        val content = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        content.addView(LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, 0, dp(10))
            addView(LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(host.getString(R.string.windows_panel_title), 16f, tokens.ink).apply { setTypeface(null, Typeface.BOLD) })
                addView(summary)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(chipButton(HeaderIcon.CONNECTIONS, host.getString(R.string.connections)) { popup.dismiss(); onConnections() })
        })
        content.addView(ScrollView(host).apply { addView(grid) }, LinearLayout.LayoutParams(-1, 0, 1f))
        // Always in view, even when the windows scroll: it is a drop target.
        val create = newWindowBox()
        content.addView(create, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        popup = PopupWindow(content, width, -2, true).apply {
            elevation = dp(16).toFloat(); isOutsideTouchable = true
            setBackgroundDrawable(shape(tokens.chrome, tokens.line, 16))
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        }
        render()
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        // Header + boxes, capped to the window; the boxes scroll inside.
        val natural = content.getChildAt(0).measuredHeight + measureGrid(width) + create.measuredHeight + dp(32)
        popup.height = minOf(natural, (availableHeight - dp(16)).coerceAtLeast(dp(220)))
        TabHosts.addListener(changed)
        RuntimeState.store.addListener(changed)
        val lifecycle = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) popup.dismiss() }
        host.lifecycle.addObserver(lifecycle)
        popup.setOnDismissListener {
            TabHosts.removeListener(changed)
            RuntimeState.store.removeListener(changed)
            host.lifecycle.removeObserver(lifecycle)
            onDismiss()
        }
        popup.showAsDropDown(anchor, 0, dp(6), Gravity.START)
    }

    private fun measureGrid(width: Int): Int {
        grid.measure(View.MeasureSpec.makeMeasureSpec(width - dp(24), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        return grid.measuredHeight
    }

    // ---------- content ----------

    private fun render() {
        val hosts = TabHosts.all().filter { !it.isFinishing }
        val saved = ConnectionStore(host).getAll().associateBy { it.id }
        val windows = RuntimeState.store.snapshotWindows().associateBy { it.id }
        summary.text = host.getString(R.string.windows_panel_summary,
            host.resources.getQuantityString(R.plurals.window_count, hosts.size, hosts.size),
            host.resources.getQuantityString(R.plurals.session_count, hosts.sumOf { it.tabs.size }, hosts.sumOf { it.tabs.size }))
        grid.removeAllViews()
        hosts.chunked(columns).forEach { row ->
            grid.addView(LinearLayout(host).apply {
                row.forEachIndexed { index, window ->
                    addView(windowBox(window, hosts.indexOf(window) + 1, saved, windows),
                        LinearLayout.LayoutParams(boxWidth, -2).apply { if (index > 0) marginStart = dp(8) })
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun windowBox(window: WorkspaceHostActivity, number: Int, saved: Map<String, Connection>,
                          runtime: Map<String, com.example.dexcode.runtime.RuntimeWindow>): View {
        val own = window === host
        val box = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(6))
            background = shape(tokens.card, if (own) tokens.accent else tokens.line, 12)
        }
        box.addView(LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(36)
            setPadding(dp(8), 0, dp(8), 0)
            background = ripple(Color.TRANSPARENT, 8)
            addView(ImageView(host).apply { setImageDrawable(HeaderIconDrawable(HeaderIcon.WINDOW, if (own) tokens.accent else tokens.muted, dp(16))) },
                LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(8) })
            addView(text(host.getString(R.string.windows_panel_window, number), 12f, tokens.ink).apply { setTypeface(null, Typeface.BOLD) },
                LinearLayout.LayoutParams(0, -2, 1f))
            if (own) addView(text(host.getString(R.string.windows_panel_this), 11f, tokens.accent))
            else if (TabHosts.elsewhere(window, host)) addView(chipButton(HeaderIcon.WINDOW, host.getString(R.string.window_move_here)) {
                popup.dismiss(); TabHosts.moveWindowHere(window, host)
            }.apply { tooltipText = host.getString(R.string.window_move_here_hint) })
            contentDescription = host.getString(R.string.windows_panel_window, number)
            isFocusable = true
            setOnClickListener { popup.dismiss(); if (!own) window.bringToFront() }
        })
        box.addView(View(host).apply { setBackgroundColor(tokens.line) }, LinearLayout.LayoutParams(-1, dp(1)).apply {
            leftMargin = dp(4); rightMargin = dp(4); bottomMargin = dp(4)
        })
        window.tabs.forEach { tab -> box.addView(sessionRow(window, tab, saved, runtime[tab.tabId]), LinearLayout.LayoutParams(-1, -2)) }
        dropTarget(box, normal = { box.background = shape(tokens.card, if (own) tokens.accent else tokens.line, 12) },
            hover = { box.background = shape(tokens.selected, tokens.accent, 12, width = 2) }) { tabId ->
            if (TabHosts.hostOf(tabId) !== window) TabHosts.move(tabId, window)
        }
        return box
    }

    private fun sessionRow(window: WorkspaceHostActivity, tab: WorkspaceTab, saved: Map<String, Connection>,
                           runtime: com.example.dexcode.runtime.RuntimeWindow?): View {
        val kind = tab.spec.kind
        val owner = saved[tab.connectionId]
        val active = tab.tabId == window.selectedId
        val first = when (kind) {
            TabKind.TERMINAL -> host.getString(R.string.tab_terminal)
            TabKind.FILES -> host.getString(R.string.tab_files)
            TabKind.NEW_TAB -> host.getString(R.string.tab_new)
            else -> owner?.let(ConnectionAppearance::folderLabel) ?: kind.windowType
        }
        val second = if (kind == TabKind.NEW_TAB) host.getString(R.string.tab_new_hint) else owner?.name ?: runtime?.title.orEmpty()
        val state = HeaderStatus.classify(runtime?.phase ?: "Starting")
        val icon: Drawable = owner?.let { ConnectionIcons.drawable(host, it, 24) } ?: HeaderIconDrawable(
            if (kind == TabKind.NEW_TAB) HeaderIcon.ADD else HeaderIcon.WINDOW, tokens.muted, dp(18))
        return LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = ripple(if (active) tokens.raised else Color.TRANSPARENT, 8)
            addView(ImageView(host).apply { setImageDrawable(icon); scaleType = ImageView.ScaleType.CENTER_INSIDE },
                LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) })
            addView(LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(first, 13f, tokens.ink).apply { if (active) setTypeface(null, Typeface.BOLD) })
                addView(text(second, 11f, tokens.muted))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(host).apply { setImageDrawable(HeaderIconDrawable(HeaderIcon.STATUS, HeaderStatus.color(state, tokens.dark), dp(12))) },
                LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginStart = dp(8) })
            // Narrow windows have no tab strip, so tabs are closed here too.
            addView(ImageView(host).apply {
                setImageDrawable(HeaderIconDrawable(HeaderIcon.CLOSE, tokens.muted, dp(14)))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = host.getString(R.string.tab_close) + " · " + first; tooltipText = host.getString(R.string.tab_close)
                background = ripple(Color.TRANSPARENT, 16)
                isFocusable = true
                setOnClickListener { window.closeTab(tab.tabId) }
            }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(4) })
            contentDescription = "$first · $second · ${host.getString(state.label)}"
            tooltipText = host.getString(R.string.windows_panel_drag_hint)
            isFocusable = true
            setOnClickListener { popup.dismiss(); TabHosts.focus(tab.tabId) }
            setOnLongClickListener { TabStrip.startTabDrag(this, tab.tabId) }
            setOnTouchListener(mouseDrag(tab.tabId))
        }
    }

    private fun newWindowBox() = LinearLayout(host).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        val idle = dashed(Color.TRANSPARENT, tokens.line)
        background = RippleDrawable(ColorStateList.valueOf(0x227faaff), idle, null)
        addView(ImageView(host).apply { setImageDrawable(HeaderIconDrawable(HeaderIcon.ADD, tokens.accent, dp(18))) },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(12) })
        addView(LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(host.getString(R.string.windows_panel_new), 13f, tokens.ink).apply { setTypeface(null, Typeface.BOLD) })
            addView(text(host.getString(R.string.windows_panel_new_hint), 11f, tokens.muted).apply { maxLines = 2 })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        isFocusable = true
        contentDescription = host.getString(R.string.windows_panel_new)
        setOnClickListener { popup.dismiss(); onNewWindow() }
        dropTarget(this, normal = { background = RippleDrawable(ColorStateList.valueOf(0x227faaff), dashed(Color.TRANSPARENT, tokens.line), null) },
            hover = { background = dashed(tokens.selected, tokens.accent) }) { tabId ->
            val source = TabHosts.hostOf(tabId) ?: return@dropTarget
            if (source.tabs.size > 1) source.detachTab(tabId)
            else Toast.makeText(host, R.string.windows_panel_already_alone, Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- drag and drop ----------

    private fun dropTarget(view: View, normal: () -> Unit, hover: () -> Unit, drop: (String) -> Unit) {
        view.setOnDragListener { _, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> event.clipDescription?.label == TabStrip.DRAG_LABEL
                DragEvent.ACTION_DRAG_ENTERED -> { hover(); true }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> { normal(); true }
                DragEvent.ACTION_DROP -> {
                    normal()
                    val tabId = TabStrip.draggedTab(event) ?: return@setOnDragListener false
                    // Moves reload the tab in its new window; let this drop finish first.
                    view.post { drop(tabId) }
                    true
                }
                else -> true
            }
        }
    }

    /** With a mouse a drag starts on movement, without waiting for a long-press. */
    @SuppressLint("ClickableViewAccessibility")
    private fun mouseDrag(tabId: String) = object : View.OnTouchListener {
        private var downX = 0f
        private var downY = 0f
        private var armed = false
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
            val slop = ViewConfiguration.get(host).scaledTouchSlop
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y; armed = event.isButtonPressed(MotionEvent.BUTTON_PRIMARY) }
                MotionEvent.ACTION_MOVE -> if (armed && (abs(event.x - downX) > slop || abs(event.y - downY) > slop)) {
                    armed = false; v.isPressed = false
                    TabStrip.startTabDrag(v, tabId)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> armed = false
            }
            return false
        }
    }

    // ---------- pieces ----------

    private fun text(value: String, size: Float, color: Int) = TextView(host).apply {
        text = value; textSize = size; setTextColor(color); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }

    private fun shape(color: Int, border: Int, radius: Int, width: Int = 1) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(width), border)
    }

    private fun dashed(color: Int, border: Int) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(12).toFloat()
        setStroke(dp(1).coerceAtLeast(2), border, dp(6).toFloat(), dp(4).toFloat())
    }

    private fun ripple(color: Int, radius: Int) =
        RippleDrawable(ColorStateList.valueOf(0x227faaff), GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }, null)

    private fun chipButton(icon: HeaderIcon, label: String, run: () -> Unit) = text(label, 12f, tokens.ink).apply {
        setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(32)
        setPadding(dp(10), 0, dp(12), 0)
        val start = HeaderIconDrawable(icon, tokens.accent, dp(16)).apply { setBounds(0, 0, intrinsicWidth, intrinsicHeight) }
        setCompoundDrawablesRelative(start, null, null, null); compoundDrawablePadding = dp(6)
        background = RippleDrawable(ColorStateList.valueOf(0x227faaff), shape(tokens.raised, tokens.line, 8), null)
        isFocusable = true
        setOnClickListener { run() }
    }
}
