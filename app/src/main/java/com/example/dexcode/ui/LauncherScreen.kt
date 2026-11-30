package com.example.dexcode.ui

import android.app.ActivityManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.dexcode.ConnectionDiagnostics
import com.example.dexcode.PortActivity
import com.example.dexcode.R
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionImages
import com.example.dexcode.data.ConnectionStore
import com.example.dexcode.data.Kind
import com.example.dexcode.runtime.ForwardKind
import com.example.dexcode.runtime.RuntimeForward
import com.example.dexcode.runtime.RuntimeState
import com.example.dexcode.runtime.RuntimeWindow
import com.example.dexcode.tabs.SessionHistory
import com.example.dexcode.util.UrlUtils
import com.example.dexcode.util.copyForwardUrl
import com.example.dexcode.util.dp
import java.util.Locale

/**
 * The connections launcher. Wide windows (DeX, tablets) show a card grid and the selected card's
 * details side by side; phones show a decorated hero, running workspaces and the saved list.
 */
class LauncherScreen(
    private val activity: AppCompatActivity,
    private val store: ConnectionStore,
    private val actions: Actions,
) {
    interface Actions {
        fun open(connection: Connection)
        fun edit(connection: Connection)
        fun create(kind: Kind)
        fun files(connection: Connection)
        fun terminal(connection: Connection)
        fun export()
        fun pickLauncherImage(onVersion: (Long) -> Unit)
    }

    val surface = AppSurface(activity, activity.getSharedPreferences("desktop_header", AppCompatActivity.MODE_PRIVATE).getBoolean("dark", true))
    var filter = ""
    var selectedId: String? = null
    private var wide = false
    private var decor = LauncherDecor.load(activity)
    private var decorImage: Bitmap? = null
    private val iconImages = mutableMapOf<String, Bitmap?>()
    private lateinit var listColumn: LinearLayout
    private var detailPane: LinearLayout? = null
    /** The divider and the details pane, hidden while there is nothing to show (no connections yet). */
    private val detailViews = mutableListOf<View>()
    private var detailColumns = 1
    private val summaries = mutableListOf<TextView>()
    private var lastSnapshot: Any? = null
    var searchField: EditText? = null
        private set
    var scrollView: ScrollView? = null
        private set

    private fun dp(value: Int) = activity.dp(value)
    private val density get() = activity.resources.displayMetrics.density
    private val heroInk get() = if (decor.lightInk) Color.WHITE else surface.ink
    private val heroMuted get() = if (decor.lightInk) Color.argb(225, 255, 255, 255) else surface.muted

    // ---------- building ----------

    fun build(): View {
        wide = activity.resources.configuration.screenWidthDp >= 600
        decor = LauncherDecor.load(activity)
        decorImage = if (decor.mode == LauncherDecor.Mode.IMAGE)
            ConnectionImages.load(activity.applicationContext, LauncherDecor.IMAGE_OWNER, ConnectionImages.Slot.BACKDROP, decor.imageVersion) else null
        summaries.clear()
        lastSnapshot = null
        detailPane = null
        detailViews.clear()
        val root = FrameLayout(activity).apply { setBackgroundColor(surface.background) }
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        if (wide) buildWide(root) else buildPhone(root)
        // Before setContentView the window has no DecorView yet; the insets controller needs it, so
        // pass the (lazily created) decor view instead of the not-yet-attached root.
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = decor.darkStatusIcons(surface.dark)
            isAppearanceLightNavigationBars = !surface.dark
        }
        // On DeX the decoration continues behind the window's caption bar instead of under a plain one.
        if (Build.VERSION.SDK_INT >= 35) {
            val mask = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
            activity.window.insetsController?.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or
                if (decor.darkStatusIcons(surface.dark)) WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS else 0, mask)
        }
        refresh()
        // A rebuilt page (resize, theme, new intent) replaces the content view; ask for the bars again.
        root.post { ViewCompat.requestApplyInsets(root) }
        return root
    }

    private fun decorDrawable(radius: Float = 0f) = LauncherDecorDrawable(decor, decorImage, surface.background, density, radius)

    private fun text(value: CharSequence, size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = value; textSize = size; setTextColor(color); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    private fun mono(value: String, color: Int = surface.muted) = text(value, 12f, color).apply {
        typeface = Typeface.MONOSPACE; ellipsize = TextUtils.TruncateAt.MIDDLE
    }

    private fun shape(color: Int, radius: Int = 16, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
    }

    private fun ripple(color: Int, radius: Int = 16, stroke: Int = Color.TRANSPARENT) =
        RippleDrawable(ColorStateList.valueOf(0x227faaff), shape(color, radius, stroke), null)

    private fun pillButton(label: String, primary: Boolean, run: () -> Unit) = text(label, 14f,
        if (primary) Color.WHITE else surface.ink, bold = true).apply {
        gravity = Gravity.CENTER; minHeight = dp(44); setPadding(dp(18), 0, dp(18), 0)
        background = if (primary) ripple(surface.accentFill, 22) else ripple(surface.card, 22, surface.line)
        isFocusable = true; setOnClickListener { run() }
    }

    private fun iconButton(icon: HeaderIcon, description: String, tint: Int, run: () -> Unit) = ImageButton(activity).apply {
        contentDescription = description; tooltipText = description
        setImageDrawable(HeaderIconDrawable(icon, tint, dp(20)))
        background = RippleDrawable(ColorStateList.valueOf(0x337faaff), null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
        setOnClickListener { run() }
    }

    /** The app icon with rounded corners and a hairline ring, so it reads on any decoration. */
    private fun appIcon() = ImageView(activity).apply {
        setImageResource(R.drawable.ic_launcher)
        scaleType = ImageView.ScaleType.FIT_XY
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, view.width * .26f)
        }
        clipToOutline = true
        foreground = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat(); setStroke(dp(1), Color.argb(if (decor.lightInk) 90 else 40, 255, 255, 255))
        }
        elevation = dp(2).toFloat()
    }

    private fun searchInput(onTop: Boolean) = EditText(activity).apply {
        hint = activity.getString(R.string.home_search)
        textSize = 15f
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setTextColor(surface.ink); setHintTextColor(surface.muted)
        background = shape(if (onTop) surface.card else surface.raised, 24, if (onTop) Color.TRANSPARENT else surface.line)
        if (onTop) elevation = dp(4).toFloat()
        setPadding(dp(18), 0, dp(18), 0)
        val icon = HeaderIconDrawable(HeaderIcon.SEARCH, surface.muted, dp(18)).apply { setBounds(0, 0, intrinsicWidth, intrinsicHeight) }
        setCompoundDrawablesRelative(icon, null, null, null); compoundDrawablePadding = dp(10)
        setText(filter)
        addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { filter = s.toString(); refresh() }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        searchField = this
    }

    private fun showMenu(anchor: View) {
        android.widget.PopupMenu(activity, anchor).apply {
            menu.add(0, 1, 0, R.string.launcher_decor)
            menu.add(0, 2, 1, R.string.export_settings)
            menu.add(0, 3, 2, R.string.refresh_status)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> editDecor()
                    2 -> actions.export()
                    else -> { lastSnapshot = null; refresh() }
                }
                true
            }
        }.show()
    }

    private fun editDecor() {
        LauncherDecorDialog(activity, surface) { onVersion -> actions.pickLauncherImage(onVersion) }.show(decor) { next ->
            LauncherDecor.save(activity, next)
            activity.recreate()
        }
    }

    private fun buildPhone(root: FrameLayout) {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val hero = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = decorDrawable(dp(28).toFloat())
            setPadding(dp(20), dp(16), dp(12), dp(20))
        }
        hero.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(appIcon(), LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) })
            addView(text(activity.getString(R.string.app_name), 28f, heroInk, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(iconButton(HeaderIcon.THEME, activity.getString(R.string.launcher_decor), heroInk) { editDecor() },
                LinearLayout.LayoutParams(dp(48), dp(48)))
            val more = iconButton(HeaderIcon.MORE, activity.getString(R.string.launcher_menu), heroInk) {}
            more.setOnClickListener { showMenu(more) }
            addView(more, LinearLayout.LayoutParams(dp(48), dp(48)))
        })
        hero.addView(text("", 14f, heroMuted).also { summaries += it })
        hero.addView(searchInput(onTop = true), LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(22); marginEnd = dp(8) })
        listColumn = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(110))
        }
        val scroll = ScrollView(activity).apply { isFillViewport = true }
        scrollView = scroll
        val fab = text(activity.getString(R.string.add_connection), 15f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL; minHeight = dp(56); setPadding(dp(18), 0, dp(22), 0)
            val plus = HeaderIconDrawable(HeaderIcon.ADD, Color.WHITE, dp(22)).apply { setBounds(0, 0, intrinsicWidth, intrinsicHeight) }
            setCompoundDrawablesRelative(plus, null, null, null); compoundDrawablePadding = dp(8)
            background = ripple(surface.accentFill, 18); elevation = dp(6).toFloat()
            isFocusable = true; setOnClickListener { actions.create(Kind.SSH) }
        }
        val stickyTitle = text(activity.getString(R.string.app_name), 18f, heroInk, bold = true)
        val sticky = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.BOTTOM
            background = decorDrawable(); elevation = dp(4).toFloat()
            setPadding(dp(20), 0, dp(8), dp(4))
            visibility = View.GONE
            addView(appIcon(), LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10); bottomMargin = dp(10) })
            addView(stickyTitle, LinearLayout.LayoutParams(0, dp(48), 1f).apply { gravity = Gravity.CENTER_VERTICAL })
            addView(iconButton(HeaderIcon.SEARCH, activity.getString(R.string.home_search), heroInk) {
                scroll.smoothScrollTo(0, 0); searchField?.requestFocus()
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        stickyTitle.gravity = Gravity.CENTER_VERTICAL
        if (decor.collapse) {
            // The hero scrolls away; a slim bar with the same decoration takes its place.
            column.addView(hero)
            column.addView(listColumn)
            scroll.addView(column)
            root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
            root.addView(sticky, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            scroll.setOnScrollChangeListener { _, _, y, _, _ ->
                val show = y > hero.height - sticky.height
                if ((sticky.visibility == View.VISIBLE) != show) sticky.visibility = if (show) View.VISIBLE else View.GONE
            }
        } else {
            scroll.addView(listColumn)
            column.addView(hero)
            column.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(column, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(fab, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(20), dp(24)) })
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            hero.setPadding(dp(20) + bars.left, dp(16) + bars.top, dp(12) + bars.right, dp(20))
            sticky.setPadding(dp(20) + bars.left, bars.top, dp(8) + bars.right, dp(4))
            // The slim bar is only in the window when the hero collapses; otherwise it has no layout params.
            sticky.layoutParams?.let { sticky.layoutParams = it.apply { height = bars.top + dp(56) } }
            listColumn.setPadding(dp(16) + bars.left, dp(14), dp(16) + bars.right, dp(110) + bars.bottom)
            (fab.layoutParams as FrameLayout.LayoutParams).bottomMargin = dp(24) + maxOf(bars.bottom, ime)
            (fab.layoutParams as FrameLayout.LayoutParams).rightMargin = dp(20) + bars.right
            fab.requestLayout()
            insets
        }
    }

    private fun buildWide(root: FrameLayout) {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = decorDrawable()
            setPadding(dp(20), 0, dp(16), 0)
            addView(appIcon(), LinearLayout.LayoutParams(dp(36), dp(36)))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(24), 0)
                addView(text(activity.getString(R.string.app_name), 19f, heroInk, bold = true))
                addView(text("", 12f, heroMuted).also { summaries += it })
            })
            addView(searchInput(onTop = decor.lightInk), LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(12) })
            addView(iconButton(HeaderIcon.THEME, activity.getString(R.string.launcher_decor), heroInk) { editDecor() },
                LinearLayout.LayoutParams(dp(44), dp(44)))
            val more = iconButton(HeaderIcon.MORE, activity.getString(R.string.launcher_menu), heroInk) {}
            more.setOnClickListener { showMenu(more) }
            addView(more, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(8) })
            // Narrower windows keep the search field usable: "Add connection" shrinks to its icon.
            if (activity.resources.configuration.screenWidthDp >= 760) {
                addView(pillButton(activity.getString(R.string.add_connection), primary = true) { actions.create(Kind.SSH) })
            } else addView(iconButton(HeaderIcon.ADD, activity.getString(R.string.add_connection), Color.WHITE) { actions.create(Kind.SSH) }.apply {
                background = ripple(surface.accentFill, 22)
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        column.addView(top, LinearLayout.LayoutParams(-1, dp(72)))
        // Cards on the left, like the new tab's speed dial; the selected card's details on the right.
        listColumn = object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val max = dp(1280)
                val spec = if (MeasureSpec.getSize(widthMeasureSpec) > max) MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY) else widthMeasureSpec
                super.onMeasure(spec, heightMeasureSpec)
            }
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                if (w > 0 && columnsFor(w) != gridColumns) post { lastSnapshot = null; refresh() }
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(16), dp(32))
        }
        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            addView(FrameLayout(activity).apply { addView(listColumn, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL)) })
        }
        scrollView = scroll
        val body = LinearLayout(activity)
        body.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        body.addView(View(activity).apply { setBackgroundColor(surface.line) }.also { detailViews += it }, LinearLayout.LayoutParams(dp(1), -1))
        // The details pane takes about two fifths of the window; wide enough, its cards sit in two columns.
        // A narrower window keeps the pane and turns the card grid into the phone-style list instead.
        val paneDp = (activity.resources.configuration.screenWidthDp * 0.42f).toInt().coerceIn(340, 640)
        detailColumns = if (paneDp >= 560) 2 else 1
        val detail = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        detailPane = detail
        val detailScroll = ScrollView(activity).apply { isFillViewport = true; addView(detail) }.also { detailViews += it }
        body.addView(detailScroll, LinearLayout.LayoutParams(dp(paneDp), -1))
        column.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val bottom = maxOf(bars.bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
            top.setPadding(dp(20) + bars.left, bars.top, dp(16) + bars.right, 0)
            top.layoutParams = top.layoutParams.apply { height = dp(72) + bars.top }
            body.setPadding(bars.left, 0, bars.right, 0)
            listOf(scroll, detailScroll).forEach { it.setPadding(0, 0, 0, bottom); it.clipToPadding = false }
            insets
        }
    }

    /** Card columns for the left side; 0 means it is too narrow for two cards and shows a list. */
    private var gridColumns = 1
    private fun columnsFor(width: Int) = ((width - dp(36)) / dp(280)).let { if (it < 2) 0 else minOf(it, 4) }

    /** Lays [items] out in rows of [gridColumns] equal cells. */
    private fun grid(items: List<View>) {
        val gridColumns = gridColumns.coerceAtLeast(1)
        items.chunked(gridColumns).forEach { row ->
            listColumn.addView(LinearLayout(activity).apply {
                row.forEachIndexed { index, view -> addView(view, LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = dp(12) }) }
                repeat(gridColumns - row.size) { addView(View(activity), LinearLayout.LayoutParams(0, 0, 1f).apply { marginStart = dp(12) }) }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        }
    }

    /**
     * A connection card for the wide grid: header picture (or color) band, icon, name, target, state,
     * and what it opens. A click selects the card and shows its details in the right pane; the chips
     * open things directly.
     */
    private fun gridCard(connection: Connection, windows: List<RuntimeWindow>): View {
        val bandHeight = dp(72)
        val state = state(windows)
        val band = View(activity).apply {
            background = BackdropFadeDrawable(backdropImage(connection), connection.backdropDim, backdropTint(connection), surface.card, bandHeight)
        }
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(44), dp(14), dp(12))
            addView(LinearLayout(activity).apply {
                gravity = Gravity.BOTTOM
                addView(ImageView(activity).apply { setImageDrawable(icon(connection, 44)) }, LinearLayout.LayoutParams(dp(44), dp(44)))
                addView(View(activity), LinearLayout.LayoutParams(0, 0, 1f))
                state?.let { addView(badge(it), LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(2) }) }
            })
            addView(text(connection.name, 16f, surface.ink, bold = true).apply { setPadding(0, dp(8), 0, 0) })
            addView(mono(target(connection)))
            addView(LinearLayout(activity).apply {
                setPadding(0, dp(10), 0, 0)
                val chips = buildList {
                    add(Triple(HeaderIcon.WINDOW, if (windows.isEmpty()) activity.getString(R.string.tab_add_editor) else focusLabel(windows.first())) {
                        if (windows.isEmpty()) actions.open(connection) else focus(windows.first())
                    })
                    if (connection.kind == Kind.SSH) {
                        add(Triple(HeaderIcon.TERMINAL, activity.getString(R.string.tab_terminal)) { actions.terminal(connection) })
                        add(Triple(HeaderIcon.FOLDER, activity.getString(R.string.tab_files)) { actions.files(connection) })
                    }
                }
                chips.forEachIndexed { index, (chipIcon, label, run) ->
                    val spread = chips.size > 1
                    addView(cardChip(chipIcon, label, connection.name, run),
                        LinearLayout.LayoutParams(-2, dp(32), if (spread) 1f else 0f).apply { if (index > 0) marginStart = dp(6) })
                }
            })
        }
        val selected = connection.id == selectedId
        return FrameLayout(activity).apply {
            background = RippleDrawable(ColorStateList.valueOf(0x337faaff), GradientDrawable().apply {
                setColor(surface.card); cornerRadius = dp(16).toFloat()
                setStroke(dp(if (selected) 2 else 1), if (selected) surface.accent else surface.line)
            }, null)
            clipToOutline = true
            isFocusable = true; isSelected = selected
            contentDescription = "${connection.name} · ${kindLabel(connection)}"; tooltipText = target(connection)
            addView(band, FrameLayout.LayoutParams(-1, bandHeight))
            addView(body, FrameLayout.LayoutParams(-1, -2))
            setOnClickListener { if (selectedId != connection.id) { selectedId = connection.id; refresh() } }
            setOnLongClickListener { actions.edit(connection); true }
        }
    }

    /** The narrow left side's row: icon, name, state and target; a click selects it like a card. */
    private fun listRow(connection: Connection, state: HeaderStatus.State?) = LinearLayout(activity).apply {
        val selected = connection.id == selectedId
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(72); setPadding(dp(14), dp(12), dp(14), dp(12))
        background = RippleDrawable(ColorStateList.valueOf(0x337faaff), GradientDrawable().apply {
            setColor(surface.card); cornerRadius = dp(14).toFloat()
            setStroke(dp(if (selected) 2 else 1), if (selected) surface.accent else surface.line)
        }, null)
        isFocusable = true; isSelected = selected
        contentDescription = "${connection.name} · ${kindLabel(connection)}"; tooltipText = target(connection)
        setOnClickListener { if (selectedId != connection.id) { selectedId = connection.id; refresh() } }
        setOnLongClickListener { actions.edit(connection); true }
        addView(ImageView(activity).apply { setImageDrawable(icon(connection, 42)) }, LinearLayout.LayoutParams(dp(42), dp(42)))
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(text(connection.name, 15f, surface.ink, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                state?.let { addView(badge(it), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) }) }
            })
            addView(mono(target(connection)))
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private fun cardChip(chipIcon: HeaderIcon, label: String, name: String, run: () -> Unit) = TextView(activity).apply {
        text = label; textSize = 12f; setTextColor(surface.ink); gravity = Gravity.CENTER
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(8), 0, dp(8), 0)
        setCompoundDrawablesRelativeWithIntrinsicBounds(HeaderIconDrawable(chipIcon, surface.accent, dp(14)), null, null, null)
        compoundDrawablePadding = dp(5)
        background = ripple(surface.raised, 16)
        isFocusable = true
        contentDescription = "$label · $name"
        setOnClickListener { run() }
    }

    // ---------- data ----------

    private class Snapshot(val connections: List<Connection>, val windows: List<RuntimeWindow>, val forwards: List<RuntimeForward>)

    private fun snapshot(): Snapshot {
        val tasks = runCatching { activity.getSystemService(ActivityManager::class.java).appTasks }.getOrDefault(emptyList())
        val taskIds = tasks.mapNotNull { runCatching { taskId(it.taskInfo) }.getOrNull() }.toSet()
        return Snapshot(store.getAll(), RuntimeState.store.snapshotWindows().filter { it.taskId in taskIds }, RuntimeState.store.snapshotForwards())
    }

    @Suppress("DEPRECATION")
    private fun taskId(info: ActivityManager.RecentTaskInfo) = if (Build.VERSION.SDK_INT >= 29) info.taskId else info.id

    /** "Terminal · home-server" for terminal and file tabs; editors keep the connection name. */
    private fun windowLabel(window: RuntimeWindow) = when (com.example.dexcode.tabs.TabKind.forType(window.type)) {
        com.example.dexcode.tabs.TabKind.TERMINAL -> activity.getString(R.string.tab_terminal) + " · " + window.title
        com.example.dexcode.tabs.TabKind.FILES -> activity.getString(R.string.tab_files) + " · " + window.title
        else -> window.title
    }

    /** Shows that tab, switching tabs inside its window when needed. */
    private fun focus(window: RuntimeWindow) {
        val host = elsewhere(window)
        if (host != null) com.example.dexcode.tabs.TabHosts.moveWindowHere(host, activity)
        else if (!com.example.dexcode.tabs.TabHosts.focus(window.id)) focus(window.taskId)
    }

    /** The window holding this tab when it is on another display, where showing it would be no use here. */
    private fun elsewhere(window: RuntimeWindow) = com.example.dexcode.tabs.TabHosts.hostOf(window.id)
        ?.takeIf { com.example.dexcode.tabs.TabHosts.elsewhere(it, activity) }

    private fun focusLabel(window: RuntimeWindow) =
        activity.getString(if (elsewhere(window) != null) R.string.window_move_here else R.string.launcher_bring_front)

    private fun focus(taskId: Int) {
        val moved = runCatching {
            activity.getSystemService(ActivityManager::class.java).appTasks.firstOrNull { taskId(it.taskInfo) == taskId }
                ?.also { it.moveToFront() } != null
        }.getOrDefault(false)
        if (!moved) Toast.makeText(activity, R.string.header_window_unavailable, Toast.LENGTH_SHORT).show()
    }

    private fun matches(connection: Connection) = filter.isBlank() || listOf(connection.name, connection.sshHost, connection.workspacePath,
        if (connection.kind == Kind.WEB) ConnectionDiagnostics.safeTarget(connection.url) else "SSH").any { it.contains(filter.trim(), true) }

    private fun icon(connection: Connection, sizeDp: Int): ConnectionIconDrawable {
        val signature = ConnectionAppearance.signature(connection)
        val image = if (connection.iconImageVersion == 0L) null else iconImages.getOrPut(signature) {
            ConnectionImages.load(activity.applicationContext, connection.id, ConnectionImages.Slot.ICON, connection.iconImageVersion)
        }
        return ConnectionIconDrawable(ConnectionAppearance.resolve(connection), image, dp(sizeDp))
    }

    private val backdrops = mutableMapOf<String, Bitmap?>()

    /** The connection's header picture faded in behind the top of its details, or its color as a wash. */
    private fun detailBackdrop(connection: Connection, heightDp: Int) =
        BackdropFadeDrawable(backdropImage(connection), connection.backdropDim, backdropTint(connection), surface.background, dp(heightDp), cover = .45f)

    private fun backdropImage(connection: Connection) = if (connection.backdropVersion == 0L) null
        else backdrops.getOrPut("${connection.id}|${connection.backdropVersion}") {
            ConnectionImages.load(activity.applicationContext, connection.id, ConnectionImages.Slot.BACKDROP, connection.backdropVersion)
        }

    private fun backdropTint(connection: Connection): Int {
        val tint = ConnectionAppearance.palette[ConnectionAppearance.resolve(connection).color].first
        return if (surface.dark) lighten(tint) else tint
    }

    private fun lighten(color: Int) = Color.rgb((Color.red(color) + 255) / 2, (Color.green(color) + 255) / 2, (Color.blue(color) + 255) / 2)

    private fun target(connection: Connection) = if (connection.kind == Kind.SSH)
        "${connection.sshUsername}@${connection.sshHost} · ${connection.workspacePath.ifBlank { "~" }}"
    else ConnectionDiagnostics.safeTarget(connection.url).substringBefore(" (")

    private fun kindLabel(connection: Connection) = activity.getString(when {
        connection.kind == Kind.SSH -> R.string.ssh_workspace_type
        UrlUtils.isVsCodeTunnelUrl(connection.url) -> R.string.header_kind_tunnel
        else -> R.string.web_url_type
    })

    private fun lastUsed(connection: Connection): String = if (connection.lastUsedAt <= 0L) activity.getString(R.string.launcher_never_used)
        else DateUtils.getRelativeTimeSpanString(connection.lastUsedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

    /** The best state among a connection's windows: any ready window means "connected". */
    private fun state(windows: List<RuntimeWindow>): HeaderStatus.State? {
        if (windows.isEmpty()) return null
        val states = windows.map { HeaderStatus.classify(it.phase) }
        return states.firstOrNull { it == HeaderStatus.State.READY } ?: states.first()
    }

    private fun badge(state: HeaderStatus.State) = text(activity.getString(
        if (state == HeaderStatus.State.READY) R.string.launcher_connected else state.label), 11f,
        if (state == HeaderStatus.State.READY) surface.success else HeaderStatus.color(state, surface.dark), bold = true).apply {
        val color = if (state == HeaderStatus.State.READY) surface.success else HeaderStatus.color(state, surface.dark)
        setPadding(dp(8), dp(2), dp(8), dp(2))
        background = shape(Color.argb(38, Color.red(color), Color.green(color), Color.blue(color)), 10)
    }

    // ---------- refresh ----------

    fun refresh() {
        if (!::listColumn.isInitialized) return
        val data = snapshot()
        val sessions = SessionHistory.recent(activity).take(3)
        val signature = listOf(data.connections, data.windows, data.forwards, filter, selectedId, sessions.map { it.id to it.updatedAt },
            data.windows.map { elsewhere(it) != null })
        summaries.forEach { it.text = data.windows.map { it.taskId }.distinct().size.let { windows -> activity.getString(R.string.windows_panel_summary, activity.resources.getQuantityString(R.plurals.window_count, windows, windows), activity.resources.getQuantityString(R.plurals.forward_count, data.forwards.size, data.forwards.size)) } }
        if (signature == lastSnapshot) return
        lastSnapshot = signature
        listColumn.removeAllViews()
        detailViews.forEach { it.visibility = if (data.connections.isEmpty()) View.GONE else View.VISIBLE }
        if (data.connections.isEmpty()) {
            listColumn.addView(emptyState())
            return
        }
        val byConnection = data.windows.groupBy { it.connectionId }
        val sorted = data.connections.filter(::matches).sortedWith(
            compareByDescending<Connection> { it.lastUsedAt }.thenBy { it.name.lowercase(Locale.getDefault()) })
        if (wide) {
            gridColumns = columnsFor(listColumn.width.takeIf { it > 0 }
                ?: (activity.resources.displayMetrics.widthPixels - dp((activity.resources.configuration.screenWidthDp * 0.42f).toInt().coerceIn(340, 640))))
            if (sessions.isNotEmpty() && filter.isBlank()) {
                sectionTitle(R.string.launcher_recent_sessions)
                val byId = data.connections.associateBy { it.id }
                grid(sessions.map { sessionCard(it, byId) })
            }
            sectionTitle(R.string.launcher_recent)
            if (sorted.isEmpty()) listColumn.addView(text(activity.getString(R.string.home_no_matches), 14f, surface.muted).apply { setPadding(dp(4), dp(12), 0, 0) })
            if (selectedId == null || sorted.none { it.id == selectedId }) selectedId = sorted.firstOrNull()?.id
            if (gridColumns > 0) grid(sorted.map { gridCard(it, byConnection[it.id].orEmpty()) })
            else sorted.forEach { listColumn.addView(listRow(it, state(byConnection[it.id].orEmpty())), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }) }
            otherWindows(byConnection[null].orEmpty())
            renderDetail(sorted.firstOrNull { it.id == selectedId }, data)
        } else {
            val running = data.connections.filter { byConnection[it.id].orEmpty().isNotEmpty() }
            if (running.isNotEmpty() || byConnection[null].orEmpty().isNotEmpty()) {
                sectionTitle(R.string.launcher_running)
                running.forEach { connection ->
                    val windows = byConnection[connection.id].orEmpty()
                    val windowIds = windows.map { it.id }.toSet()
                    listColumn.addView(runningCard(connection, windows, data.forwards.filter { it.windowId in windowIds }, data),
                        LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
                }
                otherWindows(byConnection[null].orEmpty())
            }
            recentSessions(sessions, data.connections)
            sectionTitle(R.string.launcher_saved)
            if (sorted.isEmpty()) listColumn.addView(text(activity.getString(R.string.home_no_matches), 14f, surface.muted).apply { setPadding(dp(4), dp(8), 0, 0) })
            else listColumn.addView(savedCard(sorted, data))
            listColumn.addView(text(activity.getString(R.string.launcher_long_press_hint), 12f, surface.muted).apply { setPadding(dp(4), dp(8), 0, 0) })
        }
    }

    /** Window sets of earlier sessions, each reopened in one tap. */
    private fun recentSessions(sessions: List<SessionHistory.Session>, connections: List<Connection>) {
        if (sessions.isEmpty() || filter.isNotBlank()) return
        sectionTitle(R.string.launcher_recent_sessions)
        val byId = connections.associateBy { it.id }
        sessions.forEach { session ->
            listColumn.addView(sessionCard(session, byId), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun sessionCard(session: SessionHistory.Session, byId: Map<String, Connection>) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64); setPadding(dp(14), dp(10), dp(6), dp(10))
        background = shape(surface.card, 14, surface.line)
        val owners = session.windows.flatMap { it.tabs }.mapNotNull { byId[it.connectionId] }.distinctBy { it.id }
        // Up to three connection icons, overlapping like a stack of windows.
        addView(FrameLayout(activity).apply {
            owners.take(3).forEachIndexed { index, owner ->
                addView(ImageView(activity).apply {
                    setImageDrawable(icon(owner, 30)); elevation = (3 - index).toFloat()
                }, FrameLayout.LayoutParams(dp(30), dp(30)).apply { leftMargin = dp(20) * index })
            }
        }, LinearLayout.LayoutParams(dp(30) + dp(20) * (owners.take(3).size - 1).coerceAtLeast(0), dp(30)))
        val windows = activity.resources.getQuantityString(R.plurals.window_count, session.windows.size, session.windows.size)
        val tabs = activity.resources.getQuantityString(R.plurals.session_count, session.tabCount, session.tabCount)
        val names = owners.joinToString(", ") { it.name }
        val time = DateUtils.getRelativeTimeSpanString(session.updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0)
            addView(text(activity.getString(R.string.windows_panel_summary, windows, tabs), 14f, surface.ink, bold = true))
            addView(text(listOf(names, time).filter { it.isNotBlank() }.joinToString(" · "), 12f, surface.muted))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(pillButton(activity.getString(R.string.session_restore), primary = true) {
            if (!SessionHistory.restore(activity, session)) Toast.makeText(activity, R.string.session_restore_failed, Toast.LENGTH_SHORT).show()
            lastSnapshot = null; refresh()
        }.apply { minHeight = dp(36); textSize = 13f })
        addView(iconButton(HeaderIcon.CLOSE, activity.getString(R.string.session_forget), surface.muted) {
            SessionHistory.forget(activity, session.id); lastSnapshot = null; refresh()
        }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(2) })
        contentDescription = "${activity.getString(R.string.windows_panel_summary, windows, tabs)} · $names · $time"
    }

    private fun sectionTitle(label: Int) = listColumn.addView(text(activity.getString(label), 12f, surface.muted, bold = true).apply {
        letterSpacing = .05f; setPadding(dp(4), dp(10), 0, dp(8))
        ViewCompat.setAccessibilityHeading(this, true)
    })

    private fun emptyState() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(surface.card, 18, surface.line)
        setPadding(dp(20), dp(20), dp(20), dp(20))
        addView(text(activity.getString(R.string.home_start_title), 21f, surface.ink, bold = true).apply { maxLines = 3 })
        addView(text(activity.getString(R.string.home_start_description), 14f, surface.muted).apply { maxLines = 6 },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(18) })
        addView(pillButton(activity.getString(R.string.home_add_ssh), primary = true) { actions.create(Kind.SSH) })
        addView(pillButton(activity.getString(R.string.home_add_url), primary = false) { actions.create(Kind.WEB) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    private fun otherWindows(windows: List<RuntimeWindow>) {
        if (windows.isEmpty()) return
        sectionTitle(R.string.launcher_other_windows)
        windows.forEach { window ->
            listColumn.addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56); setPadding(dp(14), dp(6), dp(8), dp(6))
                background = shape(surface.card, 14, surface.line)
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(window.title, 14f, surface.ink, bold = true))
                    addView(text(window.type, 12f, surface.muted))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(pillButton(focusLabel(window), primary = false) { focus(window) })
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun runningCard(connection: Connection, windows: List<RuntimeWindow>, forwards: List<RuntimeForward>, data: Snapshot) =
        LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(surface.card, 18, surface.line)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(activity).apply { setImageDrawable(icon(connection, 48)) }, LinearLayout.LayoutParams(dp(48), dp(48)))
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                    addView(LinearLayout(activity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(text(connection.name, 16f, surface.ink, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                        state(windows)?.let { addView(badge(it), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) }) }
                    })
                    addView(mono(target(connection)))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
            addView(LinearLayout(activity).apply {
                setPadding(0, dp(12), 0, 0)
                addView(chip(activity.resources.getQuantityString(R.plurals.session_count, windows.size, windows.size)))
                forwards.filter { !it.editor && it.remotePort != null }.take(2).forEach { addView(chip(activity.getString(R.string.launcher_forward_chip, it.remotePort!!))) }
            })
            addView(LinearLayout(activity).apply {
                setPadding(0, dp(12), 0, 0)
                addView(pillButton(activity.getString(R.string.launcher_details), primary = false) { showDetailDialog(connection, data) },
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(pillButton(focusLabel(windows.first()), primary = true) { focus(windows.first()) },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            })
        }

    private fun chip(label: String) = text(label, 12f, surface.accent).apply {
        setPadding(dp(10), dp(5), dp(10), dp(5))
        background = shape(surface.selected, 12)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
    }

    /** The phone's saved list: a tap opens the details sheet (as a card click does on wide windows). */
    private fun savedCard(connections: List<Connection>, data: Snapshot) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(surface.card, 18, surface.line)
        clipToOutline = true
        connections.forEachIndexed { index, connection ->
            if (index > 0) addView(View(activity).apply { setBackgroundColor(surface.line) }, LinearLayout.LayoutParams(-1, dp(1)).apply { marginStart = dp(72) })
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(68); setPadding(dp(14), dp(10), dp(4), dp(10))
                background = ripple(Color.TRANSPARENT, 0)
                isFocusable = true
                contentDescription = "${connection.name} · ${kindLabel(connection)}"
                setOnClickListener { showDetailDialog(connection, data) }
                setOnLongClickListener { actions.edit(connection); true }
                addView(ImageView(activity).apply { setImageDrawable(icon(connection, 44)) }, LinearLayout.LayoutParams(dp(44), dp(44)))
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(4), 0)
                    addView(LinearLayout(activity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(text(connection.name, 15f, surface.ink, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                    })
                    addView(text("${kindLabel(connection)} · ${lastUsed(connection)}", 12f, surface.muted))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (connection.kind == Kind.SSH) addView(iconButton(HeaderIcon.TERMINAL, activity.getString(R.string.launcher_terminal), surface.muted) {
                    actions.terminal(connection)
                }, LinearLayout.LayoutParams(dp(44), dp(44)))
                if (connection.kind == Kind.SSH) addView(iconButton(HeaderIcon.FOLDER, activity.getString(R.string.home_open_files), surface.muted) {
                    actions.files(connection)
                }, LinearLayout.LayoutParams(dp(44), dp(44)))
            })
        }
    }

    // ---------- details (the right pane on wide windows; an action sheet on phones) ----------

    private fun renderDetail(connection: Connection?, data: Snapshot) {
        val pane = detailPane ?: return
        pane.removeAllViews()
        val backdrop = connection?.let { detailBackdrop(it, 320) }
        pane.background = backdrop
        pane.setPadding(dp(24), dp(if (backdrop?.hasImage == true) 120 else 24), dp(24), dp(32))
        if (connection == null) {
            pane.addView(text(activity.getString(R.string.home_no_matches), 14f, surface.muted).apply { setPadding(0, dp(24), 0, 0) })
            return
        }
        detailInto(pane, connection, data, columns = detailColumns) {}
    }

    private fun showDetailDialog(connection: Connection, data: Snapshot) {
        val backdrop = detailBackdrop(connection, 240)
        val holder = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(if (backdrop.hasImage) 96 else 20), dp(20), dp(8))
            background = backdrop
        }
        lateinit var dialog: AlertDialog
        detailInto(holder, connection, data, columns = 1) { dialog.dismiss() }
        val scroll = ScrollView(activity).apply {
            addView(holder)
            // Round the picture's top corners to the dialog's.
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height + dp(24), dp(24).toFloat())
            }
            clipToOutline = true
        }
        dialog = AlertDialog.Builder(activity).setView(scroll)
            .setPositiveButton(android.R.string.ok, null).show().also { surface.style(it) }
    }

    private fun detailInto(pane: LinearLayout, connection: Connection, data: Snapshot, columns: Int, done: () -> Unit) {
        val windows = data.windows.filter { it.connectionId == connection.id }
        val windowIds = windows.map { it.id }.toSet()
        val forwards = data.forwards.filter { it.windowId in windowIds }
        pane.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(activity).apply { setImageDrawable(icon(connection, 52)) }, LinearLayout.LayoutParams(dp(52), dp(52)))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(8), 0)
                addView(LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(text(connection.name, if (columns > 1) 24f else 20f, surface.ink, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(chip(kindLabel(connection)))
                })
                addView(mono(target(connection)).apply { textSize = 13f })
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        // The actions stay on one line and scroll sideways when the pane or sheet is too narrow.
        pane.clipToPadding = false
        val actionsRow = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        pane.addView(android.widget.HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false; isFillViewport = false
            // Runs to the pane's edges so buttons slide out under them, not under its padding.
            setPadding(pane.paddingLeft, dp(16), pane.paddingRight, dp(4)); clipToPadding = false
            addView(actionsRow)
        }, LinearLayout.LayoutParams(-1, -2).apply { marginStart = -pane.paddingLeft; marginEnd = -pane.paddingRight })
        // The main action comes first so it is in view before any sideways scrolling.
        actionsRow.apply {
            addView(pillButton(if (windows.isEmpty()) {
                activity.getString(if (connection.kind == Kind.SSH) R.string.home_open_editor else R.string.home_open_web)
            } else focusLabel(windows.first()), primary = true) {
                done(); if (windows.isEmpty()) actions.open(connection) else focus(windows.first())
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            if (connection.kind == Kind.SSH) addView(pillButton(activity.getString(R.string.launcher_terminal), primary = false) {
                done(); actions.terminal(connection)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            if (connection.kind == Kind.SSH) addView(pillButton(activity.getString(R.string.home_open_files), primary = false) {
                done(); actions.files(connection)
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            addView(pillButton(activity.getString(R.string.new_window), primary = false) { done(); actions.open(connection) },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
            addView(iconButton(HeaderIcon.EDIT, activity.getString(R.string.edit), surface.muted) { done(); actions.edit(connection) }.apply {
                background = ripple(surface.card, 22, surface.line)
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        val cards = listOf(windowsCard(windows), infoCard(connection), forwardsCard(forwards))
        if (columns > 1) {
            pane.addView(LinearLayout(activity).apply {
                setPadding(0, dp(12), 0, 0)
                addView(cards[0], LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
                addView(cards[1], LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            })
            pane.addView(cards[2], LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        } else cards.forEach { pane.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }) }
        if (forwards.any { it.kind == ForwardKind.SSH }) pane.addView(text(activity.getString(R.string.forward_lifetime_hint), 12f, surface.muted).apply {
            maxLines = 4; setPadding(dp(4), dp(10), 0, 0)
        })
    }

    private fun card(title: Int, count: String? = null) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(surface.card, 16, surface.line)
        setPadding(dp(18), dp(16), dp(18), dp(16))
        addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(8))
            addView(text(activity.getString(title), 15f, surface.ink, bold = true).apply { ViewCompat.setAccessibilityHeading(this, true) },
                LinearLayout.LayoutParams(0, -2, 1f))
            count?.let { addView(text(it, 12f, surface.muted)) }
        })
    }

    private fun windowsCard(windows: List<RuntimeWindow>) = card(R.string.launcher_open_windows, windows.size.toString()).apply {
        if (windows.isEmpty()) addView(text(activity.getString(R.string.no_active_windows), 13f, surface.muted).apply { maxLines = 3 })
        windows.forEach { window ->
            val state = HeaderStatus.classify(window.phase)
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(44); setPadding(dp(12), 0, dp(12), 0)
                background = ripple(surface.background, 10)
                isFocusable = true; setOnClickListener { focus(window) }
                contentDescription = "${windowLabel(window)} · ${activity.getString(state.label)}"
                addView(View(activity).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(HeaderStatus.color(state, surface.dark)) } },
                    LinearLayout.LayoutParams(dp(8), dp(8)))
                addView(text("${windowLabel(window)} · ${activity.getString(state.label)}", 14f, surface.ink).apply { setPadding(dp(12), 0, dp(8), 0) },
                    LinearLayout.LayoutParams(0, -2, 1f))
                addView(text(focusLabel(window), 12f, surface.accent, bold = true))
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
    }

    private fun infoCard(connection: Connection) = card(R.string.launcher_connection_info).apply {
        val rows = buildList {
            add(activity.getString(R.string.header_detail_kind) to kindLabel(connection))
            add(activity.getString(R.string.launcher_target) to target(connection))
            if (connection.kind == Kind.SSH) {
                add(activity.getString(R.string.launcher_remote_port) to "127.0.0.1:${connection.remotePort} · SSH ${connection.sshPort}")
                if (connection.remoteCommandPrefix.isNotBlank()) add(activity.getString(R.string.launcher_command_prefix) to connection.remoteCommandPrefix)
            }
            add(activity.getString(R.string.launcher_last_used) to lastUsed(connection))
        }
        rows.forEach { (label, value) ->
            addView(LinearLayout(activity).apply {
                setPadding(0, dp(4), 0, dp(4))
                addView(text(label, 13f, surface.muted), LinearLayout.LayoutParams(dp(120), -2))
                addView(text(value, 13f, surface.ink).apply { ellipsize = TextUtils.TruncateAt.MIDDLE }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
    }

    private fun forwardsCard(forwards: List<RuntimeForward>) = card(R.string.launcher_forwards, forwards.size.toString()).apply {
        if (forwards.isEmpty()) addView(text(activity.getString(R.string.no_active_forwards), 13f, surface.muted).apply { maxLines = 3 })
        forwards.forEach { forward ->
            val kind = activity.getString(when {
                forward.kind == ForwardKind.PROXY_URL -> R.string.proxy_url_status
                forward.editor -> R.string.header_forward_editor
                else -> R.string.launcher_kind_dev
            })
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(52); setPadding(0, dp(4), 0, dp(4))
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(forward.remotePort?.let { ":$it · $kind" } ?: kind, 14f, surface.ink, bold = true).apply { typeface = Typeface.MONOSPACE })
                    addView(mono(forward.url + if (forward.fixed) " · " + activity.getString(R.string.fixed_port_label) else ""))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (forward.editor) addView(text(activity.getString(R.string.header_forward_protected), 12f, surface.muted))
                else {
                    addView(smallButton(activity.getString(R.string.home_open_preview), surface.ink) {
                        activity.startActivity(PortActivity.intent(activity, forward.url, forward.connectionName))
                    })
                    addView(smallButton(activity.getString(R.string.copy_address), surface.ink) { copyForwardUrl(activity, forward.url) })
                    addView(smallButton(activity.getString(if (forward.kind == ForwardKind.PROXY_URL) R.string.remove_url else R.string.stop_forward), surface.danger) {
                        runCatching { RuntimeState.store.stop(forward) }
                            .onFailure { Toast.makeText(activity, it.message, Toast.LENGTH_LONG).show() }
                        lastSnapshot = null; refresh()
                    })
                }
            })
        }
    }

    private fun smallButton(label: String, color: Int, run: () -> Unit) = text(label, 12f, color, bold = true).apply {
        gravity = Gravity.CENTER; minHeight = dp(36); setPadding(dp(12), 0, dp(12), 0)
        background = ripple(Color.TRANSPARENT, 18, surface.line)
        isFocusable = true; setOnClickListener { run() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) }
    }
}
