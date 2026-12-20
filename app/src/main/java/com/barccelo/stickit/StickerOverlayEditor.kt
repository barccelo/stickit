package com.barccelo.stickit

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.ImageDecoder
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Compact full-featured sticker editor shown over WhatsApp.
 *
 * It starts NOT_FOCUSABLE below the IME to preserve the existing Gboard
 * selection. Only an explicit tap on a text field requests editor focus.
 * The session survives suggestion-picker teardown. Outside taps and
 * Home/Recents dismiss it without touching sticker metadata.
 */
internal class StickerOverlayEditor(
    private val context: Context,
    private val windowType: Int,
    private val store: StickerStore
) {
    companion object {
        private var active: StickerOverlayEditor? = null

        fun isVisible(): Boolean = active?.rootView != null

        fun dismissExternal() { active?.close() }

        fun showPersistent(caller: Context, sticker: Sticker) {
            active?.close()
            val app = caller.applicationContext
            val allowed = Settings.canDrawOverlays(app)
            val editor = StickerOverlayEditor(
                if (allowed) app else caller,
                if (allowed) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                StickerStore(app)
            )
            active = editor
            try {
                editor.show(sticker)
                StickerShortcutService.active()?.watchEditorNavigation()
            } catch (failure: Exception) {
                editor.close()
                throw failure
            }
        }
    }

    private val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private var rootView: View? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var focusableForEditing = false
    private val tagWorker = Executors.newSingleThreadExecutor { job ->
        Thread(job, "Stickit-TagSuggestions").apply { isDaemon = true }
    }
    private var pendingTagRefresh: Runnable? = null
    private var tagQuerySerial = 0

    private val dark get() = AppearanceSettings.isDark(context)
    private val bg get() = if (dark) Color.rgb(40, 38, 45) else Color.WHITE
    private val ink get() = if (dark) Color.rgb(246, 243, 250) else Color.rgb(24, 28, 39)
    private val muted get() = if (dark) Color.rgb(181, 178, 195) else Color.rgb(104, 108, 123)
    private val fieldBg get() = if (dark) Color.rgb(53, 51, 63) else Color.rgb(247, 248, 252)
    private val stroke get() = if (dark) Color.rgb(107, 105, 124) else Color.rgb(193, 195, 209)
    private val accent get() = if (dark) Color.rgb(172, 188, 255) else Color.rgb(72, 85, 178)

    private fun surface(color: Int, radius: Int, outline: Int? = null) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (outline != null) setStroke(dp(1), outline)
        }

    private fun label(content: String, size: Float = 13f, color: Int = ink) =
        TextView(context).apply {
            text = content
            textSize = size
            setTextColor(color)
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun textField(value: String, placeholder: String): EditText =
        EditText(context).apply {
            setText(value)
            hint = placeholder
            textSize = 14f
            setTextColor(ink)
            setHintTextColor(muted)
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(dp(11), dp(7), dp(11), dp(7))
            background = surface(fieldBg, 10, stroke)
        }

    private fun iconButton(icon: Int, description: String): ImageButton =
        ImageButton(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(accent)
            contentDescription = description
            background = surface(fieldBg, 11, stroke)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

    private fun enableField(field: EditText) {
        val view = rootView ?: return
        val params = windowParams ?: return
        if (!focusableForEditing) {
            focusableForEditing = true
            params.flags = params.flags and
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() and
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM.inv()
            try { windows.updateViewLayout(view, params) } catch (_: Exception) { }
        }
        view.post {
            field.requestFocus()
            field.setSelection(field.text.length)
            val keyboard = context.getSystemService(Context.INPUT_METHOD_SERVICE)
                as InputMethodManager
            keyboard.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun retainKeyboardOnTap(field: EditText) {
        field.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                !focusableForEditing) enableField(field)
            false
        }
    }

    fun show(sticker: Sticker) {
        val gif = store.stickerFile(sticker)
        val panel = object : LinearLayout(context) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    close()
                    return true
                }
                return super.dispatchTouchEvent(event)
            }

            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK &&
                    event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                    close()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = surface(bg, 20, stroke)
            setPadding(dp(13), dp(10), dp(13), dp(10))
        }

        // Compact header, full available width instead of a tall photo header.
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val picture = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = surface(fieldBg, 9)
            try {
                val picture = ImageDecoder.decodeDrawable(ImageDecoder.createSource(gif))
                setImageDrawable(picture)
                (picture as? AnimatedImageDrawable)?.start()
            } catch (_: Exception) { }
        }
        header.addView(picture, LinearLayout.LayoutParams(dp(38), dp(38)).apply {
            rightMargin = dp(10)
        })
        header.addView(label("Editar sticker", 18f).apply {
            setTypeface(typeface, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        header.addView(label("×", 28f, muted).apply {
            gravity = Gravity.CENTER
            contentDescription = "Cerrar"
            setOnClickListener { close() }
        }, LinearLayout.LayoutParams(dp(38), dp(40)))
        panel.addView(header, LinearLayout.LayoutParams(-1, dp(44)))

        val body = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = false
        }
        val fields = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        body.addView(fields, android.widget.FrameLayout.LayoutParams(-1, -2))
        panel.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        fun title(value: String) {
            fields.addView(label(value, 12f, muted),
                LinearLayout.LayoutParams(-1, dp(18)))
        }
        fun gap(height: Int) {
            fields.addView(View(context), LinearLayout.LayoutParams(1, dp(height)))
        }
        val name = textField(sticker.name, "Nombre del sticker")
        retainKeyboardOnTap(name)
        title("Nombre")
        fields.addView(name, LinearLayout.LayoutParams(-1, dp(41)))
        gap(6)

        val tags = sticker.tagList().distinctBy { it.lowercase(Locale.ROOT) }
            .toMutableList()
        val existingLibrary = store.all().filter { it.id != sticker.id }
        var suggestionIndex: StickerTagSuggestions.Index? = null
        var refreshRelatedTags: (() -> Unit)? = null
        title("Etiquetas")
        val chipScroller = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val chipRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        chipScroller.addView(chipRow)
        fields.addView(chipScroller, LinearLayout.LayoutParams(-1, dp(33)))
        fun redrawTags() {
            chipRow.removeAllViews()
            for (tag in tags.toList()) {
                val chip = label(tag + "  ×", 12f).apply {
                    setPadding(dp(11), dp(3), dp(11), dp(3))
                    background = surface(fieldBg, 18, stroke)
                    contentDescription = "Eliminar etiqueta " + tag
                    setOnClickListener {
                        tags.remove(tag)
                        redrawTags()
                    }
                }
                chipRow.addView(chip, LinearLayout.LayoutParams(-2, dp(29)).apply {
                    rightMargin = dp(5)
                })
            }
            chipScroller.visibility = if (tags.isEmpty()) View.GONE else View.VISIBLE
            refreshRelatedTags?.invoke()
        }
        // redrawTags is bound to the row for quick chip removal.
        redrawTags()

        val tagInput = textField("", "Añadir etiquetas")
        retainKeyboardOnTap(tagInput)
        fun commitTags() {
            val incoming = tagInput.text.toString().split(",")
                .map { it.trim() }.filter { it.isNotBlank() && it.length <= 32 }
            for (item in incoming) {
                if (tags.none { it.equals(item, ignoreCase = true) }) tags.add(item)
            }
            tagInput.setText("")
            redrawTags()
        }
        tagInput.setOnEditorActionListener { _, _, _ ->
            commitTags()
            true
        }
        val tagControls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tagControls.addView(tagInput, LinearLayout.LayoutParams(0, dp(42), 1f))
        val emoji = label("☺", 23f, accent).apply {
            gravity = Gravity.CENTER
            background = surface(fieldBg, 11)
            contentDescription = "Elegir emoji"
        }
        tagControls.addView(emoji, LinearLayout.LayoutParams(dp(39), dp(40)).apply {
            leftMargin = dp(5)
        })
        val addTag = label("+", 25f, accent).apply {
            gravity = Gravity.CENTER
            background = surface(fieldBg, 11)
            contentDescription = "Añadir etiqueta"
            setOnClickListener { commitTags() }
        }
        tagControls.addView(addTag, LinearLayout.LayoutParams(dp(39), dp(40)).apply {
            leftMargin = dp(5)
        })
        fields.addView(tagControls, LinearLayout.LayoutParams(-1, dp(44)))

        // The existing sticker library is the association source. Suggestions
        // are an optional horizontal row, not an intrusive new screen.
        val relatedScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val relatedRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        relatedScroll.addView(relatedRow)
        fields.addView(relatedScroll, LinearLayout.LayoutParams(-1, dp(39)))
        fun addSuggestedTag(tag: String, clearPartial: Boolean) {
            if (tags.none { it.equals(tag, ignoreCase = true) }) tags.add(tag)
            if (clearPartial) {
                val fragment = tagInput.text.toString().trim()
                if (fragment.length >= 2 &&
                    tag.startsWith(fragment, ignoreCase = true)) {
                    tagInput.setText("")
                }
            }
            redrawTags()
        }
        fun renderRelatedTags(found: List<SuggestedStickerTag>, related: Boolean) {
            relatedRow.removeAllViews()
            if (found.isEmpty()) {
                relatedScroll.visibility = View.GONE
            } else {
                relatedScroll.visibility = View.VISIBLE
                relatedRow.addView(label(
                    if (related) "Relacionadas" else "Frecuentes", 11f, muted
                ), LinearLayout.LayoutParams(-2, dp(34)).apply {
                    rightMargin = dp(7)
                })
                if (related) {
                    relatedRow.addView(label("Añadir todas (" + found.size + ")",
                        12f, accent).apply {
                        setPadding(dp(7), 0, dp(7), 0)
                        background = surface(fieldBg, 16, stroke)
                        setOnClickListener {
                            val typed = tagInput.text.toString().split(",")
                                .map { it.trim() }.filter { it.isNotBlank() }
                            val complete = typed.filter { fragment ->
                                fragment.length < 2 || found.none { item ->
                                    item.label.startsWith(fragment, ignoreCase = true) &&
                                        !item.label.equals(fragment, ignoreCase = true)
                                }
                            }
                            val combined = StickerTagSuggestions.merge(
                                tags, complete + found.map { it.label })
                            tags.clear()
                            tags.addAll(combined)
                            tagInput.setText("")
                            redrawTags()
                        }
                    }, LinearLayout.LayoutParams(-2, dp(32)).apply {
                        rightMargin = dp(6)
                    })
                }
                for (item in found) {
                    relatedRow.addView(label("+ " + item.label, 12f, ink).apply {
                        setPadding(dp(10), 0, dp(10), 0)
                        background = surface(fieldBg, 16, stroke)
                        setOnClickListener { addSuggestedTag(item.label, true) }
                    }, LinearLayout.LayoutParams(-2, dp(32)).apply {
                        rightMargin = dp(5)
                    })
                }
            }
        }

        refreshRelatedTags = {
            // This callback is invoked on EVERY Gboard edit. Never scan the
            // library or rebuild 12 view chips synchronously with the keypress.
            val generation = ++tagQuerySerial
            pendingTagRefresh?.let(mainHandler::removeCallbacks)
            val index = suggestionIndex
            if (index == null) {
                relatedScroll.visibility = View.GONE
            } else {
                val selected = tags.toList()
                val draft = tagInput.text.toString()
                val runnable = Runnable {
                    tagWorker.execute {
                        val suggestions = index.find(selected, draft)
                        mainHandler.post {
                            if (rootView != null && generation == tagQuerySerial) {
                                renderRelatedTags(suggestions,
                                    StickerTagSuggestions.hasContext(selected, draft))
                            }
                        }
                    }
                }
                pendingTagRefresh = runnable
                mainHandler.postDelayed(runnable, 85L)
            }
        }
        tagInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
                refreshRelatedTags?.invoke()
            }
            override fun afterTextChanged(text: Editable?) {}
        })
        refreshRelatedTags?.invoke()

        val emojiChoices = HorizontalScrollView(context).apply {
            visibility = View.GONE
            isHorizontalScrollBarEnabled = false
        }
        val emojiRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        for (glyph in listOf("😊", "😂", "❤️", "😍", "😡", "😭", "🥰",
            "🔥", "👍", "👏", "😎", "🤔", "🙃", "💀", "🎉")) {
            val item = label(glyph, 24f).apply {
                gravity = Gravity.CENTER
                setOnClickListener {
                    if (tags.none { it == glyph }) tags.add(glyph)
                    redrawTags()
                    emojiChoices.visibility = View.GONE
                }
            }
            emojiRow.addView(item, LinearLayout.LayoutParams(dp(40), dp(38)))
        }
        emojiChoices.addView(emojiRow)
        fields.addView(emojiChoices, LinearLayout.LayoutParams(-1, dp(40)))
        emoji.setOnClickListener {
            emojiChoices.visibility =
                if (emojiChoices.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        gap(6)

        title("Paquete")
        val pack = AutoCompleteTextView(context).apply {
            setText(sticker.pack, false)
            hint = "Paquete"
            textSize = 14f
            setTextColor(ink)
            setHintTextColor(muted)
            setSingleLine(true)
            setPadding(dp(11), dp(7), dp(11), dp(7))
            background = surface(fieldBg, 10, stroke)
            threshold = 0
            setAdapter(ArrayAdapter(context,
                android.R.layout.simple_dropdown_item_1line, store.packNames()))
        }
        retainKeyboardOnTap(pack)
        val packRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        packRow.addView(pack, LinearLayout.LayoutParams(0, dp(42), 1f))
        packRow.addView(label("⌄", 23f, accent).apply {
            gravity = Gravity.CENTER
            contentDescription = "Elegir paquete"
            setOnClickListener { pack.showDropDown() }
        }, LinearLayout.LayoutParams(dp(30), dp(42)))
        fields.addView(packRow, LinearLayout.LayoutParams(-1, dp(43)))
        gap(4)

        lateinit var favorite: CheckBox
        fun saveMetadata() {
            commitTags()
            store.update(sticker, name.text.toString(),
                tags.joinToString(", "), pack.text.toString())
            val chosenFavorite = favorite.isChecked
            if (chosenFavorite != sticker.favorite)
                store.setFavorite(sticker.id, chosenFavorite)
        }

        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        favorite = CheckBox(context).apply {
            text = "Favorito"
            textSize = 12f
            setTextColor(ink)
            buttonTintList = ColorStateList.valueOf(accent)
            isChecked = sticker.favorite
            setPadding(0, 0, 0, 0)
        }
        actionRow.addView(favorite, LinearLayout.LayoutParams(0, dp(41), 1.4f))
        val share = iconButton(android.R.drawable.ic_menu_share, "Compartir GIF")
        val artwork = iconButton(android.R.drawable.ic_menu_edit,
            "Editar imagen, recortar y animación")
        actionRow.addView(share, LinearLayout.LayoutParams(0, dp(40), 1f).apply {
            rightMargin = dp(7)
        })
        actionRow.addView(artwork, LinearLayout.LayoutParams(0, dp(40), 1f))
        fields.addView(actionRow, LinearLayout.LayoutParams(-1, dp(43)))
        share.setOnClickListener {
            try {
                saveMetadata()
                ClipboardBridge.shareGif(context, gif)
                close()
            } catch (e: Exception) {
                Toast.makeText(context,
                    "No se pudo compartir: " + e.message, Toast.LENGTH_LONG).show()
            }
        }
        artwork.setOnClickListener {
            try {
                saveMetadata()
                context.startActivity(Intent(context, StickerArtworkActivity::class.java).apply {
                    putExtra(StickerArtworkActivity.EXTRA_STICKER_ID, sticker.id)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                close()
            } catch (e: Exception) {
                Toast.makeText(context,
                    "No se pudo abrir el recorte: " + e.message,
                    Toast.LENGTH_LONG).show()
            }
        }

        val stats = try {
            val delays = GifFrameTiming.delaysCentiseconds(gif.readBytes())
            String.format(Locale.ROOT, "GIF · %d cuadros · %.2f s · %.0f KB",
                delays.size, delays.sum() / 100.0, gif.length() / 1024.0)
        } catch (_: Exception) { "GIF guardado" }
        fields.addView(label(stats, 11f, muted),
            LinearLayout.LayoutParams(-1, dp(26)))

        val extras = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun runFileChange(message: String, block: () -> Unit) {
            try { saveMetadata() } catch (error: Exception) {
                Toast.makeText(context, error.message ?: "No se pudo guardar",
                    Toast.LENGTH_LONG).show()
                return
            }
            close()
            Thread {
                val result = runCatching(block)
                mainHandler.post {
                    Toast.makeText(context,
                        if (result.isSuccess) message else
                            "No se pudo completar: " + result.exceptionOrNull()?.message,
                        Toast.LENGTH_LONG).show()
                }
            }.start()
        }
        if (StickerArtworkEditor.canUndo(gif)) {
            extras.addView(label("Deshacer imagen", 12f, accent).apply {
                setOnClickListener {
                    runFileChange("Edición de imagen deshecha") {
                        StickerArtworkEditor.undo(gif)
                    }
                }
            }, LinearLayout.LayoutParams(0, dp(34), 1f))
        }
        val base = gif.nameWithoutExtension
        val originalWebp = File(gif.parentFile, base + ".source.webp")
        val originalGif = File(gif.parentFile, base + ".source.gif")
        if (originalWebp.isFile || originalGif.isFile) {
            extras.addView(label("Restaurar original", 12f, accent).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setOnClickListener {
                    runFileChange("Animación original restaurada") {
                        if (originalWebp.isFile)
                            GifConverter.reprocessStoredWebp(context, gif)
                        else GifConverter.reprocessStoredGif(gif)
                    }
                }
            }, LinearLayout.LayoutParams(0, dp(34), 1f))
        }
        if (extras.childCount > 0) {
            fields.addView(extras, LinearLayout.LayoutParams(-1, dp(34)))
        }

        val deleteArea = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            gravity = Gravity.CENTER_VERTICAL
        }
        deleteArea.addView(label("¿Eliminar este sticker?", 12f),
            LinearLayout.LayoutParams(0, dp(36), 1f))
        deleteArea.addView(label("No", 13f, accent).apply {
            gravity = Gravity.CENTER
            setOnClickListener { deleteArea.visibility = View.GONE }
        }, LinearLayout.LayoutParams(dp(40), dp(36)))
        deleteArea.addView(label("Eliminar", 13f, Color.rgb(230, 99, 102)).apply {
            gravity = Gravity.CENTER
            setOnClickListener {
                try {
                    store.remove(sticker)
                    close()
                    Toast.makeText(context, "Sticker eliminado", Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    Toast.makeText(context,
                        "No se pudo eliminar: " + error.message, Toast.LENGTH_LONG).show()
                }
            }
        }, LinearLayout.LayoutParams(dp(72), dp(36)))
        fields.addView(deleteArea, LinearLayout.LayoutParams(-1, dp(38)))
        fields.addView(label("Eliminar sticker", 12f, muted).apply {
            setOnClickListener { deleteArea.visibility = View.VISIBLE }
        }, LinearLayout.LayoutParams(-1, dp(28)))

        // Footer never scrolls or gets hidden below the open keyboard.
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        footer.addView(label("Cancelar", 14f, accent).apply {
            gravity = Gravity.CENTER
            setOnClickListener { close() }
        }, LinearLayout.LayoutParams(dp(97), dp(43)))
        footer.addView(label("Guardar", 14f,
            if (dark) Color.rgb(24, 31, 65) else Color.WHITE).apply {
            gravity = Gravity.CENTER
            background = surface(accent, 22)
            setTypeface(typeface, Typeface.BOLD)
            setOnClickListener {
                try {
                    saveMetadata()
                    close()
                    Toast.makeText(context, "Sticker actualizado",
                        Toast.LENGTH_SHORT).show()
                } catch (error: Exception) {
                    Toast.makeText(context, error.message ?: "Error al guardar",
                        Toast.LENGTH_LONG).show()
                }
            }
        }, LinearLayout.LayoutParams(dp(108), dp(43)))
        panel.addView(footer, LinearLayout.LayoutParams(-1, dp(47)))

        // Place within the upper area while keeping the already-visible IME.
        // Body can scroll; compact actions and Save always remain accessible.
        val dm = context.resources.displayMetrics
        val maxHeight = min(dp(470), (dm.heightPixels * 0.54f).roundToInt())
        val params = WindowManager.LayoutParams(
            min(dm.widthPixels - dp(12), dp(560)), maxHeight, windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(12)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
        }
        windowParams = params
        windows.addView(panel, params)
        rootView = panel
        // Index sticker labels off the UI thread once per dialog. Typing only
        // schedules a tiny, cancellable search on this single worker.
        tagWorker.execute {
            val index = StickerTagSuggestions.buildIndex(existingLibrary)
            mainHandler.post {
                if (rootView != null) {
                    suggestionIndex = index
                    refreshRelatedTags?.invoke()
                }
            }
        }
    }

    fun close() {
        tagQuerySerial++
        pendingTagRefresh?.let(mainHandler::removeCallbacks)
        pendingTagRefresh = null
        tagWorker.shutdownNow()
        val view = rootView
        rootView = null
        windowParams = null
        if (view != null) {
            try { windows.removeView(view) } catch (_: Exception) { }
        }
        if (active === this) active = null
        try { store.close() } catch (_: Exception) { }
    }
}
