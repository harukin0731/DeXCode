package com.example.dexcode.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.dexcode.R
import com.example.dexcode.util.dp

/**
 * The status chip's panel: connection identity and state, its forwards with open/copy, and the
 * recovery actions. On narrow windows it also lists the open workspaces (it replaces the tabs).
 */
class StatusPanel(private val activity: AppCompatActivity, dark: Boolean) {
    data class Identity(val title: String, val subtitle: String, val icon: Drawable,
        val state: HeaderStatus.State, val stateColor: Int, val details: List<Pair<String, String>>)
    data class Workspace(val title: String, val subtitle: String, val icon: Drawable, val dotColor: Int,
        val selected: Boolean, val open: () -> Unit)
    data class Forward(val port: String, val detail: String, val protected: Boolean,
        val open: (() -> Unit)?, val copy: (() -> Unit)?)
    data class Tile(val label: String, val icon: HeaderIcon, val run: () -> Unit)

    private val colors = AppSurface(activity, dark)
    private fun dp(value: Int) = activity.dp(value)

    private fun shape(color: Int, radius: Int = 12, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), stroke)
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(activity).apply {
        text = value; textSize = size; setTextColor(color); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    private fun heading(value: String) = text(value, 11f, colors.muted, bold = true).apply {
        letterSpacing = .06f; setPadding(dp(4), dp(14), 0, dp(6))
        androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun smallButton(label: String, run: () -> Unit) = text(label, 12f, colors.ink, bold = true).apply {
        gravity = Gravity.CENTER; minWidth = dp(56); minHeight = dp(36); setPadding(dp(10), 0, dp(10), 0)
        background = RippleDrawable(ColorStateList.valueOf(0x227faaff), shape(Color.TRANSPARENT, 18, colors.line), null)
        isFocusable = true; setOnClickListener { run() }
    }

    fun show(anchor: View, availableWidth: Int, availableHeight: Int, identity: Identity,
             workspaces: List<Workspace>, forwards: List<Forward>, tiles: List<Tile>, newWindow: (() -> Unit)?,
             onDismiss: () -> Unit = {}) {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val popup = PopupWindow(content, minOf(dp(380), (availableWidth - dp(16)).coerceAtLeast(dp(220))), -2, true).apply {
            elevation = dp(16).toFloat(); isOutsideTouchable = true
            setBackgroundDrawable(shape(colors.chrome, 16, colors.line))
        }
        fun run(action: () -> Unit) { popup.dismiss(); action() }

        if (workspaces.isNotEmpty()) {
            content.addView(heading(activity.getString(R.string.header_open_workspaces)))
            workspaces.forEach { workspace ->
                content.addView(LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(48); setPadding(dp(8), 0, dp(10), 0)
                    background = RippleDrawable(ColorStateList.valueOf(0x227faaff),
                        shape(if (workspace.selected) colors.raised else Color.TRANSPARENT, 12,
                            if (workspace.selected) colors.line else Color.TRANSPARENT), null)
                    isFocusable = true; contentDescription = workspace.title + ", " + workspace.subtitle
                    setOnClickListener { run(workspace.open) }
                    addView(ImageView(activity).apply { setImageDrawable(workspace.icon) }, LinearLayout.LayoutParams(dp(28), dp(28)))
                    addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0)
                        addView(text(workspace.title, 14f, colors.ink, bold = true))
                        addView(text(workspace.subtitle, 11f, colors.muted))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(View(activity).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(workspace.dotColor) } },
                        LinearLayout.LayoutParams(dp(8), dp(8)))
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
            }
            newWindow?.let { open ->
                content.addView(text(activity.getString(R.string.header_new_window_or_connection), 13f, colors.accent, bold = true).apply {
                    minHeight = dp(44); gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(10), 0)
                    background = RippleDrawable(ColorStateList.valueOf(0x227faaff), shape(Color.TRANSPARENT), null)
                    isFocusable = true; setOnClickListener { run(open) }
                })
            }
        }

        // Identity and state.
        content.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, if (workspaces.isEmpty()) 0 else dp(10), 0, 0)
            addView(ImageView(activity).apply { setImageDrawable(identity.icon) }, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0)
                addView(text(identity.title, 15f, colors.ink, bold = true))
                addView(text(identity.subtitle, 12f, colors.muted).apply { ellipsize = TextUtils.TruncateAt.MIDDLE })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(text(activity.getString(identity.state.label), 11f, identity.stateColor, bold = true).apply {
                setPadding(dp(9), dp(3), dp(9), dp(3))
                background = shape(Color.argb(36, Color.red(identity.stateColor), Color.green(identity.stateColor), Color.blue(identity.stateColor)), 10)
            })
        })
        if (identity.details.isNotEmpty()) {
            content.addView(GridLayout(activity).apply {
                columnCount = 2
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = shape(colors.background, 12)
                identity.details.forEach { (label, value) ->
                    addView(text(label, 12f, colors.muted).apply { setPadding(0, dp(3), dp(16), dp(3)) })
                    addView(text(value, 12f, colors.ink).apply {
                        setPadding(0, dp(3), 0, dp(3)); ellipsize = TextUtils.TruncateAt.MIDDLE
                        maxWidth = dp(220)
                    })
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }

        // Forwards.
        content.addView(heading(activity.getString(R.string.header_ports)))
        if (forwards.isEmpty()) content.addView(text(activity.getString(R.string.no_active_forwards), 12f, colors.muted).apply {
            setPadding(dp(4), 0, 0, dp(4))
        })
        forwards.forEach { forward ->
            content.addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(44); setPadding(dp(10), dp(4), dp(6), dp(4))
                background = shape(colors.background, 10)
                addView(LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(forward.port, 13f, colors.ink, bold = true).apply { typeface = Typeface.MONOSPACE })
                    addView(text(forward.detail, 11f, colors.muted).apply { ellipsize = TextUtils.TruncateAt.MIDDLE })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (forward.protected) addView(text(activity.getString(R.string.header_forward_protected), 11f, colors.muted).apply {
                    setPadding(dp(8), 0, dp(6), 0)
                })
                forward.open?.let { open -> addView(smallButton(activity.getString(R.string.home_open_preview)) { run(open) }) }
                forward.copy?.let { copy -> addView(smallButton(activity.getString(R.string.copy_address)) { run(copy) },
                    LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) }) }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }

        // Recovery and tools.
        if (tiles.isNotEmpty()) {
            val columns = minOf(4, tiles.size)
            content.addView(GridLayout(activity).apply {
                columnCount = columns
                tiles.forEach { tile ->
                    addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                        minimumHeight = dp(60); setPadding(dp(4), dp(8), dp(4), dp(8))
                        background = RippleDrawable(ColorStateList.valueOf(0x227faaff), shape(colors.raised, 12), null)
                        isFocusable = true; contentDescription = tile.label
                        setOnClickListener { run(tile.run) }
                        addView(ImageView(activity).apply { setImageDrawable(HeaderIconDrawable(tile.icon, colors.ink, dp(18))) },
                            LinearLayout.LayoutParams(dp(20), dp(20)))
                        addView(text(tile.label, 11f, colors.ink).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) })
                    }, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                        width = 0; setMargins(dp(3), dp(3), dp(3), dp(3))
                    })
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }

        val scroll = ScrollView(activity).apply { addView(content) }
        popup.contentView = scroll
        val widthSpec = View.MeasureSpec.makeMeasureSpec(popup.width, View.MeasureSpec.EXACTLY)
        scroll.measure(widthSpec, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        popup.height = minOf(scroll.measuredHeight, (availableHeight - dp(16)).coerceAtLeast(dp(200)))
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) popup.dismiss()
        }
        activity.lifecycle.addObserver(observer)
        popup.setOnDismissListener { activity.lifecycle.removeObserver(observer); onDismiss() }
        popup.showAsDropDown(anchor, 0, dp(6), Gravity.END)
    }
}
