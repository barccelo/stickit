package com.barccelo.stickit

import android.content.Context
import android.provider.Settings
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.ImageDecoder
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Edits a sticker in the same overlay system as the suggestions.
 * Does not start a background Activity (unreliable on One UI) or change IME.
 * No automatic dismissal from outside taps; only Save, Cancel, or Home/Back.
 */
internal class StickerOverlayEditor(
    private val context: Context,
    private val windowType: Int,
    private val store: StickerStore
) {
    companion object {
        // Strong process-level reference survives AccessibilityService
        // interruptions and recreations. It is cleared only on an explicit
        // Save, Cancel or Back from the editor itself.
        private var active: StickerOverlayEditor? = null

        fun showPersistent(caller: Context, sticker: Sticker) {
            active?.close()
            val app = caller.applicationContext
            val appOverlayAllowed = Settings.canDrawOverlays(app)
            val type = if (appOverlayAllowed)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            val owner = if (appOverlayAllowed) app else caller
            val editor = StickerOverlayEditor(owner, type, StickerStore(app))
            active = editor
            try {
                editor.show(sticker)
            } catch (failure: Exception) {
                editor.close()
                throw failure
            }
        }
    }

    private val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int): Int = (value * density).roundToInt()
    private val dark get() = AppearanceSettings.isDark(context)
    private val panelColor get() = if (dark) Color.rgb(39, 37, 44) else Color.WHITE
    private val fieldColor get() = if (dark) Color.rgb(53, 51, 62) else Color.rgb(249, 249, 252)
    private val ink get() = if (dark) Color.rgb(245, 242, 250) else Color.rgb(25, 29, 43)
    private val hintColor get() = if (dark) Color.rgb(185, 181, 199) else Color.rgb(110, 117, 132)
    private val borderColor get() = if (dark) Color.rgb(110, 105, 128) else Color.rgb(201, 203, 215)
    private val accent get() = if (dark) Color.rgb(174, 187, 255) else Color.rgb(72, 85, 178)

    private fun shape(color: Int, radius: Int, border: Int? = null) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (border != null) setStroke(dp(1), border)
        }

    private fun label(content: String, size: Float, color: Int = ink) =
        TextView(context).apply {
            text = content
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
        }

    private fun field(content: String, placeholder: String) =
        EditText(context).apply {
            setText(content)
            hint = placeholder
            setTextColor(ink)
            setHintTextColor(hintColor)
            textSize = 15f
            setSingleLine(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = shape(fieldColor, 10, borderColor)
        }

    fun show(sticker: Sticker) {
        // showPersistent() already closes any prior editor. Calling close()
        // here would clear the strong owner reference before the new overlay
        // is attached, making its lifetime dependent on accessibility.
        val panel = object : LinearLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK &&
                    event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    close()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) return true
                return super.dispatchTouchEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = shape(panelColor, 22, borderColor)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            isFocusableInTouchMode = true
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val thumbnail = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = shape(fieldColor, 10)
            try {
                val drawable = ImageDecoder.decodeDrawable(
                    ImageDecoder.createSource(store.stickerFile(sticker)))
                setImageDrawable(drawable)
                (drawable as? AnimatedImageDrawable)?.start()
            } catch (_: Exception) { }
        }
        header.addView(thumbnail, LinearLayout.LayoutParams(dp(50), dp(50)).apply {
            rightMargin = dp(12)
        })
        header.addView(label("Editar sticker", 20f).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(50), 1f))
        panel.addView(header, LinearLayout.LayoutParams(-1, dp(57)))

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        val fields = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(5), 0, 0)
        }
        scroll.addView(fields, android.widget.FrameLayout.LayoutParams(-1, -2))
        panel.addView(scroll, LinearLayout.LayoutParams(-1, -2))

        fun append(title: String, input: View) {
            fields.addView(label(title, 12f, hintColor),
                LinearLayout.LayoutParams(-1, dp(23)))
            fields.addView(input, LinearLayout.LayoutParams(-1, dp(48)).apply {
                bottomMargin = dp(9)
            })
        }
        val name = field(sticker.name, "Nombre")
        append("Nombre", name)
        val tags = field(sticker.tags, "Ej.: reacción, 😂, .i.")
        append("Etiquetas (separadas por comas)", tags)
        val pack = AutoCompleteTextView(context).apply {
            setText(sticker.pack, false)
            hint = "Paquete"
            setTextColor(ink)
            setHintTextColor(hintColor)
            textSize = 15f
            setSingleLine(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = shape(fieldColor, 10, borderColor)
            threshold = 0
            setAdapter(ArrayAdapter(context,
                android.R.layout.simple_dropdown_item_1line, store.packNames()))
            setOnClickListener { showDropDown() }
        }
        append("Paquete", pack)
        val favorite = CheckBox(context).apply {
            text = "Favorito"
            isChecked = sticker.favorite
            textSize = 14f
            setTextColor(ink)
            buttonTintList = ColorStateList.valueOf(accent)
        }
        fields.addView(favorite, LinearLayout.LayoutParams(-1, dp(43)))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        actions.addView(label("Cancelar", 14f, accent).apply {
            gravity = Gravity.CENTER
            setOnClickListener { close() }
            contentDescription = "Cancelar edición"
        }, LinearLayout.LayoutParams(dp(94), dp(45)))
        actions.addView(Button(context).apply {
            text = "Guardar"
            textSize = 14f
            isAllCaps = false
            backgroundTintList = ColorStateList.valueOf(accent)
            setTextColor(if (dark) Color.rgb(19, 26, 59) else Color.WHITE)
            setOnClickListener {
                try {
                    store.update(sticker, name.text.toString(), tags.text.toString(),
                        pack.text.toString())
                    if (favorite.isChecked != sticker.favorite) {
                        store.setFavorite(sticker.id, favorite.isChecked)
                    }
                    close()
                    Toast.makeText(context, "Sticker actualizado",
                        Toast.LENGTH_SHORT).show()
                } catch (failure: Exception) {
                    Toast.makeText(context,
                        "No se pudo guardar: ${failure.message}",
                        Toast.LENGTH_LONG).show()
                }
            }
        }, LinearLayout.LayoutParams(dp(115), dp(45)))
        panel.addView(actions, LinearLayout.LayoutParams(-1, dp(54)))

        val width = min(context.resources.displayMetrics.widthPixels - dp(24), dp(460))
        val params = WindowManager.LayoutParams(
            width, WindowManager.LayoutParams.WRAP_CONTENT, windowType,
            // No outside-touch callbacks: WhatsApp and Accessibility may
            // change focus while this editor is open, but it must persist.
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(60)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
        windows.addView(panel, params)
        rootView = panel
        panel.requestFocus()
    }

    fun close() {
        val view = rootView
        rootView = null
        if (view != null) {
            try { windows.removeView(view) } catch (_: Exception) { }
        }
        if (active === this) active = null
        try { store.close() } catch (_: Exception) { }
    }
}
