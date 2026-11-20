package com.example.dexcode

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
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
import com.example.dexcode.ui.ProjectFilesDialog
import com.example.dexcode.ui.TabStrip
import com.example.dexcode.util.dp
import java.util.concurrent.Executors

/** A window that opens with a project files tab. */
class ProjectFilesActivity : WorkspaceHostActivity() {
    override val initialKind = TabKind.FILES

    companion object {
        const val EXTRA_PROJECT_PATH = "project_files_path"

        fun spec(connectionId: String, path: String? = null) =
            TabSpec(TabKind.FILES, connectionId, Bundle().apply { path?.let { putString(EXTRA_PROJECT_PATH, it) } })

        fun open(activity: Activity, connectionId: String, path: String? = null) {
            activity.startActivity(spec(connectionId, path).windowIntent(activity))
        }
    }
}

/** The SFTP file manager as a tab, in the connection's colors. */
class FilesTab : WorkspaceTab() {
    private val executor = Executors.newSingleThreadExecutor()
    private var manager: SshSessionManager? = null
    private var files: ProjectFilesDialog? = null
    private lateinit var connection: Connection
    private lateinit var colors: AppSurface
    private lateinit var chrome: ConnectionChrome
    private lateinit var container: FrameLayout
    private var strip: TabStrip? = null
    private val stripUpdate: () -> Unit = { activity?.runOnUiThread { if (isAdded) renderStrip() } }
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) files?.setFolder(uri)
    }

    private val act get() = requireActivity() as WorkspaceHostActivity
    private val label get() = getString(R.string.project_files) + " · " + connection.name

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val found = ConnectionStore(requireContext()).get(connectionId)?.takeIf { it.kind == Kind.SSH }
        if (found == null) { finish(); return }
        connection = found
        onBack { files?.dismiss() ?: finish() }
    }

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, savedInstanceState: Bundle?): View {
        container = FrameLayout(requireContext())
        if (!::connection.isInitialized) return container
        colors = AppSurface(act, act.getSharedPreferences("desktop_header", 0).getBoolean("dark", true))
        chrome = ConnectionChrome(act, connection, colors)
        connect()
        return container
    }

    override fun onTabShown() {
        if (!::chrome.isInitialized) return
        act.title = label
        chrome.setTaskDescription(label)
        chrome.applyWindow()
        renderStrip()
    }

    override fun onStart() {
        super.onStart()
        RuntimeState.store.addListener(stripUpdate)
        TabHosts.addListener(stripUpdate)
        renderStrip()
    }

    override fun onStop() {
        RuntimeState.store.removeListener(stripUpdate)
        TabHosts.removeListener(stripUpdate)
        super.onStop()
    }

    /** Wide windows show the window's tabs in the title row. */
    private fun stripView(): View? {
        if (resources.configuration.screenWidthDp < 620) return null
        val next = TabStrip(act)
        strip = next
        return HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(next.view) }
    }

    private fun renderStrip() {
        val target = strip ?: return
        target.render(RuntimeState.store.snapshotWindows(), ConnectionStore(act).getAll().associateBy { it.id },
            TabStrip.Style(colors.dark, chrome.ink, chrome.muted,
                if (chrome.hasImage) Color.argb(70, 255, 255, 255) else colors.raised,
                if (chrome.hasImage) Color.argb(110, 255, 255, 255) else colors.line, chrome.hasImage)) { owner, size ->
            ConnectionIcons.drawable(act, owner, size)
        }
    }

    private fun show(view: View) {
        container.removeAllViews()
        container.addView(view, FrameLayout.LayoutParams(-1, -1))
    }

    private fun connect() {
        manager?.close()
        strip = null
        val status = colors.label(getString(R.string.files_working))
        val retry = colors.retryButton(getString(R.string.retry)) { connect() }.apply { visibility = View.GONE }
        // Wide windows keep their tabs while connecting (or after a failure), in the editor header's place.
        val heading = stripView()?.let { tabs ->
            LinearLayout(act).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(android.widget.ImageView(act).apply { setImageDrawable(chrome.icon(28)) }, LinearLayout.LayoutParams(act.dp(28), act.dp(28)).apply { marginStart = act.dp(4); marginEnd = act.dp(6) })
                addView(tabs, LinearLayout.LayoutParams(0, act.dp(44), 1f))
            }
        } ?: colors.label(label, 20f).apply { setTextColor(chrome.ink); gravity = Gravity.CENTER_VERTICAL }
        val loading = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(heading, LinearLayout.LayoutParams(-1, act.dp(48)))
            addView(status)
            addView(retry, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(16) })
        }
        show(loading)
        chrome.install(loading, act.dp(12), headerDp = 48, header = heading)
        renderStrip()
        val prompts = SshPrompts(act, connection.id)
        val session = SshSessionManager(act.applicationContext, connection, object : SshSessionManager.Interaction {
            override fun status(message: String) { runOnUiThread { status.text = message } }
            override fun confirmHostKey(message: String) = prompts.confirmHostKey(message)
            override fun askSecret(kind: SshSessionManager.SecretKind, prompt: String?) = prompts.askSecret(kind, prompt)
        }, tabId)
        manager = session
        phase("Connecting")
        executor.execute {
            val result = runCatching { session.connectFiles() }
            runOnUiThread {
                if (manager !== session) return@runOnUiThread
                result.onSuccess {
                    phase("Files loaded")
                    val path = extras.getString(ProjectFilesActivity.EXTRA_PROJECT_PATH)
                        ?: connection.workspacePath.trim().removePrefix("~/").takeUnless { it.isBlank() || it == "~" }
                        ?: "."
                    files = ProjectFilesDialog(act, session, executor, path, { folderPicker.launch(null) }, chrome,
                        present = ::show, onClose = { finish() }, titleAccessory = stripView())
                        .also { it.show() }
                    renderStrip()
                }.onFailure {
                    phase("SSH connection failed: ${it.message.orEmpty()}")
                    status.text = getString(R.string.files_failed, it.message.orEmpty())
                    retry.visibility = View.VISIBLE
                }
            }
        }
    }

    override fun onDestroy() {
        manager?.close()
        executor.shutdownNow()
        super.onDestroy()
    }
}
