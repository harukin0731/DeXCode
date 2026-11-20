package com.example.dexcode

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.Base64
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionStore
import com.example.dexcode.data.Kind
import com.example.dexcode.runtime.RuntimeState
import com.example.dexcode.ssh.SshSessionManager
import com.example.dexcode.tabs.TabHosts
import com.example.dexcode.tabs.TabKind
import com.example.dexcode.tabs.TabSpec
import com.example.dexcode.tabs.WorkspaceHostActivity
import com.example.dexcode.tabs.WorkspaceTab
import com.example.dexcode.ui.AppSurface
import com.example.dexcode.ui.ConnectionChrome
import com.example.dexcode.ui.ConnectionIcons
import com.example.dexcode.ui.HeaderIcon
import com.example.dexcode.ui.HeaderIconDrawable
import com.example.dexcode.ui.ShortcutHelp
import com.example.dexcode.ui.TabStrip
import com.example.dexcode.util.dp
import com.jcraft.jsch.ChannelExec
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import org.json.JSONObject

/** A window that opens with an SSH terminal tab. */
class TerminalActivity : WorkspaceHostActivity() {
    override val initialKind = TabKind.TERMINAL

    companion object {
        fun open(activity: Activity, connectionId: String) {
            activity.startActivity(TabSpec(TabKind.TERMINAL, connectionId).windowIntent(activity))
        }
    }
}

/**
 * A plain SSH terminal for quick work that does not need VS Code: the connection's login shell in
 * xterm.js, started in the workspace folder, with the same header identity as the editor window.
 */
class TerminalTab : WorkspaceTab() {
    private val executor = Executors.newCachedThreadPool()
    private lateinit var connection: Connection
    private lateinit var surface: AppSurface
    private lateinit var chrome: ConnectionChrome
    private lateinit var web: WebView
    private lateinit var subtitle: TextView
    private lateinit var reconnect: TextView
    private lateinit var keyboard: ImageView
    private lateinit var root: LinearLayout
    private lateinit var files: ImageView
    private lateinit var editor: ImageView
    private lateinit var more: ImageView
    private lateinit var titleBlock: LinearLayout
    private lateinit var tabScroll: HorizontalScrollView
    private lateinit var strip: TabStrip

    @Volatile private var manager: SshSessionManager? = null
    @Volatile private var channel: ChannelExec? = null
    @Volatile private var input: OutputStream? = null
    @Volatile private var pageReady = false
    @Volatile private var destroyed = false
    private var cols = 80
    private var rows = 24
    private var generation = 0

    /** Output waiting for the page; the reader blocks above [MAX_PENDING] so a flood cannot exhaust memory. */
    private val pending = ByteArrayOutputStream()
    private val pendingLock = Object()
    private var flushQueued = false
    private val stripUpdate: () -> Unit = { activity?.runOnUiThread { if (isAdded) renderStrip() } }

