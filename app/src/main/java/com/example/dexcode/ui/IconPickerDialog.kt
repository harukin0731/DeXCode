package com.example.dexcode.ui

import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.dexcode.R
import com.example.dexcode.data.ConnectionImages
import com.example.dexcode.data.Kind
import com.example.dexcode.util.dp

/** Picks a connection icon: a glyph, 1–2 letters or an image, on one of the palette colors. */
class IconPickerDialog(
    private val activity: AppCompatActivity,
    private val surface: AppSurface,
    private val connectionId: String,
    private val kind: Kind,
    /** Launches the image picker and reports the imported icon version on the main thread. */
    private val pickImage: (onVersion: (Long) -> Unit) -> Unit,
) {
    data class Choice(val glyph: String, val text: String, val color: Int, val imageVersion: Long)

    fun show(initial: Choice, onDone: (Choice) -> Unit) {
        var choice = initial
        var image: Bitmap? = loadIcon(initial.imageVersion)
        val preview = ImageView(activity)
        val glyphButtons = mutableListOf<Pair<ImageButton, String>>()
        val colorButtons = mutableListOf<ImageButton>()
        lateinit var textInput: EditText

        fun resolved(target: Choice = choice) = ConnectionAppearance.resolve(
            connectionId, kind, target.glyph, target.text, target.color, target.imageVersion != 0L)

        fun selectedShape(selected: Boolean, oval: Boolean = false) = GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) cornerRadius = activity.dp(12).toFloat()
            setColor(android.graphics.Color.TRANSPARENT)
            setStroke(activity.dp(if (selected) 2 else 1), if (selected) surface.accent else surface.line)
        }

        fun render() {
            val current = resolved()
            preview.setImageDrawable(ConnectionIconDrawable(current, image, activity.dp(72)))
            glyphButtons.forEach { (button, id) ->
                val tile = resolved(choice.copy(glyph = id, text = "", imageVersion = 0L))
                button.setImageDrawable(ConnectionIconDrawable(tile, null, activity.dp(36)))
                button.background = selectedShape(current.style == ConnectionAppearance.Style.GLYPH && current.glyph.id == id)
            }
            colorButtons.forEachIndexed { index, button ->
                button.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(ConnectionAppearance.palette[index].first)
                    if (index == current.color) setStroke(activity.dp(3), surface.ink)
                }
            }
        }

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dp(22), activity.dp(8), activity.dp(22), activity.dp(8))
        }
        content.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(preview, LinearLayout.LayoutParams(activity.dp(72), activity.dp(72)))
            addView(surface.label(activity.getString(R.string.icon_picker_hint), 13f, true).apply {
                setPadding(activity.dp(16), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })

        fun heading(label: Int) = content.addView(surface.label(activity.getString(label), 13f).apply {
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, activity.dp(18), 0, activity.dp(8))
        })

        heading(R.string.icon_picker_glyph)
        content.addView(GridLayout(activity).apply {
            columnCount = 6
            ConnectionAppearance.glyphs.forEach { glyph ->
                val button = ImageButton(activity).apply {
                    contentDescription = glyph.id
                    scaleType = ImageView.ScaleType.CENTER
                    setOnClickListener {
                        choice = choice.copy(glyph = glyph.id, text = "", imageVersion = 0L)
                        image = null
                        textInput.setText("")
                        render()
                    }
                }
                glyphButtons += button to glyph.id
                addView(button, GridLayout.LayoutParams().apply {
                    width = activity.dp(48); height = activity.dp(48)
                    setMargins(activity.dp(2), activity.dp(2), activity.dp(2), activity.dp(2))
                })
            }
        })

        heading(R.string.icon_picker_text)
        textInput = EditText(activity).apply {
            setTextColor(surface.ink); setHintTextColor(surface.muted)
            setSingleLine(true)
            hint = activity.getString(R.string.icon_picker_text_hint)
            filters = arrayOf(InputFilter.LengthFilter(4))
            setText(initial.text)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val text = ConnectionAppearance.normalizeText(s?.toString().orEmpty())
                    if (text == choice.text) return
                    choice = choice.copy(text = text, imageVersion = if (text.isEmpty()) choice.imageVersion else 0L)
                    if (text.isNotEmpty()) image = null
                    render()
                }
            })
        }
        content.addView(textInput, LinearLayout.LayoutParams(-1, -2))

        heading(R.string.icon_picker_color)
        content.addView(LinearLayout(activity).apply {
            ConnectionAppearance.palette.indices.forEach { index ->
                val button = ImageButton(activity).apply {
                    contentDescription = activity.getString(R.string.icon_picker_color) + " ${index + 1}"
                    setOnClickListener { choice = choice.copy(color = index); render() }
                }
                colorButtons += button
                addView(button, LinearLayout.LayoutParams(activity.dp(34), activity.dp(34)).apply { marginEnd = activity.dp(8) })
            }
        })

        heading(R.string.icon_picker_image)
        content.addView(LinearLayout(activity).apply {
            addView(surface.button(activity.getString(R.string.icon_picker_choose_image)) {
                pickImage { version ->
                    choice = choice.copy(imageVersion = version)
                    image = loadIcon(version)
                    render()
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(surface.button(activity.getString(R.string.icon_picker_remove_image)) {
                choice = choice.copy(imageVersion = 0L)
                image = null
                render()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = activity.dp(8) })
        })

        render()
        AlertDialog.Builder(activity)
            .setCustomTitle(surface.dialogTitle(activity.getString(R.string.icon_picker_title)))
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton(R.string.cancel, null)
            .setNeutralButton(R.string.icon_picker_reset) { _, _ -> onDone(Choice("", "", -1, 0L)) }
            .setPositiveButton(R.string.icon_picker_done) { _, _ -> onDone(choice) }
            .show().also { surface.style(it) }
    }

    private fun loadIcon(version: Long) =
        ConnectionImages.load(activity.applicationContext, connectionId, ConnectionImages.Slot.ICON, version)
}
