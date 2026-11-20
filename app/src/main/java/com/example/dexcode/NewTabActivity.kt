package com.example.dexcode

import android.app.ActivityManager
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionImages
import com.example.dexcode.data.ConnectionStore
import com.example.dexcode.data.Kind
import com.example.dexcode.runtime.RuntimeState
import com.example.dexcode.tabs.TabHosts
import com.example.dexcode.tabs.TabKind
import com.example.dexcode.tabs.TabSpec
import com.example.dexcode.tabs.WorkspaceHostActivity
import com.example.dexcode.tabs.WorkspaceTab
import com.example.dexcode.ui.AppSurface
import com.example.dexcode.ui.BackdropFadeDrawable
import com.example.dexcode.ui.ConnectionAppearance
import com.example.dexcode.ui.ConnectionIcons
import com.example.dexcode.ui.HeaderIcon
import com.example.dexcode.ui.HeaderIconDrawable
import com.example.dexcode.ui.ShortcutHelp
import com.example.dexcode.ui.TabHeader
import com.example.dexcode.util.dp
import java.util.concurrent.Executors

/** A window that opens with a new tab (the header's "New window"). */
class NewTabActivity : WorkspaceHostActivity() {
    override val initialKind = TabKind.NEW_TAB
}

/**
 * The page a "+" opens, like a browser's speed dial: the connection the user came from first (its
 * VS Code, terminal and files), then every connection as a card with its header picture. Picking
 * something turns this tab into it, in place.
 */
class NewTabTab : WorkspaceTab() {
    private val executor = Executors.newSingleThreadExecutor()
    private val backdrops = mutableMapOf<String, Bitmap?>()
    private lateinit var surface: AppSurface
    private lateinit var root: LinearLayout
    private lateinit var grid: LinearLayout
    private lateinit var originSection: LinearLayout
    private lateinit var search: android.widget.EditText
    private lateinit var header: TabHeader
    private var connections: List<Connection> = emptyList()
    private var columns = 0

