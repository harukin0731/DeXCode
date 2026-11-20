package com.example.dexcode.tabs

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import com.example.dexcode.data.ConnectionStore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Remembers which windows were open and which tabs each held, so the launcher can reopen the whole
 * set at once ("Recent sessions").
 *
 * A session starts when a window opens while no other window is open, and keeps every window seen
 * since then with its latest tabs. A window closed from the system (DeX's ×, or the process ending)
 * stays in the session; a window that emptied itself (its last tab closed, moved or detached) leaves
 * it. New-tab speed dials are not remembered.
 */
object SessionHistory {
    class Window(val task: Int, val tabs: List<TabSpec>, val selected: Int)
    class Session(val id: String, val updatedAt: Long, val windows: List<Window>) {
        val tabCount get() = windows.sumOf { it.tabs.size }
    }

    private const val PREFS = "session_history"
    private const val KEY = "sessions"
    private const val KEY_CURRENT = "current"
    private const val MAX = 6

    private var loaded = false
    private val sessions = mutableListOf<Session>()
    private var currentId: String? = null
    /** Windows opened by a restore join the session the first of them starts. */
    private var restoringUntil = 0L
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }

    /** Saved sessions, newest first, without the one whose windows are open now. */
    fun recent(context: Context): List<Session> {
        load(context)
        val live = TabHosts.all().isNotEmpty()
        return sessions.filter { !(live && it.id == currentId) }
    }

    /** A window was created; [restored] when it is a recreation (rotation, resize, process restart). */
    fun windowOpened(context: Context, restored: Boolean) {
        load(context)
        val others = TabHosts.all().size > 1
        if (!restored && !others && SystemClock.elapsedRealtime() > restoringUntil) begin(context)
    }

    /** Records the open windows' tabs; called whenever tabs change. */
    fun update(context: Context) {
        load(context)
        val live = TabHosts.all().filter { !it.isFinishing }
        if (live.isEmpty()) return
        if (currentId == null) begin(context)
        val current = sessions.firstOrNull { it.id == currentId }
        val windows = LinkedHashMap<Int, Window>()
        current?.windows?.forEach { windows[it.task] = it }
        live.forEach { host ->
            val tabs = host.tabs
            val kept = tabs.filter { it.spec.kind != TabKind.NEW_TAB }
            if (kept.isEmpty()) windows.remove(host.taskId)
            else windows[host.taskId] = Window(host.taskId, kept.map { it.spec },
                kept.indexOfFirst { it.tabId == host.selectedId }.coerceAtLeast(0))
        }
        store(context, windows.values.toList())
    }

    /** A window emptied itself (its tabs closed, moved or detached): it leaves the session. */
    fun windowEmptied(context: Context, task: Int) {
        load(context)
        val current = sessions.firstOrNull { it.id == currentId } ?: return
        store(context, current.windows.filter { it.task != task })
    }

    fun forget(context: Context, id: String) {
        load(context)
        sessions.removeAll { it.id == id }
        save(context)
    }

    /**
     * Opens every window of [session] with its tabs (connections deleted since are skipped) and
     * removes it from the list: the reopened windows become the current session. False when nothing
     * could be opened.
     */
    fun restore(context: Context, session: Session): Boolean {
        val store = ConnectionStore(context)
        val windows = session.windows.mapNotNull { window ->
            val tabs = window.tabs.filter { store.get(it.connectionId) != null }
            if (tabs.isEmpty()) null else tabs to window.tabs.getOrNull(window.selected)?.let(tabs::indexOf)?.coerceAtLeast(0)
        }
        if (windows.isEmpty()) return false
        forget(context, session.id)
        if (TabHosts.all().isEmpty()) begin(context)
        restoringUntil = SystemClock.elapsedRealtime() + 10_000L
        windows.forEach { (tabs, selected) ->
            context.startActivity(tabs.first().windowIntent(context).apply {
                if (tabs.size > 1) putParcelableArrayListExtra(WorkspaceHostActivity.EXTRA_RESTORE_TABS, ArrayList(tabs.drop(1).map { it.toBundle() }))
                putExtra(WorkspaceHostActivity.EXTRA_RESTORE_SELECTED, selected ?: 0)
            })
        }
        return true
    }

    private fun begin(context: Context) {
        currentId = UUID.randomUUID().toString()
        save(context)
    }

    private fun store(context: Context, windows: List<Window>) {
        val id = currentId ?: return
        sessions.removeAll { it.id == id }
        if (windows.isNotEmpty()) sessions.add(0, Session(id, System.currentTimeMillis(), windows))
        while (sessions.size > MAX) sessions.removeAt(sessions.lastIndex)
        save(context)
    }

    // ---------- storage ----------

    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        currentId = prefs.getString(KEY_CURRENT, null)
        runCatching {
            val array = JSONArray(prefs.getString(KEY, "[]"))
            for (index in 0 until array.length()) parseSession(array.getJSONObject(index))?.let(sessions::add)
        }
    }

    private fun save(context: Context) {
        val array = JSONArray()
        sessions.forEach { array.put(sessionJson(it)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, array.toString()).putString(KEY_CURRENT, currentId).apply()
        listeners.toList().forEach { it() }
    }

    private fun sessionJson(session: Session) = JSONObject().apply {
        put("id", session.id); put("updated", session.updatedAt)
        put("windows", JSONArray().apply {
            session.windows.forEach { window ->
                put(JSONObject().apply {
                    put("task", window.task); put("selected", window.selected)
                    put("tabs", JSONArray().apply { window.tabs.forEach { put(specJson(it)) } })
                })
            }
        })
    }

    private fun parseSession(json: JSONObject): Session? {
        val windows = json.optJSONArray("windows") ?: return null
        val parsed = (0 until windows.length()).mapNotNull { index ->
            val window = windows.getJSONObject(index)
            val tabs = window.optJSONArray("tabs") ?: return@mapNotNull null
            val specs = (0 until tabs.length()).mapNotNull { parseSpec(tabs.getJSONObject(it)) }
            if (specs.isEmpty()) null else Window(window.optInt("task"), specs, window.optInt("selected"))
        }
        return if (parsed.isEmpty()) null else Session(json.getString("id"), json.optLong("updated"), parsed)
    }

    /** Tab extras are plain values (paths, URLs, flags); other types are not kept. */
    internal fun specJson(spec: TabSpec) = JSONObject().apply {
        put("kind", spec.kind.name); put("connection", spec.connectionId)
        put("extras", JSONObject().apply {
            spec.extras.keySet().forEach { key ->
                @Suppress("DEPRECATION")
                when (val value = spec.extras.get(key)) {
                    is String -> put(key, JSONObject().put("s", value))
                    is Boolean -> put(key, JSONObject().put("b", value))
                    is Int -> put(key, JSONObject().put("i", value))
                    is Long -> put(key, JSONObject().put("l", value))
                }
            }
        })
    }

    internal fun parseSpec(json: JSONObject): TabSpec? {
        val kind = runCatching { TabKind.valueOf(json.getString("kind")) }.getOrNull() ?: return null
        val extras = Bundle()
        json.optJSONObject("extras")?.let { values ->
            values.keys().forEach { key ->
                val value = values.getJSONObject(key)
                when {
                    value.has("s") -> extras.putString(key, value.getString("s"))
                    value.has("b") -> extras.putBoolean(key, value.getBoolean("b"))
                    value.has("i") -> extras.putInt(key, value.getInt("i"))
                    value.has("l") -> extras.putLong(key, value.getLong("l"))
                }
            }
        }
        return TabSpec(kind, json.optString("connection"), extras)
    }
}
