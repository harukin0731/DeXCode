package com.example.dexcode

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.example.dexcode.tabs.SessionHistory
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionImages
import com.example.dexcode.data.ConnectionStore
import com.example.dexcode.data.Kind
import com.example.dexcode.data.SettingsExport
import com.example.dexcode.runtime.RuntimeState
import com.example.dexcode.ui.AppSurface
import com.example.dexcode.ui.ConnectionAppearance
import com.example.dexcode.ui.ConnectionIconDrawable
import com.example.dexcode.ui.HeaderBackdrop
import com.example.dexcode.ui.IconPickerDialog
import com.example.dexcode.ui.LauncherDecor
import com.example.dexcode.ui.LauncherScreen
import com.example.dexcode.util.UrlUtils
import com.example.dexcode.util.dp
import java.util.Locale
import java.util.UUID

class MainActivity : AppCompatActivity() {
    private var filterQuery = ""
    private var selectedConnectionId: String? = null
    private var renderedDark: Boolean? = null
    private var screen: LauncherScreen? = null
    private val surface get() = AppSurface(this, getSharedPreferences("desktop_header", MODE_PRIVATE).getBoolean("dark", true))
    private lateinit var store: ConnectionStore
    private var selectedKeyUri: Uri? = null
    private var keyLabel: TextView? = null

