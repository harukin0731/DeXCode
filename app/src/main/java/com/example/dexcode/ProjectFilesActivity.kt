package com.example.dexcode

import android.app.Activity
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import com.example.dexcode.data.Connection
import com.example.dexcode.data.ConnectionStore
import com.example.dexcode.data.Kind
import com.example.dexcode.ssh.SshSessionManager
import com.example.dexcode.tabs.TabKind
import com.example.dexcode.tabs.TabSpec
import com.example.dexcode.tabs.WorkspaceHostActivity
import com.example.dexcode.tabs.WorkspaceTab
import com.example.dexcode.ui.AppSurface
import com.example.dexcode.ui.ConnectionChrome
import com.example.dexcode.ui.ProjectFilesDialog
import com.example.dexcode.ui.TabHeader
import com.example.dexcode.ui.HeaderIcon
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

/** The SFTP file manager as a tab, in the standard tab layout (docs/tab-layout.md). */
class FilesTab : WorkspaceTab() {
    private val executor = Executors.newSingleThreadExecutor()
    private var manager: SshSessionManager? = null
    private var files: ProjectFilesDialog? = null
    private lateinit var connection: Connection
    private lateinit var colors: AppSurface
    private lateinit var chrome: ConnectionChrome
    private lateinit var header: TabHeader
    private lateinit var body: FrameLayout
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
        if (!::connection.isInitialized) return FrameLayout(requireContext())
        colors = AppSurface(act, act.getSharedPreferences("desktop_header", 0).getBoolean("dark", true))
        chrome = ConnectionChrome(act, connection, colors)
        header = TabHeader(this, colors, chrome.hasImage, getString(R.string.tab_files))
        header.setTitle(connection.name, "${connection.sshUsername}@${connection.sshHost}", chrome.icon(28))
        header.action(HeaderIcon.RELOAD, getString(R.string.files_refresh), compact = true) { files?.refresh() ?: connect() }
        body = FrameLayout(act)
        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(header.view, LinearLayout.LayoutParams(-1, act.dp(48)))
            addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        chrome.install(root, header.view)
        connect()
        return root
    }

    override fun onTabShown() {
        if (!::chrome.isInitialized) return
        act.title = label
        chrome.setTaskDescription(label)
        chrome.applyWindow()
        header.render()
    }

    override fun onStart() {
        super.onStart()
        if (::header.isInitialized) header.start()
    }

    override fun onStop() {
        if (::header.isInitialized) header.stop()
        super.onStop()
    }

    private fun show(view: View) {
        body.removeAllViews()
        body.addView(view, FrameLayout.LayoutParams(-1, -1))
    }

    private fun connect() {
        manager?.close()
        files = null
        val status = colors.label(getString(R.string.files_working))
        val retry = colors.retryButton(getString(R.string.retry)) { connect() }.apply { visibility = View.GONE }
        show(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(20), act.dp(16), act.dp(20), act.dp(16))
            addView(status)
            addView(retry, LinearLayout.LayoutParams(-2, -2).apply { topMargin = act.dp(16) })
        })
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
                        present = ::show, onClose = { finish() })
                        .also { it.show() }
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