    private val act get() = requireActivity() as WorkspaceHostActivity
    private fun dp(value: Int) = act.dp(value)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val found = ConnectionStore(requireContext()).get(connectionId)?.takeIf { it.kind == Kind.SSH }
        if (found == null) { finish(); return }
        connection = found
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        if (!::connection.isInitialized) return View(requireContext())
        surface = AppSurface(act, act.getSharedPreferences("desktop_header", 0).getBoolean("dark", true))
        chrome = ConnectionChrome(act, connection, surface)
        buildLayout()
        connect()
        return root
    }

    override fun onTabShown() {
        if (!::chrome.isInitialized) return
        act.title = getString(R.string.terminal_title, connection.name)
        chrome.setTaskDescription(act.title.toString())
        chrome.applyWindow()
        renderStrip()
        if (pageReady) { web.requestFocus(); js("dex.focus()") }
    }

    override fun onStart() {
        super.onStart()
        RuntimeState.store.addListener(stripUpdate)
        TabHosts.addListener(stripUpdate)
        if (::strip.isInitialized) renderStrip()
    }

    override fun onStop() {
        RuntimeState.store.removeListener(stripUpdate)
        TabHosts.removeListener(stripUpdate)
        super.onStop()
    }

    private fun buildLayout() {
        files = headerButton(HeaderIcon.FOLDER, R.string.home_open_files) { openFiles() }
        editor = headerButton(HeaderIcon.WINDOW, R.string.terminal_open_editor) { openEditor() }
        more = headerButton(HeaderIcon.MORE, R.string.launcher_menu) { showMore() }
        subtitle = TextView(act).apply {
            textSize = 12f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setTextColor(chrome.muted)
        }
        reconnect = surface.retryButton(getString(R.string.terminal_reconnect)) { connect() }.apply {
            contentDescription = getString(R.string.terminal_reconnect); tooltipText = contentDescription
            visibility = View.GONE
        }
        keyboard = headerButton(HeaderIcon.KEYBOARD, R.string.shortcuts_title) { ShortcutHelp.terminal(act, surface) }
        titleBlock = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(act).apply { setImageDrawable(chrome.icon(32)) }, LinearLayout.LayoutParams(dp(32), dp(32)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
                addView(TextView(act).apply {
                    text = connection.name; textSize = 16f; setTypeface(null, Typeface.BOLD)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setTextColor(chrome.ink)
                })
                addView(subtitle)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        strip = TabStrip(act)
        tabScroll = HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(strip.view) }
        val header = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(4), 0)
            addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
            addView(tabScroll, LinearLayout.LayoutParams(0, dp(44), 1f))
            addView(reconnect, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6); marginStart = dp(6) })
            addView(files, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(editor, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(keyboard, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(more, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(headerButton(HeaderIcon.PASTE, R.string.files_paste) { pasteClipboard() })
        }
        web = createWeb()
        root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, LinearLayout.LayoutParams(-1, -2))
            addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        chrome.install(root, dp(6), headerDp = 48, fadeDp = 140, header = header)
        updateHeaderWidth()
    }

    private fun renderStrip() {
        if (!::strip.isInitialized) return
        strip.render(RuntimeState.store.snapshotWindows(), ConnectionStore(act).getAll().associateBy { it.id },
            TabStrip.Style(surface.dark, chrome.ink, chrome.muted,
                if (chrome.hasImage) Color.argb(70, 255, 255, 255) else surface.raised,
                if (chrome.hasImage) Color.argb(110, 255, 255, 255) else surface.line, chrome.hasImage)) { owner, size ->
            ConnectionIcons.drawable(act, owner, size)
        }
    }

    private fun openFiles() = act.addTab(TabSpec(TabKind.FILES, connection.id))

    private fun openEditor() = act.addTab(TabSpec(TabKind.SSH_EDITOR, connection.id))

    /** Phones keep the connection name readable: files and the editor move into a menu, tabs into the title. */
    private fun updateHeaderWidth(config: Configuration = resources.configuration) {
        val narrow = config.screenWidthDp < 520
        files.visibility = if (narrow) View.GONE else View.VISIBLE
        editor.visibility = if (narrow) View.GONE else View.VISIBLE
        more.visibility = if (narrow) View.VISIBLE else View.GONE
        keyboard.visibility = if (narrow) View.GONE else View.VISIBLE
        titleBlock.visibility = if (narrow) View.VISIBLE else View.GONE
        tabScroll.visibility = if (narrow) View.GONE else View.VISIBLE
        // Icon only on phones, so the connection name keeps its room.
        reconnect.text = if (narrow) "" else getString(R.string.terminal_reconnect)
        reconnect.compoundDrawablePadding = if (narrow) 0 else dp(8)
        reconnect.setPadding(if (narrow) dp(13) else dp(14), 0, if (narrow) dp(13) else dp(18), 0)
    }

    private fun showMore() = android.widget.PopupMenu(act, more).apply {
        menu.add(0, 1, 0, R.string.home_open_files)
        menu.add(0, 2, 1, R.string.terminal_open_editor)
        menu.add(0, 3, 2, R.string.shortcuts_title)
        menu.add(0, 5, 3, R.string.tab_new)
        if (act.tabs.size > 1) menu.add(0, 4, 4, R.string.tab_close)
        setOnMenuItemClickListener {
            when (it.itemId) { 1 -> openFiles(); 2 -> openEditor(); 3 -> ShortcutHelp.terminal(act, surface); 5 -> act.newTab(); else -> finish() }
            true
        }
    }.show()

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWeb(): WebView = WebView(act).apply {
        setBackgroundColor(Color.TRANSPARENT)
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.textZoom = 100
        isFocusable = true; isFocusableInTouchMode = true
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                return true
            }

            // Without this the system kills the whole app when the renderer dies; the SSH session survives
            // in this tab, so only the page is rebuilt (its scrollback is lost).
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                if (view !== web || destroyed) return true
                pageReady = false
                val index = root.indexOfChild(view)
                root.removeView(view)
                view.destroy()
                web = createWeb()
                root.addView(web, index, LinearLayout.LayoutParams(-1, 0, 1f))
                return true
            }
        }
        addJavascriptInterface(Bridge(), "DeXTerm")
        loadUrl("file:///android_asset/terminal/index.html")
    }

    private fun headerButton(icon: HeaderIcon, label: Int, run: () -> Unit) = ImageView(act).apply {
        setImageDrawable(HeaderIconDrawable(icon, chrome.ink, dp(19)))
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = getString(label); tooltipText = contentDescription
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x337faaff), null,
            surface.shape(Color.WHITE, 22, false))
        isFocusable = true
        setOnClickListener { run() }
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
    }

    private fun theme(): JSONObject {
        val dark = surface.dark
        fun hex(color: Int) = String.format("#%06X", 0xFFFFFF and color)
        val ansi = if (dark) listOf("#1b2230", "#f07a7a", "#4cc38a", "#e5c07b", "#7fa6ff", "#c792ea", "#56c8d8", "#d7deea",
            "#5c6b82", "#ff9b9b", "#7ee2b0", "#ffd88a", "#a9c4ff", "#dab3ff", "#8be3ee", "#ffffff")
        else listOf("#1e2b3f", "#ab2e2e", "#167050", "#8a5a00", "#285ec2", "#7a3db8", "#0b7285", "#c9d3e1",
            "#64748a", "#d03b3b", "#1f8f63", "#a86f00", "#3b74e0", "#9450d6", "#0f8fa6", "#f1f5fb")
        val names = listOf("black", "red", "green", "yellow", "blue", "magenta", "cyan", "white",
            "brightBlack", "brightRed", "brightGreen", "brightYellow", "brightBlue", "brightMagenta", "brightCyan", "brightWhite")
        return JSONObject().apply {
            put("background", "rgba(0,0,0,0)")
            put("foreground", hex(surface.ink))
            put("cursor", hex(surface.accent))
            put("cursorAccent", hex(surface.background))
            put("selectionBackground", if (dark) "rgba(127,166,255,0.35)" else "rgba(37,95,195,0.25)")
            names.zip(ansi).forEach { (name, value) -> put(name, value) }
            put("bar", hex(surface.chrome)); put("key", hex(surface.raised)); put("line", hex(surface.line))
            put("accentFill", hex(surface.accentFill)); put("thumb", if (dark) "rgba(157,172,194,0.35)" else "rgba(100,116,138,0.35)")
        }
    }

    private fun hasTouchKeyboardOnly(config: Configuration = resources.configuration) =
        config.keyboard == Configuration.KEYBOARD_NOKEYS || config.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_YES

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::files.isInitialized) return
        updateHeaderWidth(newConfig)
        if (pageReady) js("dex.touch(${hasTouchKeyboardOnly(newConfig)})")
    }

    // ---------- SSH ----------

    private fun connect() {
        val run = ++generation
        closeSession()
        reconnect.visibility = View.GONE
        status(getString(R.string.terminal_connecting, connection.sshHost), "Connecting")
        val prompts = SshPrompts(act, connection.id)
        val session = SshSessionManager(act.applicationContext, connection, object : SshSessionManager.Interaction {
            override fun status(message: String) { runOnUiThread { if (run == generation) subtitle.text = message } }
            override fun confirmHostKey(message: String) = prompts.confirmHostKey(message)
            override fun askSecret(kind: SshSessionManager.SecretKind, prompt: String?) = prompts.askSecret(kind, prompt)
        }, tabId)
        manager = session
        executor.execute {
            val opened = runCatching {
                session.connectFiles()
                session.openTerminal(cols, rows)
            }
            runOnUiThread {
                if (run != generation || destroyed) { opened.getOrNull()?.disconnect(); return@runOnUiThread }
                opened.onSuccess { started(it, run) }.onFailure {
                    status(getString(R.string.terminal_failed, it.message.orEmpty()), "SSH connection failed: ${it.message.orEmpty()}")
                    reconnect.visibility = View.VISIBLE
                    writeLocal("\r\n\u001b[31m" + getString(R.string.terminal_failed, it.message.orEmpty()) + "\u001b[0m\r\n\u001b[2m" + getString(R.string.terminal_enter_to_reconnect) + "\u001b[0m\r\n")
                }
            }
        }
    }

    private fun started(shell: ChannelExec, run: Int) {
        channel = shell
        input = shell.outputStream
        val stream = shell.inputStream
        status("${connection.sshUsername}@${connection.sshHost} · ${connection.workspacePath.ifBlank { "~" }}", "Terminal loaded")
        if (pageReady && isSelectedTab) js("dex.focus()")
        executor.execute {
            val buffer = ByteArray(16 * 1024)
            runCatching {
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (count > 0) queueOutput(buffer, count)
                }
            }
            runOnUiThread {
                if (run != generation || destroyed) return@runOnUiThread
                val code = shell.exitStatus
                val message = if (code >= 0) getString(R.string.terminal_exited, code) else getString(R.string.terminal_disconnected)
                writeLocal("\r\n\u001b[2m[$message] " + getString(R.string.terminal_enter_to_reconnect) + "\u001b[0m\r\n")
                status(message, "SSH disconnected")
                reconnect.visibility = View.VISIBLE
                closeSession()
            }
        }
    }

    private fun queueOutput(bytes: ByteArray, count: Int) {
        synchronized(pendingLock) {
            while (pending.size() > MAX_PENDING && !destroyed) pendingLock.wait(200)
            pending.write(bytes, 0, count)
            if (flushQueued) return
            flushQueued = true
        }
        // A short delay batches bursts (builds, `cat` of a large file) into fewer bridge calls.
        web.postDelayed(::flushOutput, 8)
    }

    private fun flushOutput() {
        val chunk = synchronized(pendingLock) {
            flushQueued = false
            pending.toByteArray().also { pending.reset(); pendingLock.notifyAll() }
        }
        if (chunk.isEmpty()) return
        if (!pageReady) { synchronized(pendingLock) { pending.write(chunk) }; return }
        js("dex.write('${Base64.encodeToString(chunk, Base64.NO_WRAP)}')")
    }

    /** App messages go through the output queue, so they also reach a page that is still loading. */
    private fun writeLocal(text: String) = text.toByteArray(Charsets.UTF_8).let { queueOutput(it, it.size) }

    private fun send(data: String) = sendBytes(data.toByteArray(Charsets.UTF_8))

    private fun sendBytes(bytes: ByteArray) {
        val stream = input ?: return
        executor.execute { runCatching { stream.write(bytes); stream.flush() } }
    }

    private fun status(text: String, value: String) {
        subtitle.text = text
        phase(value)
    }

    private fun closeSession() {
        val shell = channel; val session = manager
        channel = null; input = null; manager = null
        executor.execute { runCatching { shell?.disconnect() }; runCatching { session?.close() } }
    }

    private fun pasteClipboard() {
        val text = act.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(act)?.toString().orEmpty()
        if (text.isNotEmpty() && pageReady) js("dex.paste(${JSONObject.quote(text)})")
    }

    private fun js(script: String) { if (!destroyed && ::web.isInitialized) web.evaluateJavascript(script, null) }

    override fun onDestroyView() {
        destroyed = true
        generation++
        closeSession()
        synchronized(pendingLock) { pendingLock.notifyAll() }
        if (::web.isInitialized) web.destroy()
        executor.shutdown()
        super.onDestroyView()
    }

    /** Calls from the page; they arrive on a WebView thread. */
    private inner class Bridge {
        @JavascriptInterface fun ready(c: Int, r: Int) = runOnUiThread {
            pageReady = true
            val font = act.getSharedPreferences("terminal", 0).getInt("font", 14)
            js("dex.theme(${theme()}); dex.touch(${hasTouchKeyboardOnly()})")
            if (font != 14) js("dex.fontSize($font)")
            resize(c, r)
            flushOutput()
            if (isSelectedTab) { web.requestFocus(); js("dex.focus()") }
        }
        @JavascriptInterface fun input(data: String) {
            // After the shell ends, Enter reconnects like a terminal app does.
            if (input == null && (data == "\r" || data == "\n")) runOnUiThread { if (reconnect.visibility == View.VISIBLE) connect() } else send(data)
        }
        @JavascriptInterface fun binary(data: String) = sendBytes(ByteArray(data.length) { data[it].code.toByte() })
        @JavascriptInterface fun resize(c: Int, r: Int) {
            if (c <= 0 || r <= 0) return
            cols = c; rows = r
            val shell = channel ?: return
            executor.execute { runCatching { shell.setPtySize(c, r, 0, 0) } }
        }
        @JavascriptInterface fun title(value: String) = Unit
        @JavascriptInterface fun copy(text: String) = runOnUiThread {
            act.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("terminal", text))
            Toast.makeText(act, R.string.terminal_copied, Toast.LENGTH_SHORT).show()
        }
        @JavascriptInterface fun paste() = runOnUiThread { pasteClipboard() }
        @JavascriptInterface fun help() = runOnUiThread { ShortcutHelp.terminal(act, surface) }
        @JavascriptInterface fun fontSize(size: Int) {
            activity?.getSharedPreferences("terminal", 0)?.edit()?.putInt("font", size)?.apply()
        }
    }

    companion object {
        private const val MAX_PENDING = 1 shl 20
    }
}
