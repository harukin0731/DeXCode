package com.example.dexcode.ui

import android.app.ActivityManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.WebView
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.example.dexcode.MainActivity
import com.example.dexcode.R
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionImages
import com.example.dexcode.data.ConnectionStore
import com.example.dexcode.runtime.RuntimeState
import com.example.dexcode.runtime.RuntimeTracker
import com.example.dexcode.util.dp

/** App-owned workspace tabs, never a duplicate of VS Code's file/editor tabs. */
class WorkspaceHeader(
    private val activity: AppCompatActivity,
    private val root: LinearLayout,
    private val toolbar: Toolbar,
    private val title: String,
    private val onPorts: () -> Unit,
    private val onReconnect: () -> Unit,
    private val onReload: () -> Unit,
    private val onSettings: () -> Unit,
    private val onDiagnostics: (() -> Unit)? = null,
    private val onOpenTunnelInBrowser: (() -> Unit)? = null,
    private val onProjectFiles: (() -> Unit)? = null,
    private val onServerManagement: (() -> Unit)? = null,
    private val editor: () -> WebView,
) : DefaultLifecycleObserver {
    private lateinit var mobileControls: MobileEditorControls
    private val titlebarBridge by lazy { TitlebarBridge(editor()) }
    private val actionButtons = linkedMapOf<HeaderIcon, android.widget.ImageButton>()
    private val actionPresentations = mutableMapOf<HeaderIcon, Triple<Boolean, Boolean, Boolean>>()
    private var selectionPresentation: Pair<Boolean, Boolean>? = null
    private val fixedIcons = linkedMapOf<android.widget.ImageButton, HeaderIcon>()
    private var currentSizing = HeaderSizing.forWidth(1000)
    private lateinit var selectionButton: android.widget.ImageButton
    private var mirroredControls = emptyList<TitlebarBridge.Control>()
    private var mirroredPalette: Boolean? = null
    private val clipboardControls by lazy { ClipboardControls(activity, editor()) }
    private val editorActions by lazy { EditorActions(editor()) }
    private val handler = Handler(Looper.getMainLooper())
    private val preferences = activity.getSharedPreferences("desktop_header", 0)
    private var dark = preferences.getBoolean("dark", true)
    /** Optional image behind the header (and, when integrated, behind the transparent DeX caption). */
    private var backdrop: android.graphics.Bitmap? = null
    private var loadedBackdrop = ""
    private var paintedDim = -1
    private val connectionStore = ConnectionStore(activity)
    private val connectionId = activity.intent.getStringExtra(com.example.dexcode.CodeActivity.EXTRA_CONNECTION_ID)
    private var connection: Connection? = connectionId?.let(connectionStore::get)
    private val iconImages = mutableMapOf<String, android.graphics.Bitmap?>()
    private var taskSignature = ""
    private val backdropDim get() = connection?.backdropDim ?: HeaderBackdrop.DEFAULT_DIM
    private val backdropPicker = activity.registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) importBackdrop(uri) }
    /** Shared tokens (AppSurface) so the header, menus and launcher use one palette. */
    private var palette = AppSurface(activity, dark)
    private val ink get() = palette.ink
    private val surface get() = palette.chrome
    private val accent get() = palette.accent
    private val tabs = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    /** "● Connected | ⇄ 2" chip; a dot only in narrow windows. Opens the status panel. */
    private val status = TextView(activity).apply {
        textSize = 12f
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(activity.dp(10), 0, activity.dp(10), 0)
        isFocusable = true
        setOnClickListener { showStatus() }
    }
    /** Shown beside the chip only when the connection needs the user (disconnected, error). */
    private val statusAction = TextView(activity).apply {
        textSize = 12f
        gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        text = activity.getString(R.string.header_reconnect)
        setPadding(activity.dp(12), 0, activity.dp(12), 0)
        isFocusable = true
        visibility = View.GONE
        setOnClickListener { onReconnect() }
    }
    /** Narrow windows: icon + workspace + "host · state · forwards", replacing tabs and chip. */
    private val compactIcon = android.widget.ImageView(activity)
    private val compactTitleText = TextView(activity).apply { textSize = 14f; setTypeface(null, Typeface.BOLD); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val compactSubtitle = TextView(activity).apply { textSize = 11f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val compactChevron = android.widget.ImageView(activity)
    private val compactTitle = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(activity.dp(4), 0, activity.dp(8), 0)
        isFocusable = true
        visibility = View.GONE
        addView(compactIcon, LinearLayout.LayoutParams(activity.dp(28), activity.dp(28)))
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(10), 0, activity.dp(6), 0)
            addView(compactTitleText); addView(compactSubtitle)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(compactChevron, LinearLayout.LayoutParams(activity.dp(16), activity.dp(16)))
        setOnClickListener { showStatus(this, withWorkspaces = true) }
    }
    private var statusState = HeaderStatus.State.LOADING
    private lateinit var commandButton: android.widget.ImageButton
    private lateinit var more: android.widget.ImageButton
    private val clusters = mutableListOf<LinearLayout>()
    private lateinit var search: TextView
    private lateinit var home: android.widget.ImageButton
    private lateinit var add: android.widget.ImageButton
    private lateinit var chooser: android.widget.ImageButton
    private lateinit var row: LinearLayout
    private var currentWorkspaceTitle = title
    private var lastPhase = ""
    private var forwardCount = 0
    private var compactStatus = false
    private var statusPresentation: Triple<String, Int, Boolean>? = null
    private var lastWindows: Any? = null
    private var active = false
    private var integrated = false
    private val update: () -> Unit = { handler.post { if (active) refresh() } }
    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    init {
        activity.supportActionBar?.setDisplayShowTitleEnabled(false)
        toolbar.title = ""
        toolbar.navigationIcon = null
        toolbar.setContentInsetsRelative(0, 0)
        row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(activity.dp(8), 0, activity.dp(8), 0)
        }
        val workspaces = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        home = iconButton(HeaderIcon.CONNECTIONS, activity.getString(R.string.header_connections)) { connections() }
        workspaces.addView(home, LinearLayout.LayoutParams(activity.dp(36), activity.dp(36)))
        workspaces.addView(compactTitle, LinearLayout.LayoutParams(0, activity.dp(44), 1f))
        val scroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(tabs)
        }
        workspaces.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        chooser = iconButton(HeaderIcon.WORKSPACES, activity.getString(R.string.header_all_workspaces)) { showWorkspaces() }
        workspaces.addView(chooser, LinearLayout.LayoutParams(activity.dp(28), activity.dp(36)))
        add = iconButton(HeaderIcon.ADD, activity.getString(R.string.new_window)) { newWindow() }
        workspaces.addView(add, LinearLayout.LayoutParams(activity.dp(32), activity.dp(36)))
        val navigation = cluster()
        for (icon in listOf(HeaderIcon.BACK, HeaderIcon.FORWARD)) navigation.addView(mirroredButton(icon), LinearLayout.LayoutParams(activity.dp(36), activity.dp(36)))
        workspaces.addView(navigation, LinearLayout.LayoutParams(-2, activity.dp(38)))
        row.addView(workspaces, LinearLayout.LayoutParams(0, -1, 1f).apply {rightMargin=activity.dp(8)})
        // One command-center pill: tap searches files, long-press opens the command palette.
        search = button(activity.getString(R.string.header_search), activity.getString(R.string.header_search_description)) {
            editorActions.run(EditorActions.Action.FILES)
        }
        search.setOnLongClickListener { editorActions.run(EditorActions.Action.COMMANDS); true }
        search.text = searchLabel()
        row.addView(search, LinearLayout.LayoutParams(activity.dp(220), activity.dp(34)))
        commandButton=iconButton(HeaderIcon.COMMAND, activity.getString(R.string.header_commands_description)) {
            editorActions.run(EditorActions.Action.COMMANDS)
        }
        row.addView(commandButton,LinearLayout.LayoutParams(activity.dp(36),activity.dp(36)).apply {leftMargin=activity.dp(4);rightMargin=activity.dp(4)})
        val actions = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        val panels = cluster()
        for (icon in listOf(HeaderIcon.SIDEBAR_LEFT, HeaderIcon.PANEL, HeaderIcon.SIDEBAR_RIGHT)) panels.addView(mirroredButton(icon), LinearLayout.LayoutParams(activity.dp(36), activity.dp(34)))
        actions.addView(panels,LinearLayout.LayoutParams(-2,activity.dp(38)).apply {rightMargin=activity.dp(4)})
        selectionButton = iconButton(HeaderIcon.SELECT_TEXT, activity.getString(R.string.terminal_selection_mode)) { toggleSelectionMode() }
        actions.addView(selectionButton, LinearLayout.LayoutParams(activity.dp(36), activity.dp(36)))
        actions.addView(status, LinearLayout.LayoutParams(activity.dp(76), activity.dp(32)).apply { marginEnd = activity.dp(4) })
        actions.addView(statusAction, LinearLayout.LayoutParams(-2, activity.dp(32)).apply { marginEnd = activity.dp(4) })
        more=iconButton(HeaderIcon.MORE, activity.getString(R.string.header_unified_menu)) { showWorkspaceMenu() }
        onProjectFiles?.let { openFiles ->
            actions.addView(iconButton(HeaderIcon.FOLDER, activity.getString(R.string.project_files)) { openFiles() },
                LinearLayout.LayoutParams(activity.dp(36), activity.dp(36)))
        }
        actions.addView(more, LinearLayout.LayoutParams(activity.dp(36), activity.dp(36)))
        row.addView(actions, LinearLayout.LayoutParams(-2, -1))
        toolbar.addView(row, Toolbar.LayoutParams(-1, -1))
        row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val nextSizing = HeaderSizing.forWidth((row.width / activity.resources.displayMetrics.density).toInt())
            val sizingChanged = nextSizing != currentSizing
            currentSizing = nextSizing
            compactStatus = currentSizing.compactStatus
            if (sizingChanged) search.text = searchLabel()
            fun resize(view: View, width: Int) {
                if (view.layoutParams.width != activity.dp(width)) view.layoutParams = view.layoutParams.apply { this.width = activity.dp(width) }
            }
            resize(search, currentSizing.searchWidth); resize(status, currentSizing.statusWidth)
            // The pill covers the command palette (long-press, and the menu lists it when this is hidden).
            commandButton.visibility = View.GONE
            val compactTitleMode = currentSizing.compactSearch
            compactTitle.visibility = if (compactTitleMode) View.VISIBLE else View.GONE
            scroll.visibility = if (compactTitleMode) View.GONE else View.VISIBLE
            chooser.visibility = if (compactTitleMode) View.GONE else View.VISIBLE
            home.visibility = if (currentSizing.showHome && !compactTitleMode) View.VISIBLE else View.GONE
            add.visibility = if (currentSizing.showAdd) View.VISIBLE else View.GONE
            navigation.visibility = if (currentSizing.showNavigation) View.VISIBLE else View.GONE
            panels.visibility = if (currentSizing.showPanels) View.VISIBLE else View.GONE
            selectionButton.visibility = if (currentSizing.showSelection) View.VISIBLE else View.GONE
            status.visibility = if (currentSizing.statusWidth > 0 && !compactTitleMode) View.VISIBLE else View.GONE
            if (sizingChanged) { styleSearch(); statusPresentation = null; updateStatus() }
            updateExclusions()
        }
        mobileControls=MobileEditorControls(activity,root,editor,
            files={editorActions.run(EditorActions.Action.FILES)},commands={editorActions.run(EditorActions.Action.COMMANDS)})
        applyPalette()
        toolbar.layoutParams = toolbar.layoutParams.apply { height = activity.dp(48) }
        configureCaption()
        // DeX: a window that is not in front fades its header, so the focused one is obvious.
        // Our own popups also take window focus; they must not fade the header behind them.
        root.viewTreeObserver.addOnWindowFocusChangeListener { focused ->
            if (focused || openPopups == 0) row.animate().alpha(if (focused) 1f else .6f).setDuration(120).start()
        }
        activity.lifecycle.addObserver(this)
        refresh()
    }

    private var openPopups = 0

    private fun searchLabel(): CharSequence {
        if (currentSizing.compactSearch) return ""
        val label = activity.getString(R.string.header_search_combined)
        val hint = "Ctrl P"
        return android.text.SpannableStringBuilder(label).append("   ").append(hint).apply {
            val start = length - hint.length
            setSpan(android.text.style.ForegroundColorSpan(palette.muted), start, length, 0)
            setSpan(android.text.style.RelativeSizeSpan(.82f), start, length, 0)
            setSpan(android.text.style.TypefaceSpan("monospace"), start, length, 0)
        }
    }

    private fun cluster() = LinearLayout(activity).apply {
        gravity=Gravity.CENTER_VERTICAL
        setPadding(activity.dp(3),activity.dp(2),activity.dp(3),activity.dp(2))
        clusters += this
    }

    private fun pill(color: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = activity.dp(8).toFloat()
        setStroke(activity.dp(1), stroke)
    }

    private fun button(label: String, description: String, action: () -> Unit) = TextView(activity).apply {
        text = label
        contentDescription = description
        tooltipText = description
        textSize = 14f
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        isFocusable = true
        setPadding(activity.dp(10), 0, activity.dp(10), 0)
        setTextColor(ink)
        background = RippleDrawable(ColorStateList.valueOf(0x337faaff), pill(Color.TRANSPARENT), null)
        setOnClickListener { action() }
    }

    private fun iconLabel(icon: HeaderIcon): String = activity.getString(when(icon) {
        HeaderIcon.BACK -> R.string.header_history_back
        HeaderIcon.FORWARD -> R.string.header_history_forward
        HeaderIcon.SIDEBAR_LEFT -> R.string.header_primary_sidebar
        HeaderIcon.PANEL -> R.string.header_bottom_panel
        HeaderIcon.SIDEBAR_RIGHT -> R.string.header_secondary_sidebar
        else -> R.string.header_unified_menu
    })

    private fun iconButton(icon: HeaderIcon, description: String, action: () -> Unit) = android.widget.ImageButton(activity).apply {
        contentDescription = description; tooltipText = description
        minimumWidth = 0; minimumHeight = 0
        setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
        scaleType = android.widget.ImageView.ScaleType.CENTER
        imageTintList = null
        backgroundTintList = null
        setImageDrawable(HeaderIconDrawable(icon, ink, activity.dp(18)))
        background = RippleDrawable(ColorStateList.valueOf(0x337faaff), pill(Color.TRANSPARENT), null)
        setOnClickListener { action() }
        fixedIcons[this] = icon
    }

    private fun mirroredButton(icon: HeaderIcon): android.widget.ImageButton = iconButton(icon, iconLabel(icon)) {
        if (HeaderActions.isLayout(icon)) {
            titlebarBridge.clickLayout(icon)
        } else mirroredControls.firstOrNull { HeaderActions.icon(it.icon) == icon && it.enabled }
            ?.let { titlebarBridge.click(it) }
    }.also { actionButtons[icon] = it }

    private fun updateActions() {
        mobileControls.refresh(titlebarBridge.layoutReady)
        search.isEnabled=titlebarBridge.layoutReady
        commandButton.isEnabled=titlebarBridge.layoutReady
        search.alpha=if(search.isEnabled)1f else .45f
        commandButton.alpha=if(commandButton.isEnabled)1f else .45f
        actionButtons.forEach { (icon, button) ->
            val control = mirroredControls.firstOrNull { HeaderActions.icon(it.icon) == icon && it.enabled }
                ?: mirroredControls.firstOrNull { HeaderActions.icon(it.icon) == icon }
            button.isEnabled = HeaderActions.available(icon, titlebarBridge.layoutReady, control?.enabled == true)
            val selected = HeaderActions.isLayout(icon) && control != null && !control.icon.endsWith("-off") && !control.icon.contains("-off-layout-icon")
            val presentation=Triple(button.isEnabled,selected,dark)
            if(actionPresentations.put(icon,presentation)!=presentation) {
                button.alpha=if(button.isEnabled)1f else .4f
                button.isSelected=selected
                button.setImageDrawable(HeaderIconDrawable(icon,if(selected)accent else ink,activity.dp(18)))
                button.background=RippleDrawable(ColorStateList.valueOf(0x227faaff),pill(if(selected) palette.selected else Color.TRANSPARENT),null)
            }
            val label = control?.label?.takeUnless { it.startsWith("codicon-") } ?: iconLabel(icon)
            button.contentDescription = label
            button.tooltipText = if (button.isEnabled) label else activity.getString(R.string.header_control_unavailable, iconLabel(icon))
        }
        val selecting = preferences.getBoolean("terminal_selection_mode", false)
        if(selectionPresentation!=(selecting to dark)) {
            selectionPresentation=selecting to dark
            selectionButton.isSelected=selecting
            selectionButton.setImageDrawable(HeaderIconDrawable(HeaderIcon.SELECT_TEXT,if(selecting)accent else ink,activity.dp(18)))
            selectionButton.background=RippleDrawable(ColorStateList.valueOf(0x227faaff),pill(if(selecting) palette.selected else Color.TRANSPARENT),null)
        }
        selectionButton.tooltipText = activity.getString(if (selecting) R.string.header_selection_on else R.string.header_selection_off)
        selectionButton.contentDescription = selectionButton.tooltipText
    }

    private fun styleSearch() {
        search.setTextColor(ink)
        val icon = HeaderIconDrawable(HeaderIcon.SEARCH, ink, activity.dp(18)).apply { setBounds(0,0,intrinsicWidth,intrinsicHeight) }
        search.setCompoundDrawablesRelative(icon, null, null, null)
        search.compoundDrawablePadding = if (currentSizing.compactSearch) 0 else activity.dp(8)
        search.gravity = if (currentSizing.compactSearch) Gravity.CENTER else Gravity.CENTER_VERTICAL
        search.setPadding(activity.dp(if (currentSizing.compactSearch) 9 else 10),0,activity.dp(8),0)
    }

    private fun toggleSelectionMode() {
        val enabled = !preferences.getBoolean("terminal_selection_mode", false)
        preferences.edit().putBoolean("terminal_selection_mode", enabled).apply()
        clipboardControls.selectionMode(enabled)
        updateActions()
        RuntimeState.store.changed()
    }

    /** Over an image the header is always light-on-dark, including the DeX caption buttons. */
    private fun effectiveDark() = if (backdrop != null) HeaderBackdrop.IMAGE_USES_LIGHT_INK else preferences.getBoolean("dark", true)

    /** Follows this window's connection; its backdrop version changes whenever the image is replaced. */
    private fun syncBackdrop() {
        val owner = connection
        val key = if (owner == null || owner.backdropVersion == 0L) "" else "${owner.id}:${owner.backdropVersion}"
        if (key == loadedBackdrop) return
        loadedBackdrop = key
        if (owner == null || key.isEmpty()) {
            backdrop = null
            backdropChanged()
            return
        }
        val context = activity.applicationContext
        Thread {
            val loaded = ConnectionImages.load(context, owner.id, ConnectionImages.Slot.BACKDROP, owner.backdropVersion)
            activity.runOnUiThread {
                if (activity.isDestroyed || loadedBackdrop != key) return@runOnUiThread
                backdrop = loaded
                backdropChanged()
            }
        }.start()
    }

    private fun backdropChanged() {
        dark = effectiveDark()
        applyPalette()
        root.invalidate()
    }

    /** Re-reads the saved connection before writing so edits made elsewhere are kept. */
    private fun updateConnection(change: (Connection) -> Connection) {
        val current = connectionId?.let(connectionStore::get) ?: return
        val updated = connectionStore.upsert(change(current))
        ConnectionImages.prune(activity.applicationContext, updated.id, updated.iconImageVersion, updated.backdropVersion)
        connection = updated
        RuntimeState.store.changed()
    }

    private fun importBackdrop(uri: android.net.Uri) {
        val id = connectionId ?: return
        val context = activity.applicationContext
        Thread {
            val version = ConnectionImages.import(context, uri, id, ConnectionImages.Slot.BACKDROP)
            activity.runOnUiThread {
                if (version != 0L) {
                    updateConnection { it.copy(backdropVersion = version) }
                } else if (!activity.isDestroyed) {
                    Toast.makeText(activity, R.string.header_backdrop_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun removeBackdrop() = updateConnection { it.copy(backdropVersion = 0L) }

    /** Small icon bitmaps are cached per connection appearance so tab rebuilds stay cheap. */
    private fun connectionIcon(target: Connection, sizeDp: Int): ConnectionIconDrawable {
        val signature = ConnectionAppearance.signature(target)
        val image = if (target.iconImageVersion == 0L) null else iconImages.getOrPut(signature) {
            ConnectionImages.load(activity.applicationContext, target.id, ConnectionImages.Slot.ICON, target.iconImageVersion)
        }
        return ConnectionIconDrawable(ConnectionAppearance.resolve(target), image, activity.dp(sizeDp))
    }

    /** Recents (and DeX, where it uses it) show the workspace with its connection icon. */
    private fun updateTaskDescription() {
        val owner = connection ?: return
        val signature = ConnectionAppearance.signature(owner) + "|" + currentWorkspaceTitle
        if (signature == taskSignature) return
        taskSignature = signature
        val icon = connectionIcon(owner, 48).toBitmap()
        // The Builder only accepts icon resources; the bitmap constructor is the one way to pass a drawn icon.
        @Suppress("DEPRECATION")
        activity.setTaskDescription(android.app.ActivityManager.TaskDescription(currentWorkspaceTitle, icon))
    }

    private fun dimLabel(level: Int) = activity.getString(HeaderBackdrop.dimLabel(level))

    private fun applyPalette() {
        palette = AppSurface(activity, dark)
        compactTitleText.setTextColor(ink)
        compactSubtitle.setTextColor(if (backdrop != null) Color.argb(225, 255, 255, 255) else palette.muted)
        compactChevron.setImageDrawable(HeaderIconDrawable(HeaderIcon.DOWN, palette.muted, activity.dp(16)))
        compactTitle.background = RippleDrawable(ColorStateList.valueOf(0x337faaff), pill(Color.TRANSPARENT), null)
        statusAction.background = RippleDrawable(ColorStateList.valueOf(0x337faaff), pill(HeaderStatus.color(HeaderStatus.State.ERROR, dark)), null)
        statusAction.setTextColor(if (dark) Color.rgb(20, 23, 30) else Color.WHITE)
        statusPresentation = null
        if (::search.isInitialized) search.text = searchLabel()
        // With an image the toolbar is transparent so the picture runs under the tabs and caption buttons.
        if (backdrop == null) toolbar.setBackgroundColor(surface) else toolbar.background = null
        root.background = object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint()
            private val imagePaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            private val source = Rect()
            private val target = android.graphics.RectF()
            override fun draw(canvas: android.graphics.Canvas) {
                canvas.drawColor(Color.WHITE)
                val band = root.paddingTop + toolbar.height
                val image = backdrop
                if (image == null || image.isRecycled || band <= 0) {
                    paint.color = surface
                    canvas.drawRect(0f, 0f, bounds.width().toFloat(), band.toFloat(), paint)
                    return
                }
                val crop = HeaderBackdrop.centerCrop(image.width, image.height, bounds.width(), band)
                source.set(crop[0], crop[1], crop[2], crop[3])
                target.set(0f, 0f, bounds.width().toFloat(), band.toFloat())
                canvas.drawBitmap(image, source, target, imagePaint)
                val dim = HeaderBackdrop.dim(backdropDim)
                if (dim > 0f) {
                    paint.color = Color.argb((dim * 255).toInt(), 0, 0, 0)
                    canvas.drawRect(target, paint)
                }
            }
            override fun setAlpha(alpha: Int) = Unit
            override fun setColorFilter(filter: android.graphics.ColorFilter?) = Unit
            @Suppress("DEPRECATION")
            override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
        }
        toolbar.overflowIcon?.setTint(ink)
        actionPresentations.clear()
        selectionPresentation=null
        fixedIcons.forEach { (button, icon) -> button.setImageDrawable(HeaderIconDrawable(icon, ink, activity.dp(18))) }
        clusters.forEach {it.background=pill(palette.raised)}
        styleSearch()
        updateActions()
        search.background = RippleDrawable(ColorStateList.valueOf(0x337faaff),
            pill(palette.card, palette.line), null)
        status.background = RippleDrawable(ColorStateList.valueOf(0x337faaff), pill(Color.TRANSPARENT), null)
        if (Build.VERSION.SDK_INT >= 35) {
            val mask = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS or WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val appearance = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or
                if (dark) 0 else (WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS or WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
            activity.window.insetsController?.setSystemBarsAppearance(appearance, mask)
        }
        lastWindows = null
    }

    private fun newWindow() {
        val id = activity.intent.getStringExtra(com.example.dexcode.CodeActivity.EXTRA_CONNECTION_ID) ?: return connections()
        activity.startActivity(Intent(activity, activity.javaClass)
            .putExtra(com.example.dexcode.CodeActivity.EXTRA_CONNECTION_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT))
    }

    private fun showWorkspaces() {
        val windows=RuntimeState.store.snapshotWindows().filter {it.type=="SSH workspace" || it.type=="Web editor"}
        val ownId=RuntimeTracker.id(activity)
        openPopups++
        WorkspaceMenu(activity,dark).show(chooser,root.width,root.height-root.paddingTop-root.paddingBottom-toolbar.height,
            activity.getString(R.string.header_all_workspaces),activity.getString(R.string.header_workspace_count,windows.size),
            listOf(WorkspaceMenu.Action(activity.getString(R.string.new_window),HeaderIcon.ADD){newWindow()},
                WorkspaceMenu.Action(activity.getString(R.string.connections),HeaderIcon.CONNECTIONS){connections()}),
            listOf(WorkspaceMenu.Section(activity.getString(R.string.header_workspace_label),windows.map {window->
                WorkspaceMenu.Action(window.title,HeaderIcon.WINDOW,window.phase,selected=window.id==ownId){if(window.id!=ownId)focusWindow(window.taskId)}
            }))) { openPopups = (openPopups - 1).coerceAtLeast(0) }
    }

    private fun focusWindow(id: Int) {
        val moved = runCatching {
            val task = activity.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
                @Suppress("DEPRECATION")
                val taskId = if (Build.VERSION.SDK_INT >= 29) it.taskInfo.taskId else it.taskInfo.id
                taskId == id
            }
            if (task == null) false else { task.moveToFront(); true }
        }.getOrDefault(false)
        if (!moved) Toast.makeText(activity, R.string.header_window_unavailable, Toast.LENGTH_SHORT).show()
    }

    private fun menuAction(id: Int, icon: HeaderIcon, hint: String? = null, enabled: Boolean = true, run: () -> Unit) =
        WorkspaceMenu.Action(activity.getString(id), icon, hint, enabled, run = run)

    private fun menuToggle(id: Int, icon: HeaderIcon, key: String, default: Boolean, run: () -> Unit) =
        WorkspaceMenu.Action(activity.getString(id), icon, checked = { preferences.getBoolean(key, default) },
            closeOnClick = false, run = run)

    private fun showMenu(anchor: View, title: String, sections: List<WorkspaceMenu.Section>, subtitle: String = "") {
        openPopups++
        WorkspaceMenu(activity, dark).show(
            anchor, root.width, root.height - root.paddingTop - root.paddingBottom - toolbar.height,
            title, subtitle, emptyList(), sections,
        ) { openPopups = (openPopups - 1).coerceAtLeast(0) }
    }

    private fun section(title: Int, actions: List<WorkspaceMenu.Action>) =
        WorkspaceMenu.Section(activity.getString(title), actions)

    private fun showWorkspaceMenu() {
        val ready = titlebarBridge.layoutReady
        val editorItems = buildList {
            if (commandButton.visibility != View.VISIBLE) {
                add(menuAction(R.string.header_command_palette, HeaderIcon.COMMAND, "Ctrl+Shift+P", ready) {
                    editorActions.run(EditorActions.Action.COMMANDS)
                })
            }
            add(menuAction(R.string.header_terminal, HeaderIcon.TERMINAL, enabled = ready) {
                editorActions.run(EditorActions.Action.TERMINAL)
            })
            if (!currentSizing.showPanels || !currentSizing.showNavigation || extraControls().isNotEmpty()) {
                add(menuAction(R.string.header_vscode_controls, HeaderIcon.PANEL) { showEditorControls() })
            }
        }
        val windowItems = buildList {
            if (!currentSizing.showHome) add(menuAction(R.string.connections, HeaderIcon.CONNECTIONS) { connections() })
            if (!currentSizing.showAdd) add(menuAction(R.string.new_window, HeaderIcon.ADD) { newWindow() })
            connection?.takeIf { it.kind == com.example.dexcode.data.Kind.SSH }?.let { ssh ->
                add(menuAction(R.string.terminal_label, HeaderIcon.TERMINAL) { com.example.dexcode.TerminalActivity.open(activity, ssh.id) })
            }
            add(WorkspaceMenu.Action(activity.getString(R.string.header_close_workspace), HeaderIcon.CLOSE, destructive = true) {
                activity.finishAndRemoveTask()
            })
        }
        val tools = buildList {
            if (status.visibility != View.VISIBLE) {
                add(menuAction(R.string.header_connection_menu, HeaderIcon.STATUS) { showStatus(more) })
            }
            add(menuAction(R.string.header_preferences, HeaderIcon.SETTINGS) { showPreferences() })
        }
        showMenu(more, currentWorkspaceTitle, listOf(
            section(R.string.header_editor_menu, editorItems),
            section(R.string.header_more_tools, tools),
            section(R.string.header_window_menu, windowItems),
        ))
    }

    private var lastWindowList = emptyList<com.example.dexcode.runtime.RuntimeWindow>()
    private var lastSaved = emptyMap<String, Connection>()

    /** The status chip's panel; on narrow windows it also lists the workspaces the tabs would show. */
    private fun showStatus(anchor: View = status, withWorkspaces: Boolean = false) {
        val owner = connection
        val state = HeaderStatus.classify(lastPhase)
        val stateColor = HeaderStatus.color(state, dark)
        val subtitle = when {
            owner == null -> currentWorkspaceTitle
            owner.kind == com.example.dexcode.data.Kind.SSH ->
                "${owner.sshUsername}@${owner.sshHost}:${owner.sshPort} · ${owner.workspacePath.ifBlank { "~" }}"
            else -> com.example.dexcode.ConnectionDiagnostics.safeTarget(owner.url).substringBefore(" (")
        }
        val details = buildList {
            if (owner != null) add(activity.getString(R.string.header_detail_kind) to activity.getString(when {
                owner.kind == com.example.dexcode.data.Kind.SSH -> R.string.ssh_workspace_type
                com.example.dexcode.util.UrlUtils.isVsCodeTunnelUrl(owner.url) -> R.string.header_kind_tunnel
                else -> R.string.web_url_type
            }))
            if (owner?.kind == com.example.dexcode.data.Kind.SSH)
                add(activity.getString(R.string.header_detail_server) to "127.0.0.1:${owner.remotePort}")
            add(activity.getString(R.string.header_detail_phase) to lastPhase)
        }
        val ownId = RuntimeTracker.id(activity)
        val forwards = RuntimeState.store.snapshotForwards().filter { it.windowId == ownId }.map { forward ->
            val port = forward.remotePort?.let { ":$it" } ?: forward.url
            StatusPanel.Forward(
                port = port,
                detail = if (forward.editor) activity.getString(R.string.header_forward_editor) else forward.url,
                protected = forward.editor,
                open = if (forward.editor) null else ({
                    activity.startActivity(com.example.dexcode.PortActivity.intent(activity, forward.url, forward.connectionName))
                }),
                copy = if (forward.editor) null else ({ com.example.dexcode.util.copyForwardUrl(activity, forward.url) }),
            )
        }
        val tiles = buildList {
            add(StatusPanel.Tile(activity.getString(R.string.reload), HeaderIcon.RELOAD) { onReload() })
            add(StatusPanel.Tile(activity.getString(R.string.header_reconnect), HeaderIcon.CONNECTIONS) { onReconnect() })
            add(StatusPanel.Tile(activity.getString(R.string.header_open_port_short), HeaderIcon.PORT) { onPorts() })
            onServerManagement?.let { add(StatusPanel.Tile(activity.getString(R.string.header_server_short), HeaderIcon.TERMINAL, it)) }
            onDiagnostics?.let { add(StatusPanel.Tile(activity.getString(R.string.header_diagnostics_short), HeaderIcon.INFO, it)) }
            onOpenTunnelInBrowser?.let { add(StatusPanel.Tile(activity.getString(R.string.open_in_browser), HeaderIcon.FORWARD, it)) }
        }
        val workspaces = if (!withWorkspaces) emptyList() else lastWindowList.map { window ->
            val target = window.connectionId?.let(lastSaved::get)
            StatusPanel.Workspace(
                title = target?.let(ConnectionAppearance::folderLabel) ?: window.title,
                subtitle = "${window.title} · ${activity.getString(HeaderStatus.classify(window.phase).label)}",
                icon = target?.let { connectionIcon(it, 28) } ?: HeaderIconDrawable(HeaderIcon.WINDOW, ink, activity.dp(28)),
                dotColor = HeaderStatus.color(HeaderStatus.classify(window.phase), dark),
                selected = window.id == ownId,
                open = { if (window.id != ownId) focusWindow(window.taskId) },
            )
        }
        openPopups++
        StatusPanel(activity, dark).show(anchor, root.width, root.height - root.paddingTop - root.paddingBottom - toolbar.height,
            StatusPanel.Identity(owner?.name ?: currentWorkspaceTitle, subtitle,
                owner?.let { connectionIcon(it, 40) } ?: HeaderIconDrawable(HeaderIcon.WINDOW, ink, activity.dp(40)),
                state, stateColor, details),
            workspaces, forwards, tiles, if (withWorkspaces) ({ newWindow() }) else null,
            onDismiss = { openPopups = (openPopups - 1).coerceAtLeast(0) })
    }

    private fun extraControls() = mirroredControls
        .filter { HeaderActions.icon(it.icon) !in actionButtons.keys }
        .distinctBy { it.label.trim().lowercase() }

    private fun showEditorControls() {
        val ready = titlebarBridge.layoutReady
        val layout = buildList {
            if (!currentSizing.showPanels) {
                add(menuAction(R.string.header_primary_sidebar, HeaderIcon.SIDEBAR_LEFT, enabled = ready) {
                    titlebarBridge.clickLayout(HeaderIcon.SIDEBAR_LEFT)
                })
                add(menuAction(R.string.header_bottom_panel, HeaderIcon.PANEL, enabled = ready) {
                    titlebarBridge.clickLayout(HeaderIcon.PANEL)
                })
                add(menuAction(R.string.header_secondary_sidebar, HeaderIcon.SIDEBAR_RIGHT, enabled = ready) {
                    titlebarBridge.clickLayout(HeaderIcon.SIDEBAR_RIGHT)
                })
            }
            if (!currentSizing.showNavigation) {
                for (icon in listOf(HeaderIcon.BACK, HeaderIcon.FORWARD)) {
                    val control = mirroredControls.firstOrNull { HeaderActions.icon(it.icon) == icon } ?: continue
                    add(WorkspaceMenu.Action(iconLabel(icon), icon, enabled = control.enabled) { titlebarBridge.click(control) })
                }
            }
        }
        val additional = extraControls().map { control ->
            WorkspaceMenu.Action(control.label, HeaderIcon.MORE, enabled = control.enabled) { titlebarBridge.click(control) }
        }
        showMenu(more, activity.getString(R.string.header_vscode_controls),
            listOf(WorkspaceMenu.Section("", layout + additional)))
    }

    private fun showPreferences() {
        val owner = connection
        val hasBackdrop = owner != null && owner.backdropVersion != 0L
        val appearance = listOfNotNull(
            WorkspaceMenu.Action(activity.getString(R.string.header_dark), HeaderIcon.THEME,
                hint = if (hasBackdrop) activity.getString(R.string.header_backdrop_auto) else null,
                enabled = !hasBackdrop,
                checked = { preferences.getBoolean("dark", true) }) {
                preferences.edit().putBoolean("dark", !preferences.getBoolean("dark", true)).apply()
                RuntimeState.store.changed()
            },
            if (owner != null) WorkspaceMenu.Action(activity.getString(R.string.header_backdrop_for, owner.name), HeaderIcon.FILE,
                hint = activity.getString(if (hasBackdrop) R.string.header_backdrop_change else R.string.header_backdrop_none)) {
                backdropPicker.launch(androidx.activity.result.PickVisualMediaRequest(
                    androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
            } else null,
            if (hasBackdrop) WorkspaceMenu.Action(
                activity.getString(R.string.header_backdrop_dim, dimLabel(backdropDim)), HeaderIcon.THEME,
            ) {
                updateConnection { it.copy(backdropDim = (it.backdropDim + 1) % HeaderBackdrop.dimLevelCount) }
                // Reopen so the new level is visible and can be stepped again.
                more.post { showPreferences() }
            } else null,
            if (hasBackdrop) WorkspaceMenu.Action(activity.getString(R.string.header_backdrop_remove), HeaderIcon.CLOSE,
                destructive = true) { removeBackdrop() } else null,
            menuToggle(R.string.header_merge_titlebar, HeaderIcon.WINDOW, "merge_titlebar", true) {
                preferences.edit().putBoolean("merge_titlebar", !preferences.getBoolean("merge_titlebar", true)).apply()
                RuntimeState.store.changed()
            },
        )
        val input = buildList {
            add(WorkspaceMenu.Action(activity.getString(R.string.mobile_controls), HeaderIcon.KEYBOARD,
                checked = { mobileControls.visible }, closeOnClick = false) { mobileControls.toggle() })
            add(menuAction(R.string.mobile_automatic, HeaderIcon.SETTINGS) { mobileControls.automatic() })
            if (!currentSizing.showSelection) {
                add(menuToggle(R.string.header_selection_short, HeaderIcon.SELECT_TEXT, "terminal_selection_mode", false) {
                    toggleSelectionMode()
                })
            }
            add(menuToggle(R.string.header_autocopy_short, HeaderIcon.COPY, "selection_copy", true) {
                preferences.edit().putBoolean("selection_copy", !preferences.getBoolean("selection_copy", true)).apply()
                RuntimeState.store.changed()
            })
            add(menuAction(R.string.copy_terminal_selection, HeaderIcon.COPY) { clipboardControls.copyTerminalSelection() })
            add(menuAction(R.string.clipboard_diagnostics, HeaderIcon.INFO) { clipboardControls.diagnostics() })
        }
        showMenu(more, activity.getString(R.string.header_preferences), listOf(
            section(R.string.header_appearance_menu, appearance),
            section(R.string.header_input_menu, input),
            WorkspaceMenu.Section("", listOf(menuAction(R.string.settings, HeaderIcon.SETTINGS) { onSettings() })),
        ))
    }

    private fun updateStatus() {
        val state = HeaderStatus.classify(lastPhase)
        statusState = state
        val color = HeaderStatus.color(state, dark)
        val label = activity.getString(state.label)
        val presentation = Triple("$label|$forwardCount|${connection?.let(ConnectionAppearance::signature)}", color, compactStatus)
        if (statusPresentation != presentation) {
            statusPresentation = presentation
            val warn = state != HeaderStatus.State.READY && state != HeaderStatus.State.LOADING
            status.text = if (compactStatus) "" else android.text.SpannableStringBuilder(label).apply {
                val start = length
                append("   ⇄ ").append(forwardCount.toString())
                setSpan(android.text.style.ForegroundColorSpan(palette.muted), start, length, 0)
            }
            status.setTypeface(null, Typeface.BOLD)
            val dot = HeaderIconDrawable(HeaderIcon.STATUS, color, activity.dp(16)).apply { setBounds(0,0,intrinsicWidth,intrinsicHeight) }
            status.setCompoundDrawablesRelative(dot, null, null, null)
            status.compoundDrawablePadding = if (compactStatus) 0 else activity.dp(2)
            status.setTextColor(if (warn) color else ink)
            status.background = RippleDrawable(ColorStateList.valueOf(0x337faaff),
                if (compactStatus) pill(Color.TRANSPARENT)
                else pill(if (warn) Color.argb(40, Color.red(color), Color.green(color), Color.blue(color)) else palette.card,
                    if (warn) color else palette.line), null)
            // Narrow windows: the title button carries identity and state instead of tabs and the chip.
            connection?.let { compactIcon.setImageDrawable(connectionIcon(it, 28)) }
            compactTitleText.text = connection?.let(ConnectionAppearance::folderLabel) ?: currentWorkspaceTitle
            compactSubtitle.text = android.text.SpannableStringBuilder("● ").apply {
                setSpan(android.text.style.ForegroundColorSpan(color), 0, 1, 0)
                append(listOf(currentWorkspaceTitle, label, activity.getString(R.string.header_forward_count, forwardCount)).joinToString(" · "))
            }
        }
        statusAction.visibility = if (state.needsAction) View.VISIBLE else View.GONE
        status.contentDescription = "${activity.getString(R.string.header_connection_menu)} · $label · ${activity.getString(R.string.header_forward_count, forwardCount)}"
        status.tooltipText = "$label · $lastPhase"
        compactTitle.contentDescription = "${compactTitleText.text} · ${compactSubtitle.text}"
    }

    private fun connections() {
        activity.startActivity(Intent(activity, MainActivity::class.java).putExtra(MainActivity.EXTRA_SHOW_CONNECTIONS, true))
    }

    private fun refresh() {
        clipboardControls.selectionMode(preferences.getBoolean("terminal_selection_mode", false))
        titlebarBridge.enabled = preferences.getBoolean("merge_titlebar", true)
        titlebarBridge.refresh { controls ->
            if (controls != mirroredControls || mirroredPalette != dark) {
                mirroredControls = controls
                mirroredPalette = dark
                updateActions()
                updateExclusions()
            }
            updateActions()
        }
        updateActions()
        val store = RuntimeState.store
        val forwards = store.snapshotForwards() // Also detects SSH sessions that have disconnected.
        val windows = store.snapshotWindows().filter { it.type == "SSH workspace" || it.type == "Web editor" }
        val ownId = RuntimeTracker.id(activity)
        val own = windows.firstOrNull { it.id == ownId }
        val saved = connectionStore.getAll().associateBy { it.id }
        connection = connectionId?.let(saved::get)
        syncBackdrop()
        val nextDark = effectiveDark()
        if (dark != nextDark) { dark = nextDark; applyPalette() }
        if (paintedDim != backdropDim) { paintedDim = backdropDim; root.invalidate() }
        currentWorkspaceTitle=own?.title ?: title
        lastPhase = own?.phase ?: activity.getString(R.string.header_starting)
        forwardCount = forwards.count { it.windowId == ownId }
        updateStatus()
        updateTaskDescription()
        lastWindowList = windows
        lastSaved = saved
        val signature = windows.map { window ->
            listOf(window.id, window.title, window.taskId, HeaderStatus.classify(window.phase),
                window.connectionId?.let(saved::get)?.let { "${ConnectionAppearance.signature(it)}|${ConnectionAppearance.folderLabel(it)}" })
        } to (backdrop != null) to dark
        if (lastWindows == signature) return
        lastWindows = signature
        tabs.removeAllViews()
        if (windows.isEmpty()) {
            tabs.addView(button(title, title) {}, LinearLayout.LayoutParams(-2, -1))
        } else windows.forEachIndexed { index, window ->
            val selected = window.id == ownId
            val owner = window.connectionId?.let(saved::get)
            // Two lines: the workspace folder, then the connection; a dot shows that window's state.
            val folder = owner?.let(ConnectionAppearance::folderLabel) ?: window.title
            val duplicates = windows.count { other ->
                (other.connectionId?.let(saved::get)?.let(ConnectionAppearance::folderLabel) ?: other.title) == folder
            } > 1
            val first = folder + if (duplicates) " · ${index + 1}" else ""
            val secondary = if (backdrop != null) Color.argb(210, 255, 255, 255) else palette.muted
            val label = android.text.SpannableStringBuilder(first).apply {
                if (selected) setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
                val start = length
                append("\n").append(window.title)
                setSpan(android.text.style.RelativeSizeSpan(.8f), start, length, 0)
                setSpan(android.text.style.ForegroundColorSpan(secondary), start, length, 0)
            }
            val state = HeaderStatus.classify(window.phase)
            tabs.addView(button("", activity.getString(R.string.header_switch_workspace, window.title)) {
                if (!selected) focusWindow(window.taskId)
            }.apply {
                text = label
                minWidth = activity.dp(96)
                maxWidth = activity.dp(220)
                maxLines = 2
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                setLineSpacing(0f, .92f)
                ellipsize = TextUtils.TruncateAt.END
                isSelected = selected
                setTextColor(when {
                    selected -> ink
                    backdrop != null -> Color.argb(225, 255, 255, 255)
                    else -> palette.muted
                })
                background = RippleDrawable(ColorStateList.valueOf(0x337faaff),
                    pill(if (selected) palette.raised else Color.TRANSPARENT, if (selected) palette.line else Color.TRANSPARENT), null)
                val windowIcon: android.graphics.drawable.Drawable =
                    if (owner != null) connectionIcon(owner, 24)
                    else HeaderIconDrawable(HeaderIcon.WINDOW, if (selected) accent else ink, activity.dp(14))
                windowIcon.setBounds(0, 0, windowIcon.intrinsicWidth, windowIcon.intrinsicHeight)
                val dot = HeaderIconDrawable(HeaderIcon.STATUS, HeaderStatus.color(state, dark), activity.dp(12))
                dot.setBounds(0, 0, dot.intrinsicWidth, dot.intrinsicHeight)
                setCompoundDrawablesRelative(windowIcon, null, dot, null)
                compoundDrawablePadding = activity.dp(8)
                setPadding(activity.dp(6), 0, activity.dp(8), 0)
                tooltipText = "$folder · ${window.title} · ${activity.getString(state.label)}"
                contentDescription = "${activity.getString(R.string.header_switch_workspace, window.title)} · $folder · ${activity.getString(state.label)}"
            }, LinearLayout.LayoutParams(-2, activity.dp(40)).apply { leftMargin = activity.dp(2); rightMargin = activity.dp(2) })
        }
        tabs.post {
            for (index in 0 until tabs.childCount) {
                val tab = tabs.getChildAt(index)
                if (tab.isSelected) tab.requestRectangleOnScreen(Rect(0, 0, tab.width, tab.height), true)
            }
            updateExclusions()
        }
    }

    private fun configureCaption() {
        if (Build.VERSION.SDK_INT < 35) {
            return
        }
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val caption = insets.getInsets(WindowInsets.Type.captionBar())
            val system = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val rects = insets.getBoundingRects(WindowInsets.Type.captionBar()).filter { it.top < caption.top && it.bottom > 0 }
            val gap = CaptionSpace.widestGap(root.width, rects.map { it.left to it.right })
            // Missing bounds on older DeX implementations must never put controls under system buttons.
            integrated = caption.top > 0 && rects.isNotEmpty() && gap != null && gap.count() >= activity.dp(360)
            val top = if (integrated) maxOf(0, system.top - caption.top) else system.top
            root.setPadding(system.left, top, system.right, maxOf(system.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom))
            val params = toolbar.layoutParams as LinearLayout.LayoutParams
            val height = if (integrated) maxOf(activity.dp(48), caption.top) else activity.dp(48)
            val left = if (integrated) maxOf(0, gap!!.first - system.left) else 0
            val right = if (integrated) maxOf(0, root.width - gap!!.last - 1 - system.right) else 0
            if (params.height != height || params.leftMargin != left || params.rightMargin != right) {
                params.height = height; params.leftMargin = left; params.rightMargin = right
                toolbar.layoutParams = params
            }
            root.invalidate()
            updateExclusions()
            WindowInsets.CONSUMED
        }
        root.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (r - l != oldR - oldL) root.requestApplyInsets()
        }
        root.requestApplyInsets()
    }

    private fun updateExclusions() {
        if (Build.VERSION.SDK_INT < 35) {
            return
        }
        val rects = mutableListOf<Rect>()
        // getGlobalVisibleRect is relative to the View root, NOT to the display.
        // Subtracting getLocationOnScreen shifts every exclusion when a freeform window moves.
        val origin = Point()
        if (!root.getGlobalVisibleRect(Rect(), origin)) return
        fun visit(view: View) {
            if (view.visibility != View.VISIBLE) {
                return
            }
            if (view.isClickable || view is HorizontalScrollView) {
                val rect = Rect()
                if (view.getGlobalVisibleRect(rect)) {
                    rect.offset(-origin.x, -origin.y)
                    rects += rect
                }
            } else if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    visit(view.getChildAt(i))
                }
            }
        }
        if (integrated) {
            visit(toolbar)
        }
        root.systemGestureExclusionRects = rects
    }

    override fun onStart(owner: LifecycleOwner) {
        active = true
        RuntimeState.store.addListener(update)
        handler.post(tick)
    }
    override fun onStop(owner: LifecycleOwner) {
        active = false
        RuntimeState.store.removeListener(update)
        handler.removeCallbacksAndMessages(null)
    }
    override fun onDestroy(owner: LifecycleOwner) { activity.lifecycle.removeObserver(this) }
}