    private val keyPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        selectedKeyUri = uri
        keyLabel?.text = uri.lastPathSegment ?: uri.toString()
    }

    private var pendingImage: ((Uri) -> Unit)? = null
    private val imagePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val callback = pendingImage
        pendingImage = null
        if (uri != null) callback?.invoke(uri)
    }

    /** Picks an image, copies it into [id]'s private storage off the main thread, and reports its version. */
    private fun pickConnectionImage(id: String, slot: ConnectionImages.Slot, onVersion: (Long) -> Unit) {
        pendingImage = { uri ->
            Thread {
                val version = ConnectionImages.import(applicationContext, uri, id, slot)
                runOnUiThread {
                    if (version != 0L) onVersion(version)
                    else Toast.makeText(this, R.string.header_backdrop_failed, Toast.LENGTH_SHORT).show()
                }
            }.start()
        }
        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private val launcherActions = object : LauncherScreen.Actions {
        override fun open(connection: Connection) = openConnection(connection)
        override fun edit(connection: Connection) = showEditor(connection)
        override fun create(kind: Kind) = showEditor(null, kind)
        override fun files(connection: Connection) = ProjectFilesActivity.open(this@MainActivity, connection.id)
        override fun terminal(connection: Connection) = TerminalActivity.open(this@MainActivity, connection.id)
        override fun export() = confirmExport()
        override fun pickLauncherImage(onVersion: (Long) -> Unit) =
            pickConnectionImage(LauncherDecor.IMAGE_OWNER, ConnectionImages.Slot.BACKDROP, onVersion)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ConnectionStore(this)
        filterQuery = savedInstanceState?.getString("connectionFilter").orEmpty()
        selectedConnectionId = savedInstanceState?.getString("selectedConnection")
        renderConnections()
        if (savedInstanceState == null) handleShortcut(intent)
    }

    private val refreshHandler = Handler(Looper.getMainLooper())
    private var updating = false
    private val refreshNow = Runnable { if (updating && !isFinishing) screen?.refresh() }
    private val runtimeChanged: () -> Unit = {
        refreshHandler.removeCallbacks(refreshNow)
        refreshHandler.post(refreshNow)
    }
    private val refreshTick = object : Runnable {
        override fun run() {
            if (!updating) return
            refreshNow.run()
            refreshHandler.postDelayed(this, 1_000L)
        }
    }
    private val exportExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val exportDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val app = applicationContext
            exportExecutor.execute {
                val result = runCatching {
                    val connections = ConnectionStore(app)
                    val knownHosts = java.io.File(app.filesDir, "ssh/known_hosts")
                    val header = app.getSharedPreferences("desktop_header", MODE_PRIVATE)
                    val json = SettingsExport.build(
                        connections.getAll(), connections.getLastUsed()?.id,
                        app.getSharedPreferences("PortActivity", MODE_PRIVATE).getBoolean("developer_mode", false),
                        if (knownHosts.exists()) knownHosts.readText() else "",
                        darkHeader = header.getBoolean("dark", true),
                        mergeTitlebar = header.getBoolean("merge_titlebar", true),
                        selectionCopy = header.getBoolean("selection_copy", true),
                        touchControls = if (header.contains("touch_controls")) header.getBoolean("touch_controls", false) else null,
                        terminalSelectionMode = header.getBoolean("terminal_selection_mode", false),
                    ).toString(2)
                    checkNotNull(app.contentResolver.openOutputStream(uri, "wt")) { "Unable to open export file" }
                        .bufferedWriter(Charsets.UTF_8).use { it.write(json) }
                }
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(app, if (result.isSuccess) R.string.export_complete else R.string.export_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun confirmExport() {
        val colors = surface
        AlertDialog.Builder(this).setCustomTitle(colors.dialogTitle(getString(R.string.export_settings)))
            .setMessage(R.string.export_settings_description)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.export_settings) { _, _ -> exportDocument.launch("DeXCode-settings.json") }
            .show().also { colors.style(it); it.findViewById<TextView>(android.R.id.message)?.setTextColor(colors.ink) }
    }

    override fun onStart() {
        super.onStart()
        if (renderedDark != surface.dark) renderConnections()
        updating = true
        RuntimeState.store.addListener(runtimeChanged)
        refreshHandler.post(refreshTick)
    }

    override fun onStop() {
        updating = false
        RuntimeState.store.removeListener(runtimeChanged)
        refreshHandler.removeCallbacks(refreshTick)
        refreshHandler.removeCallbacks(refreshNow)
        super.onStop()
    }

    override fun onDestroy() {
        exportExecutor.shutdown()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        renderConnections()
        handleShortcut(intent)
    }

    private fun renderConnections() {
        screen?.let { filterQuery = it.filter; selectedConnectionId = it.selectedId }
        val next = LauncherScreen(this, store, launcherActions).apply {
            filter = filterQuery
            selectedId = selectedConnectionId
        }
        screen = next
        renderedDark = next.surface.dark
        setContentView(next.build())
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        val editingSearch = screen?.searchField?.hasFocus() == true
        val scrollPosition = screen?.scrollView?.scrollY ?: 0
        super.onConfigurationChanged(newConfig)
        renderConnections()
        screen?.scrollView?.let { view -> view.post { view.scrollTo(0, scrollPosition) } }
        if (editingSearch) screen?.searchField?.apply { requestFocus(); setSelection(text.length) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("connectionFilter", screen?.filter ?: filterQuery)
        outState.putString("selectedConnection", screen?.selectedId ?: selectedConnectionId)
        super.onSaveInstanceState(outState)
    }

    // ---------- connection editor ----------

    private fun showEditor(existing: Connection?, initialKind: Kind = Kind.SSH) {
        val colors = surface
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(4), dp(22), dp(8))
        }
        fun label(value: Int) = colors.label(getString(value), 13f).apply {
            setTypeface(null, Typeface.BOLD); setPadding(0, dp(14), 0, dp(6))
        }
        fun helper(value: String) = colors.label(value, 12f, true).apply { setPadding(0, dp(6), 0, 0) }
        /** Label above, the input, then an optional helper; the input grows with the font scale. */
        fun field(labelRes: Int, input: View, helperText: String? = null) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(labelRes))
            addView(input, LinearLayout.LayoutParams(-1, -2))
            helperText?.let { addView(helper(it)) }
        }

        // ----- kind: SSH, Web URL, or VS Code tunnel (a Web URL on vscode.dev) -----
        val initialTunnel = existing?.kind == Kind.WEB && UrlUtils.isVsCodeTunnelUrl(existing.url)
        var kindIndex = when {
            existing == null -> if (initialKind == Kind.SSH) 0 else 1
            existing.kind == Kind.SSH -> 0
            initialTunnel -> 2
            else -> 1
        }
        fun currentKind() = if (kindIndex == 0) Kind.SSH else Kind.WEB

        val nameInput = colors.input(getString(R.string.connection_name), existing?.name.orEmpty())
        val urlInput = colors.input("http://192.168.1.20:8080", if (existing?.kind == Kind.WEB && !initialTunnel) existing.url else "", mono = true).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val tunnelInput = colors.input("https://vscode.dev/tunnel/…", if (initialTunnel) existing!!.url else "", mono = true).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        fun numericInput(value: Int) = colors.input("", String.format(Locale.getDefault(), "%d", value)).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val sshHostInput = colors.input("home-server.tailnet.ts.net", existing?.sshHost.orEmpty(), mono = true).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val sshPortInput = numericInput(existing?.sshPort ?: 22)
        val sshUsernameInput = colors.input("ubuntu", existing?.sshUsername.orEmpty())
        val workspaceInput = colors.input("~/projects/app", existing?.workspacePath.orEmpty(), mono = true)
        val remotePortInput = numericInput(existing?.remotePort ?: 8080)
        val commandPrefixInput = colors.input("wsl.exe -d Ubuntu --", existing?.remoteCommandPrefix.orEmpty(), mono = true)
        selectedKeyUri = existing?.sshKeyUri?.let(Uri::parse)
        keyLabel = colors.label(selectedKeyUri?.lastPathSegment ?: getString(R.string.launcher_key_optional), 14f).apply {
            setTypeface(null, Typeface.BOLD)
        }
        val keyCard = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56); setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat(); setColor(colors.card); setStroke(dp(1), colors.line, dp(6).toFloat(), dp(4).toFloat())
            }
            isFocusable = true; contentDescription = getString(R.string.select_ssh_key)
            setOnClickListener { keyPicker.launch(arrayOf("application/octet-stream", "text/plain", "*/*")) }
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(com.example.dexcode.ui.HeaderIconDrawable(com.example.dexcode.ui.HeaderIcon.SETTINGS, colors.muted, dp(20)))
            }, LinearLayout.LayoutParams(dp(22), dp(22)))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                addView(keyLabel)
                addView(colors.label(getString(R.string.launcher_key_hint), 12f, true))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }

        // ----- appearance: icon and header image belong to the connection -----
        // Images are versioned files: picks made here are pruned again if the editor is cancelled.
        val editingId = existing?.id ?: UUID.randomUUID().toString()
        var iconChoice = IconPickerDialog.Choice(existing?.iconGlyph.orEmpty(), existing?.iconText.orEmpty(),
            existing?.iconColor ?: -1, existing?.iconImageVersion ?: 0L)
        var backdropVersion = existing?.backdropVersion ?: 0L
        var backdropDim = existing?.backdropDim ?: HeaderBackdrop.DEFAULT_DIM
        var backdropImage = ConnectionImages.load(applicationContext, editingId, ConnectionImages.Slot.BACKDROP, backdropVersion)
        var saved = false
        val iconPreview = ImageView(this)
        val backdropPreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = colors.shape(radius = 12)
            clipToOutline = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val backdropEmpty = colors.label(getString(R.string.header_backdrop_none_long), 13f, true).apply {
            gravity = Gravity.CENTER
            background = colors.shape(radius = 12)
        }
        val dimButton = colors.button("") {}
        val removeBackdropButton = colors.button(getString(R.string.header_backdrop_remove_short)) {}
        fun renderAppearance() {
            val resolved = ConnectionAppearance.resolve(editingId, currentKind(), iconChoice.glyph,
                iconChoice.text, iconChoice.color, iconChoice.imageVersion != 0L)
            iconPreview.setImageDrawable(ConnectionIconDrawable(resolved,
                ConnectionImages.load(applicationContext, editingId, ConnectionImages.Slot.ICON, iconChoice.imageVersion), dp(64)))
            val hasImage = backdropImage != null
            backdropPreview.setImageBitmap(backdropImage)
            backdropPreview.setColorFilter(Color.argb((HeaderBackdrop.dim(backdropDim) * 255).toInt(), 0, 0, 0),
                android.graphics.PorterDuff.Mode.SRC_ATOP)
            backdropPreview.visibility = if (hasImage) View.VISIBLE else View.GONE
            backdropEmpty.visibility = if (hasImage) View.GONE else View.VISIBLE
            dimButton.text = getString(R.string.header_backdrop_dim, getString(HeaderBackdrop.dimLabel(backdropDim)))
            dimButton.visibility = if (hasImage) View.VISIBLE else View.GONE
            removeBackdropButton.visibility = if (hasImage) View.VISIBLE else View.GONE
        }
        fun openIconPicker() {
            IconPickerDialog(this, colors, editingId, currentKind()) { onVersion ->
                pickConnectionImage(editingId, ConnectionImages.Slot.ICON, onVersion)
            }.show(iconChoice) { choice -> iconChoice = choice; renderAppearance() }
        }
        iconPreview.contentDescription = getString(R.string.icon_picker_title)
        iconPreview.setOnClickListener { openIconPicker() }
        dimButton.setOnClickListener {
            backdropDim = (backdropDim + 1) % HeaderBackdrop.dimLevelCount
            renderAppearance()
        }
        removeBackdropButton.setOnClickListener {
            backdropVersion = 0L
            backdropImage = null
            renderAppearance()
        }

        form.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
            addView(iconPreview, LinearLayout.LayoutParams(dp(64), dp(64)))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, 0, 0)
                addView(colors.label(getString(R.string.icon_picker_title), 15f).apply { setTypeface(null, Typeface.BOLD) })
                addView(colors.label(getString(R.string.launcher_icon_hint), 12f, true))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(colors.button(getString(R.string.launcher_change)) { openIconPicker() })
        })

        // Segmented kind switch.
        val segments = mutableListOf<TextView>()
        val kindSwitch = LinearLayout(this).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(colors.line) }
        }
        listOf(R.string.ssh_workspace_type, R.string.web_url_type, R.string.header_kind_tunnel).forEachIndexed { index, title ->
            val segment = TextView(this).apply {
                text = getString(title); gravity = Gravity.CENTER; textSize = 13f; maxLines = 1
                setTypeface(null, Typeface.BOLD); minHeight = dp(40); isFocusable = true
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            segments += segment
            kindSwitch.addView(segment, LinearLayout.LayoutParams(0, -2, 1f))
        }
        form.addView(kindSwitch, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        form.addView(field(R.string.connection_name, nameInput))

        val sshFields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sshFields.addView(field(R.string.ssh_host, sshHostInput, getString(R.string.launcher_host_hint)))
        sshFields.addView(LinearLayout(this).apply {
            addView(field(R.string.ssh_username, sshUsernameInput), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
            addView(field(R.string.workspace_path, workspaceInput), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) })
        })
        sshFields.addView(label(R.string.ssh_key))
        sshFields.addView(keyCard, LinearLayout.LayoutParams(-1, -2))
        sshFields.addView(helper(getString(R.string.ssh_setup_note)))
        val advanced = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val advancedSummary = colors.label("", 12f, true)
        fun updateAdvancedSummary() {
            val prefix = commandPrefixInput.text.toString().trim()
            advancedSummary.text = if (advanced.visibility == View.VISIBLE) getString(R.string.launcher_close)
            else getString(R.string.launcher_advanced_summary, sshPortInput.text.toString(), remotePortInput.text.toString(),
                prefix.ifBlank { getString(R.string.launcher_no_prefix) })
        }
        sshFields.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(52)
            setPadding(0, dp(8), 0, 0)
            isFocusable = true
            addView(colors.label(getString(R.string.home_advanced_ssh), 14f).apply { setTypeface(null, Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(advancedSummary)
            setOnClickListener {
                advanced.visibility = if (advanced.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                updateAdvancedSummary()
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        advanced.addView(LinearLayout(this).apply {
            addView(field(R.string.ssh_port, sshPortInput), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
            addView(field(R.string.remote_port, remotePortInput), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) })
        })
        advanced.addView(field(R.string.remote_command_prefix, commandPrefixInput, getString(R.string.launcher_prefix_hint)))
        sshFields.addView(advanced)
        updateAdvancedSummary()

        val webFields = field(R.string.launcher_server_url, urlInput, getString(R.string.launcher_server_url_hint))
        val tunnelFields = field(R.string.launcher_tunnel_url, tunnelInput, getString(R.string.launcher_tunnel_url_hint))
        form.addView(sshFields); form.addView(webFields); form.addView(tunnelFields)

        form.addView(label(R.string.header_backdrop))
        form.addView(FrameLayout(this).apply {
            addView(backdropPreview, FrameLayout.LayoutParams(-1, -1))
            addView(backdropEmpty, FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, dp(64)))
        form.addView(LinearLayout(this).apply {
            addView(colors.button(getString(R.string.header_backdrop_choose)) {
                pickConnectionImage(editingId, ConnectionImages.Slot.BACKDROP) { version ->
                    backdropVersion = version
                    backdropImage = ConnectionImages.load(applicationContext, editingId, ConnectionImages.Slot.BACKDROP, version)
                    renderAppearance()
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(dimButton, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) })
            addView(removeBackdropButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        lateinit var dialog: AlertDialog
        if (existing != null) {
            form.addView(colors.label(getString(R.string.launcher_delete_connection), 14f).apply {
                setTypeface(null, Typeface.BOLD); setTextColor(colors.danger)
                gravity = Gravity.CENTER; minHeight = dp(48); isFocusable = true
                setPadding(0, dp(8), 0, 0)
                setOnClickListener {
                    store.remove(existing.id)
                    ConnectionImages.delete(applicationContext, existing.id)
                    saved = true
                    dialog.dismiss()
                    renderConnections()
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        }

        fun renderKind() {
            segments.forEachIndexed { index, segment ->
                val on = index == kindIndex
                segment.setTextColor(if (on) colors.accent else colors.muted)
                segment.background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(if (on) colors.card else Color.TRANSPARENT) }
                segment.isSelected = on
                segment.contentDescription = segment.text.toString() + if (on) ", ✓" else ""
            }
            sshFields.visibility = if (kindIndex == 0) View.VISIBLE else View.GONE
            webFields.visibility = if (kindIndex == 1) View.VISIBLE else View.GONE
            tunnelFields.visibility = if (kindIndex == 2) View.VISIBLE else View.GONE
            renderAppearance() // The automatic icon follows the connection kind.
        }
        segments.forEachIndexed { index, segment -> segment.setOnClickListener { kindIndex = index; renderKind() } }
        renderKind()

        dialog = AlertDialog.Builder(this)
            .setCustomTitle(colors.dialogTitle(getString(if (existing == null) R.string.add_connection else R.string.edit)))
            .setView(ScrollView(this).apply { addView(form) })
            .setNegativeButton(R.string.cancel, null)
            .setNeutralButton(R.string.save, null)
            .setPositiveButton(R.string.launcher_save_and_connect, null)
            .create()
        dialog.setOnDismissListener {
            if (!saved) {
                // Drop images picked in this editor; keep whatever is saved (possibly changed from a window meanwhile).
                val kept = store.get(editingId)
                ConnectionImages.prune(applicationContext, editingId, kept?.iconImageVersion ?: 0L, kept?.backdropVersion ?: 0L)
            }
        }
        fun save(connect: Boolean) {
            val name = nameInput.text.toString().trim()
            val kind = currentKind()
            val host = sshHostInput.text.toString().trim()
            val sshUsername = sshUsernameInput.text.toString().trim()
            val url = UrlUtils.normalizeServerUrl((if (kindIndex == 2) tunnelInput else urlInput).text.toString())
            val sshPort = sshPortInput.text.toString().toIntOrNull()
            val remotePort = remotePortInput.text.toString().toIntOrNull()
            when {
                name.isEmpty() -> nameInput.error = getString(R.string.enter_name)
                kindIndex == 1 && url == null -> urlInput.error = getString(R.string.invalid_url)
                kindIndex == 2 && (url == null || !UrlUtils.isVsCodeTunnelUrl(url)) -> tunnelInput.error = getString(R.string.launcher_invalid_tunnel)
                kind == Kind.SSH && host.isEmpty() -> sshHostInput.error = getString(R.string.invalid_ssh_host)
                kind == Kind.SSH && sshUsername.isEmpty() -> sshUsernameInput.error = getString(R.string.invalid_ssh_username)
                kind == Kind.SSH && sshPort !in 1..65535 -> { advanced.visibility = View.VISIBLE; updateAdvancedSummary(); sshPortInput.error = getString(R.string.invalid_ssh_port) }
                kind == Kind.SSH && remotePort !in 1..65535 -> { advanced.visibility = View.VISIBLE; updateAdvancedSummary(); remotePortInput.error = getString(R.string.invalid_remote_port) }
                else -> {
                    val connection = store.upsert(Connection(
                        id = editingId,
                        name = name,
                        url = if (kind == Kind.WEB) url.orEmpty() else "",
                        kind = kind,
                        sshHost = host,
                        sshPort = sshPort ?: 22,
                        sshUsername = sshUsername,
                        workspacePath = workspaceInput.text.toString().trim(),
                        remotePort = remotePort ?: 8080,
                        sshLocalPort = existing?.sshLocalPort ?: 0,
                        sshKeyUri = if (kind == Kind.SSH) selectedKeyUri?.toString() else null,
                        remoteCommandPrefix = commandPrefixInput.text.toString().trim(),
                        lastUsedAt = existing?.lastUsedAt ?: 0L,
                        fixedPortBindings = existing?.fixedPortBindings ?: emptyMap(),
                        iconGlyph = iconChoice.glyph,
                        iconText = iconChoice.text,
                        iconColor = iconChoice.color,
                        iconImageVersion = iconChoice.imageVersion,
                        backdropVersion = backdropVersion,
                        backdropDim = backdropDim,
                    ))
                    saved = true
                    ConnectionImages.prune(applicationContext, editingId, iconChoice.imageVersion, backdropVersion)
                    RuntimeState.store.changed()
                    dialog.dismiss()
                    if (connect) openConnection(connection) else renderConnections()
                }
            }
        }
        dialog.setOnShowListener {
            colors.style(dialog)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save(connect = true) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { save(connect = false) }
        }
        dialog.show()
    }

    private fun openConnection(connection: Connection) {
        store.markLastUsed(connection.id)
        val activity = if (connection.kind == Kind.SSH) SshCodeActivity::class.java else CodeActivity::class.java
        startActivity(
            Intent(this, activity)
                .putExtra(CodeActivity.EXTRA_CONNECTION_ID, connection.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT),
        )
    }

    /** The "Restore session" shortcut reopens the newest recent session. */
    private fun handleShortcut(intent: Intent?) {
        if (intent?.action != ACTION_RESTORE_SESSION) return
        intent.action = Intent.ACTION_MAIN
        val latest = SessionHistory.recent(this).firstOrNull()
        when {
            latest == null -> Toast.makeText(this, R.string.session_none, Toast.LENGTH_SHORT).show()
            !SessionHistory.restore(this, latest) -> Toast.makeText(this, R.string.session_restore_failed, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val EXTRA_SHOW_CONNECTIONS = "show_connections"
        const val ACTION_RESTORE_SESSION = "com.example.dexcode.RESTORE_SESSION"

        /** Shows the connections page. There is only one, so an open one comes to the front. */
        fun show(context: android.content.Context) {
            context.startActivity(Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_SHOW_CONNECTIONS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
