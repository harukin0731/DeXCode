package com.example.dexcode.ui

import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.dexcode.R
import com.example.dexcode.util.dp

/** A grouped list of keyboard shortcuts, each key drawn as a keycap. */
object ShortcutHelp {
    class Group(val title: String, val rows: List<Pair<String, String>>)

    fun show(activity: AppCompatActivity, surface: AppSurface, title: String, groups: List<Group>) {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(24), 0, activity.dp(24), activity.dp(8))
        }
        groups.forEach { group ->
            body.addView(surface.label(group.title, 12f, secondary = true).apply {
                setTypeface(null, Typeface.BOLD); letterSpacing = .04f
                setPadding(0, activity.dp(14), 0, activity.dp(6))
            })
            group.rows.forEach { (keys, action) ->
                body.addView(LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = activity.dp(40)
                    addView(surface.label(action, 14f), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = activity.dp(12) })
                    addView(keycaps(activity, surface, keys))
                })
            }
        }
        AlertDialog.Builder(activity)
            .setCustomTitle(surface.dialogTitle(title))
            .setView(ScrollView(activity).apply { addView(body) })
            .setPositiveButton(android.R.string.ok, null)
            .show().also { surface.style(it) }
    }

    /** "Ctrl+Shift+C" becomes three caps; " / " separates alternatives. */
    private fun keycaps(activity: AppCompatActivity, surface: AppSurface, keys: String) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        keys.split(" / ").forEachIndexed { index, combo ->
            if (index > 0) addView(surface.label("/", 12f, secondary = true).apply { setPadding(activity.dp(6), 0, activity.dp(6), 0) })
            combo.split("+").forEachIndexed { part, key ->
                if (part > 0) addView(surface.label("+", 12f, secondary = true).apply { setPadding(activity.dp(3), 0, activity.dp(3), 0) })
                addView(TextView(activity).apply {
                    text = key.ifEmpty { "+" }; textSize = 12f; typeface = Typeface.MONOSPACE
                    setTextColor(surface.ink); gravity = Gravity.CENTER
                    minWidth = activity.dp(26); setPadding(activity.dp(7), activity.dp(3), activity.dp(7), activity.dp(3))
                    background = surface.shape(surface.raised, 6)
                })
            }
        }
    }

    /** The window-level shortcuts, shown from the editor header (VS Code lists its own in its palette). */
    fun workspace(activity: AppCompatActivity, surface: AppSurface) = show(activity, surface,
        activity.getString(R.string.shortcuts_title), listOf(
            Group(activity.getString(R.string.shortcuts_group_tabs), listOf(
                "Ctrl+Alt+← / Ctrl+Alt+→" to activity.getString(R.string.shortcut_tab_switch),
                "Ctrl+Alt+T" to activity.getString(R.string.tab_new),
                "Ctrl+Alt+W" to activity.getString(R.string.shortcut_tab_close),
                activity.getString(R.string.shortcut_key_middle_click) to activity.getString(R.string.shortcut_tab_close),
                activity.getString(R.string.shortcut_key_drag_tab) to activity.getString(R.string.shortcut_tab_drag),
            )),
        ))

    fun terminal(activity: AppCompatActivity, surface: AppSurface) = show(activity, surface,
        activity.getString(R.string.shortcuts_title), listOf(
            Group(activity.getString(R.string.shortcuts_group_edit), listOf(
                "Ctrl+Shift+C" to activity.getString(R.string.shortcut_copy),
                "Ctrl+Shift+V" to activity.getString(R.string.shortcut_paste),
                activity.getString(R.string.shortcut_key_double_click) to activity.getString(R.string.shortcut_select_word),
                activity.getString(R.string.shortcut_key_right_click) to activity.getString(R.string.shortcut_select_word_right),
            )),
            Group(activity.getString(R.string.shortcuts_group_view), listOf(
                "Ctrl+=" to activity.getString(R.string.shortcut_zoom_in),
                "Ctrl+-" to activity.getString(R.string.shortcut_zoom_out),
                "Ctrl+0" to activity.getString(R.string.shortcut_zoom_reset),
            )),
            Group(activity.getString(R.string.shortcuts_group_session), listOf(
                "Enter" to activity.getString(R.string.shortcut_reconnect),
                "Ctrl+D" to activity.getString(R.string.shortcut_exit),
                "Ctrl+C" to activity.getString(R.string.shortcut_interrupt),
            )),
            Group(activity.getString(R.string.shortcuts_group_tabs), listOf(
                "Ctrl+Alt+← / Ctrl+Alt+→" to activity.getString(R.string.shortcut_tab_switch),
                "Ctrl+Alt+T" to activity.getString(R.string.tab_new),
                "Ctrl+Alt+W" to activity.getString(R.string.shortcut_tab_close),
                activity.getString(R.string.shortcut_key_middle_click) to activity.getString(R.string.shortcut_tab_close),
                activity.getString(R.string.shortcut_key_drag_tab) to activity.getString(R.string.shortcut_tab_drag),
            )),
            Group(activity.getString(R.string.shortcuts_group_help), listOf(
                "Ctrl+/" to activity.getString(R.string.shortcut_help),
            )),
            Group(activity.getString(R.string.shortcuts_group_touch), listOf(
                "Ctrl / Alt" to activity.getString(R.string.shortcut_sticky_modifier),
            )),
        ))
}