    private val act get() = requireActivity() as WorkspaceHostActivity
    private fun dp(value: Int) = act.dp(value)
    private val origin get() = extras.getString(TabSpec.EXTRA_ORIGIN)?.let { id -> connections.firstOrNull { it.id == id } }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        surface = AppSurface(act, act.getSharedPreferences("desktop_header", 0).getBoolean("dark", true))
        connections = ConnectionStore(act).getAll().sortedByDescending { it.lastUsedAt }
        buildLayout()
        render()
        return root
    }

    override fun onTabShown() {
        if (!::surface.isInitialized) return
        val label = getString(R.string.tab_new)
        act.title = label
        @Suppress("DEPRECATION")
        act.setTaskDescription(ActivityManager.TaskDescription(label))
        applyWindow()
        header.render()
        // With a hardware keyboard (DeX) typing filters at once; phones keep the soft keyboard closed.
        if (resources.configuration.keyboard != Configuration.KEYBOARD_NOKEYS) search.requestFocus()
    }

    override fun onStart() {
        super.onStart()
        if (::header.isInitialized) header.start()
    }

    override fun onStop() {
        if (::header.isInitialized) header.stop()
        super.onStop()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun applyWindow() {
        val light = !surface.dark
        WindowCompat.getInsetsController(act.window, act.window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        if (Build.VERSION.SDK_INT >= 35) {
            val mask = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
            act.window.insetsController?.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or
                if (light) WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS else 0, mask)
        }
    }

    // ---------- layout ----------

    private fun buildLayout() {
        header = TabHeader(this, surface, false, getString(R.string.tab_new))
        header.setTitle(getString(R.string.tab_new), getString(R.string.tab_new_hint), null)

        search = surface.input(getString(R.string.tab_new_search)).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(HeaderIconDrawable(HeaderIcon.SEARCH, surface.muted, dp(18)), null, null, null)
            compoundDrawablePadding = dp(10)
            background = surface.shape(surface.card, 24)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) = render()
            })
            setOnEditorActionListener { _, _, event ->
                // Enter opens the first match.
                if (isAdded && (event == null || event.action == android.view.KeyEvent.ACTION_DOWN)) filtered().firstOrNull()?.let { open(editorKind(it), it) }
                true
            }
        }
        originSection = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        grid = object : LinearLayout(act) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                // Columns and the quick tiles follow the width.
                if (w > 0 && w != oldw) post { render() }
            }
        }.apply { orientation = LinearLayout.VERTICAL }

        val content = object : LinearLayout(act) {
            // Readable on a 4K desktop: the page stays at most 1080dp wide, centered.
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val max = dp(1080)
                val spec = if (MeasureSpec.getSize(widthMeasureSpec) > max) MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY) else widthMeasureSpec
                super.onMeasure(spec, heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(32))
            addView(surface.label(getString(R.string.tab_new), 26f).apply { setTypeface(null, Typeface.BOLD) })
            addView(surface.label(getString(R.string.tab_new_hint), 14f, secondary = true).apply { setPadding(0, dp(2), 0, dp(16)) })
            addView(search, LinearLayout.LayoutParams(-1, -2))
            addView(originSection, LinearLayout.LayoutParams(-1, -2))
            addView(grid, LinearLayout.LayoutParams(-1, -2))
            addView(LinearLayout(act).apply {
                setPadding(0, dp(20), 0, 0)
                addView(pill(HeaderIcon.CONNECTIONS, getString(R.string.connections)) {
                    MainActivity.show(act)
                })
            })
        }
        val scroll = ScrollView(act).apply {
            isFillViewport = true
            addView(FrameLayout(act).apply {
                addView(content, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL))
            })
        }
        root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(header.view, LinearLayout.LayoutParams(-1, dp(48)))
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        // The standard tab window (docs/tab-layout.md); a new tab has no picture, so the band is the header color.
        WindowCompat.setDecorFitsSystemWindows(act.window, false)
        val caption = com.example.dexcode.ui.CaptionHeader(root, header.view, 0)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val band = caption.apply(insets)
            view.background = com.example.dexcode.ui.HeaderBandDrawable(null, 0, surface.chrome, surface.background, band)
            WindowInsetsCompat.CONSUMED
        }
        root.background = com.example.dexcode.ui.HeaderBandDrawable(null, 0, surface.chrome, surface.background, dp(48))
    }

    // ---------- content ----------

    private fun filtered(): List<Connection> {
        val query = search.text.toString().trim()
        if (query.isEmpty()) return connections.filter { it.id != origin?.id }
        return connections.filter { connection ->
            listOf(connection.name, connection.url, connection.sshHost, connection.workspacePath, ConnectionAppearance.folderLabel(connection))
                .any { it.contains(query, ignoreCase = true) }
        }
    }

    private fun columnsFor(width: Int) = (width / dp(270)).coerceIn(1, 4)

    private fun render() {
        if (!::grid.isInitialized) return
        val query = search.text.toString().trim()
        originSection.removeAllViews()
        val from = origin
        if (from != null && query.isEmpty()) {
            originSection.addView(sectionLabel(getString(R.string.tab_add_this_connection) + " · " + from.name))
            val tiles = actions(from)
            val available = grid.width.takeIf { it > 0 } ?: (resources.configuration.screenWidthDp * resources.displayMetrics.density).toInt() - dp(40)
            // 176dp each, narrower when the window cannot fit them side by side.
            val tileWidth = minOf(dp(176), (available - dp(10) * (tiles.size - 1)) / tiles.size)
            originSection.addView(LinearLayout(act).apply {
                tiles.forEachIndexed { index, (kind, label) ->
                    addView(quickTile(kind, label, from), LinearLayout.LayoutParams(tileWidth, -2).apply {
                        if (index > 0) marginStart = dp(10)
                    })
                }
            })
        }

        grid.removeAllViews()
        val items = filtered()
        if (connections.isEmpty() || items.isEmpty()) {
            grid.addView(surface.label(getString(if (connections.isEmpty()) R.string.tab_new_empty else R.string.tab_new_no_match), 14f, secondary = true).apply {
                setPadding(0, dp(28), 0, dp(8))
            })
            return
        }
        grid.addView(sectionLabel(getString(if (from != null && query.isEmpty()) R.string.tab_add_other_connection else R.string.connections)))
        columns = columnsFor(grid.width.takeIf { it > 0 } ?: (resources.configuration.screenWidthDp * resources.displayMetrics.density).toInt())
        items.chunked(columns).forEachIndexed { rowIndex, row ->
            grid.addView(LinearLayout(act).apply {
                row.forEachIndexed { index, connection ->
                    addView(card(connection), LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = dp(12) })
                }
                // Keep the last row's cards the same width as the rows above.
                repeat(columns - row.size) { addView(View(act), LinearLayout.LayoutParams(0, 0, 1f).apply { marginStart = dp(12) }) }
            }, LinearLayout.LayoutParams(-1, -2).apply { if (rowIndex > 0) topMargin = dp(12) })
        }
    }

    private fun sectionLabel(text: String) = surface.label(text, 12f, secondary = true).apply {
        setTypeface(null, Typeface.BOLD); letterSpacing = .04f
        setPadding(dp(2), dp(22), 0, dp(8))
    }

    private fun editorKind(connection: Connection) = if (connection.kind == Kind.SSH) TabKind.SSH_EDITOR else TabKind.WEB_EDITOR

    /** What a connection can open: VS Code always, and for SSH the terminal and the file manager. */
    private fun actions(connection: Connection) = buildList {
        add(editorKind(connection) to getString(R.string.tab_add_editor))
        if (connection.kind == Kind.SSH) {
            add(TabKind.TERMINAL to getString(R.string.tab_terminal))
            add(TabKind.FILES to getString(R.string.tab_files))
        }
    }

    private fun icon(kind: TabKind) = when (kind) {
        TabKind.TERMINAL -> HeaderIcon.TERMINAL
        TabKind.FILES -> HeaderIcon.FOLDER
        else -> HeaderIcon.WINDOW
    }

    private fun open(kind: TabKind, connection: Connection) {
        ConnectionStore(act).markLastUsed(connection.id)
        host.replaceTab(tabId, TabSpec(kind, connection.id))
    }

    /** A big button for the origin connection. */
    private fun quickTile(kind: TabKind, label: String, connection: Connection) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        minimumHeight = dp(84)
        setPadding(dp(10), dp(12), dp(10), dp(12))
        background = surface.ripple(surface.card)
        isFocusable = true
        contentDescription = "$label · ${connection.name}"; tooltipText = contentDescription
        addView(ImageView(act).apply { setImageDrawable(HeaderIconDrawable(icon(kind), surface.accent, dp(26))) }, LinearLayout.LayoutParams(dp(30), dp(30)))
        addView(surface.label(label, 14f).apply { setTypeface(null, Typeface.BOLD); setPadding(0, dp(6), 0, 0); gravity = Gravity.CENTER })
        setOnClickListener { open(kind, connection) }
    }

    /** A connection card: its header picture (or color) on top, icon, name, folder, and what it opens. */
    private fun card(connection: Connection): View {
        val band = View(act)
        val bandHeight = dp(72)
        val tint = tint(connection)
        band.background = BackdropFadeDrawable(null, connection.backdropDim, tint, surface.card, bandHeight)
        if (connection.backdropVersion != 0L) loadBackdrop(connection) { image ->
            if (image != null) band.background = BackdropFadeDrawable(image, connection.backdropDim, tint, surface.card, bandHeight)
        }
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(44), dp(14), dp(12))
            addView(ImageView(act).apply { setImageDrawable(ConnectionIcons.drawable(act, connection, 44)) }, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(TextView(act).apply {
                text = connection.name; textSize = 16f; setTypeface(null, Typeface.BOLD); setTextColor(surface.ink)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(8), 0, 0)
            })
            addView(TextView(act).apply {
                text = listOf(ConnectionAppearance.folderLabel(connection), hostName(connection)).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                textSize = 12f; setTextColor(surface.muted); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            addView(LinearLayout(act).apply {
                setPadding(0, dp(10), 0, 0)
                actions(connection).forEachIndexed { index, (kind, label) ->
                    // Several actions share the row: each keeps its label width plus an equal share of the rest.
                    val spread = actions(connection).size > 1
                    addView(chip(kind, label, connection), LinearLayout.LayoutParams(-2, dp(32), if (spread) 1f else 0f).apply { if (index > 0) marginStart = dp(6) })
                }
            })
        }
        return FrameLayout(act).apply {
            background = RippleDrawable(ColorStateList.valueOf(0x337faaff), surface.shape(surface.card, 16), null)
            clipToOutline = true
            isFocusable = true
            contentDescription = "${getString(R.string.tab_add_editor)} · ${connection.name}"; tooltipText = contentDescription
            addView(band, FrameLayout.LayoutParams(-1, bandHeight))
            addView(body, FrameLayout.LayoutParams(-1, -2))
            setOnClickListener { open(editorKind(connection), connection) }
        }
    }

    private fun chip(kind: TabKind, label: String, connection: Connection) = TextView(act).apply {
        text = label; textSize = 12f; setTextColor(surface.ink); gravity = Gravity.CENTER
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(8), 0, dp(8), 0)
        setCompoundDrawablesRelativeWithIntrinsicBounds(HeaderIconDrawable(icon(kind), surface.accent, dp(14)), null, null, null)
        compoundDrawablePadding = dp(5)
        background = RippleDrawable(ColorStateList.valueOf(0x337faaff), GradientDrawable().apply {
            setColor(surface.raised); cornerRadius = dp(16).toFloat()
        }, null)
        isFocusable = true
        contentDescription = "$label · ${connection.name}"
        setOnClickListener { open(kind, connection) }
    }

    private fun pill(icon: HeaderIcon, label: String, action: () -> Unit) = TextView(act).apply {
        text = label; textSize = 14f; setTextColor(surface.accent); setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER_VERTICAL; minHeight = dp(40)
        setPadding(dp(14), 0, dp(16), 0)
        setCompoundDrawablesRelativeWithIntrinsicBounds(HeaderIconDrawable(icon, surface.accent, dp(18)), null, null, null)
        compoundDrawablePadding = dp(8)
        background = RippleDrawable(ColorStateList.valueOf(0x337faaff), surface.shape(surface.card, 20), null)
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun hostName(connection: Connection) = when (connection.kind) {
        Kind.SSH -> connection.sshHost
        else -> runCatching { android.net.Uri.parse(connection.url).host }.getOrNull().orEmpty()
    }

    /** The connection's color, lightened on dark like the windows' wash. */
    private fun tint(connection: Connection): Int {
        val color = ConnectionAppearance.palette[ConnectionAppearance.resolve(connection).color].first
        return if (surface.dark) Color.rgb((Color.red(color) + 255) / 2, (Color.green(color) + 255) / 2, (Color.blue(color) + 255) / 2) else color
    }

    /** Header pictures are decoded off the main thread, once per page. */
    private fun loadBackdrop(connection: Connection, done: (Bitmap?) -> Unit) {
        val key = "${connection.id}|${connection.backdropVersion}"
        if (backdrops.containsKey(key)) { done(backdrops[key]); return }
        val context = act.applicationContext
        executor.execute {
            val image = runCatching { ConnectionImages.load(context, connection.id, ConnectionImages.Slot.BACKDROP, connection.backdropVersion) }.getOrNull()
            runOnUiThread { backdrops[key] = image; done(image) }
        }
    }
}
