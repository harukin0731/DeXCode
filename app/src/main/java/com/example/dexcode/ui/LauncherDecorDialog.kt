package com.example.dexcode.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.example.dexcode.R
import com.example.dexcode.data.ConnectionImages
import com.example.dexcode.util.dp

/** Edits the launcher's top decoration with a live preview. */
class LauncherDecorDialog(
    private val activity: AppCompatActivity,
    private val surface: AppSurface,
    private val pickImage: (onVersion: (Long) -> Unit) -> Unit,
) {
    private fun dp(value: Int) = activity.dp(value)

    fun show(initial: LauncherDecor, onDone: (LauncherDecor) -> Unit) {
        var decor = initial
        var image = load(initial.imageVersion)
        val previewTitle = TextView(activity).apply {
            text = activity.getString(R.string.app_name); textSize = 22f; setTypeface(null, Typeface.BOLD)
            setPadding(dp(16), 0, dp(16), dp(14))
        }
        val preview = FrameLayout(activity).apply {
            addView(previewTitle, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        val modeRows = mutableListOf<Pair<LinearLayout, LauncherDecor.Mode>>()
        val colorButtons = mutableListOf<ImageButton>()
        val colorSection = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val imageSection = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val dimButton = surface.button("") {}
        val iconButtons = mutableListOf<Pair<TextView, LauncherDecor.StatusIcons>>()
        val collapse = SwitchCompat(activity).apply {
            text = activity.getString(R.string.launcher_collapse); textSize = 15f; setTextColor(surface.ink)
            isChecked = initial.collapse; minHeight = dp(52)
        }

        fun render() {
            preview.background = LauncherDecorDrawable(decor, image, surface.background, activity.resources.displayMetrics.density, dp(18).toFloat())
            previewTitle.setTextColor(if (decor.lightInk) Color.WHITE else surface.ink)
            modeRows.forEach { (row, mode) ->
                val on = mode == decor.mode
                row.background = RippleDrawable(ColorStateList.valueOf(0x227faaff), GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat(); setColor(if (on) surface.selected else Color.TRANSPARENT)
                }, null)
                row.isSelected = on
            }
            colorButtons.forEachIndexed { index, button ->
                button.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(LauncherDecor.colors[index])
                    if (index == decor.color) setStroke(dp(3), surface.ink)
                }
            }
            colorSection.visibility = if (decor.mode == LauncherDecor.Mode.PATTERN || decor.mode == LauncherDecor.Mode.SOLID) View.VISIBLE else View.GONE
            imageSection.visibility = if (decor.mode == LauncherDecor.Mode.IMAGE) View.VISIBLE else View.GONE
            dimButton.text = activity.getString(R.string.header_backdrop_dim, activity.getString(HeaderBackdrop.dimLabel(decor.dim)))
            iconButtons.forEach { (button, mode) ->
                val on = mode == decor.statusIcons
                button.setTextColor(if (on) surface.accent else surface.muted)
                button.background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat(); setColor(if (on) surface.card else Color.TRANSPARENT)
                }
            }
        }

        fun label(value: Int) = surface.label(activity.getString(value), 13f).apply {
            setTypeface(null, Typeface.BOLD); setPadding(0, dp(16), 0, dp(8))
        }

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(preview, LinearLayout.LayoutParams(-1, dp(132)))
            addView(surface.label(activity.getString(R.string.launcher_decor_preview_note), 12f, true).apply {
                setPadding(0, dp(6), 0, 0)
            })
            addView(label(R.string.launcher_decor_background))
            listOf(
                Triple(LauncherDecor.Mode.IMAGE, R.string.launcher_mode_image, R.string.launcher_mode_image_hint),
                Triple(LauncherDecor.Mode.PATTERN, R.string.launcher_mode_pattern, R.string.launcher_mode_pattern_hint),
                Triple(LauncherDecor.Mode.SOLID, R.string.launcher_mode_solid, R.string.launcher_mode_solid_hint),
                Triple(LauncherDecor.Mode.NONE, R.string.launcher_mode_none, R.string.launcher_mode_none_hint),
            ).forEach { (mode, title, hint) ->
                val row = LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56); setPadding(dp(10), 0, dp(10), 0)
                    isFocusable = true; contentDescription = activity.getString(title)
                    addView(View(activity).apply {
                        background = LauncherDecorDrawable(LauncherDecor(mode = mode, color = initial.color),
                            null, surface.background, activity.resources.displayMetrics.density)
                        clipToOutline = true
                        outlineProvider = object : android.view.ViewOutlineProvider() {
                            override fun getOutline(view: View, outline: android.graphics.Outline) =
                                outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                        }
                    }, LinearLayout.LayoutParams(dp(40), dp(40)))
                    addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0)
                        addView(surface.label(activity.getString(title), 15f))
                        addView(surface.label(activity.getString(hint), 12f, true))
                    })
                    setOnClickListener { decor = decor.copy(mode = mode); render() }
                }
                modeRows += row to mode
                addView(row, LinearLayout.LayoutParams(-1, -2))
            }
            colorSection.addView(label(R.string.icon_picker_color))
            colorSection.addView(LinearLayout(activity).apply {
                LauncherDecor.colors.indices.forEach { index ->
                    val button = ImageButton(activity).apply {
                        contentDescription = activity.getString(R.string.icon_picker_color) + " ${index + 1}"
                        setOnClickListener { decor = decor.copy(color = index); render() }
                    }
                    colorButtons += button
                    addView(button, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(10) })
                }
            })
            addView(colorSection)
            imageSection.addView(LinearLayout(activity).apply {
                setPadding(0, dp(12), 0, 0)
                addView(surface.button(activity.getString(R.string.header_backdrop_choose)) {
                    pickImage { version -> decor = decor.copy(imageVersion = version); image = load(version); render() }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(dimButton, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            })
            dimButton.setOnClickListener { decor = decor.copy(dim = (decor.dim + 1) % HeaderBackdrop.dimLevelCount); render() }
            addView(imageSection)
            addView(label(R.string.launcher_status_icons))
            addView(LinearLayout(activity).apply {
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(surface.line) }
                listOf(LauncherDecor.StatusIcons.AUTO to R.string.launcher_status_auto,
                    LauncherDecor.StatusIcons.LIGHT to R.string.launcher_status_light,
                    LauncherDecor.StatusIcons.DARK to R.string.launcher_status_dark).forEach { (mode, title) ->
                    val button = TextView(activity).apply {
                        text = activity.getString(title); gravity = Gravity.CENTER; textSize = 13f
                        setTypeface(null, Typeface.BOLD); minHeight = dp(38); isFocusable = true
                        setOnClickListener { decor = decor.copy(statusIcons = mode); render() }
                    }
                    iconButtons += button to mode
                    addView(button, LinearLayout.LayoutParams(0, -2, 1f))
                }
            })
            addView(surface.label(activity.getString(R.string.launcher_status_auto_hint), 12f, true).apply { setPadding(0, dp(6), 0, 0) })
            addView(collapse, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        render()
        AlertDialog.Builder(activity)
            .setCustomTitle(surface.dialogTitle(activity.getString(R.string.launcher_decor_title)))
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton(R.string.cancel) { _, _ -> prune(initial.imageVersion) }
            .setOnCancelListener { prune(initial.imageVersion) }
            .setPositiveButton(R.string.icon_picker_done) { _, _ ->
                val result = decor.copy(collapse = collapse.isChecked)
                prune(result.imageVersion)
                onDone(result)
            }
            .show().also { surface.style(it) }
    }

    private fun load(version: Long) =
        ConnectionImages.load(activity.applicationContext, LauncherDecor.IMAGE_OWNER, ConnectionImages.Slot.BACKDROP, version)

    private fun prune(keep: Long) =
        ConnectionImages.prune(activity.applicationContext, LauncherDecor.IMAGE_OWNER, 0L, keep)
}
