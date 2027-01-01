package com.barccelo.stickit

import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.KeyEvent
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.PixelFormat
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A keyboard-sized native picker shared by the floating bubble and the
 * explicitly enabled accessibility shortcut. No keyboard replacement.
 *
 * A TYPE_ACCESSIBILITY_OVERLAY is used only by the system-enabled
 * AccessibilityService; the regular floating bubble uses application overlay.
 */
class StickerFloatingPicker(
    private val context: Context,
    private val windowType: Int,
    private val store: StickerStore = StickerStore(context)
) {
    private val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var picker: View? = null
    private var pickerParams: WindowManager.LayoutParams? = null
    private var suggestions: View? = null
    private var suggestionSignature = ""
    private var suggestionParams: WindowManager.LayoutParams? = null
    var suggestionGeneration: Long = 0
        private set
    private var suggestionTouchActive = false
    private var backDispatcher: android.window.OnBackInvokedDispatcher? = null
    private var backCallback: android.window.OnBackInvokedCallback? = null
    private var sortPopupOpen = false

    val isOpen: Boolean get() = picker != null
    val hasSuggestions: Boolean get() = suggestions != null

    private val dark: Boolean get() = AppearanceSettings.isDark(context)
    private val ink: Int get() = if (dark) Color.rgb(240, 242, 250)
        else Color.rgb(28, 34, 51)
    private val accent: Int get() = if (dark) Color.rgb(174, 187, 255)
        else Color.rgb(72, 85, 178)
    private val accentInk: Int get() = if (dark) Color.rgb(22, 31, 62)
        else Color.WHITE
    private val muted: Int get() = if (dark) Color.rgb(170, 179, 200)
        else Color.rgb(127, 135, 153)
    private val panelBg: Int get() = if (dark) Color.rgb(27, 30, 41)
        else Color.rgb(250, 250, 253)
    private val fieldBg: Int get() = if (dark) Color.rgb(40, 44, 59)
        else Color.WHITE
    private val tileBg: Int get() = if (dark) Color.rgb(42, 47, 63)
        else Color.rgb(241, 242, 248)
    private val edge: Int get() = if (dark) Color.rgb(61, 68, 87)
        else Color.rgb(220, 223, 236)
    private val chipBg: Int get() = if (dark) Color.rgb(47, 53, 73)
        else Color.rgb(236, 238, 249)
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
    private fun unDp(value: Int) = (value / context.resources.displayMetrics.density).roundToInt()

    private fun shape(color: Int, radius: Int = 18, lineColor: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (lineColor != null) setStroke(dp(1), lineColor)
        }

    private fun label(
        value: String, size: Float = 14f, color: Int = ink
    ) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
        includeFontPadding = false
    }

    fun showPicker() {
        hideSuggestions()
        if (picker != null) return
        val root = object : LinearLayout(context) {
            // Back must be handled by the window even when a child has focus.
            // In particular the search EditText may otherwise consume Back
            // merely to hide the keyboard and leave this overlay on screen.
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) hidePicker()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE &&
                    !sortPopupOpen) {
                    hidePicker()
                    return true
                }
                return super.dispatchTouchEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = shape(panelBg, 24, edge)
            setPadding(dp(12), dp(6), dp(12), dp(10))
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) hidePicker()
                    true
                } else false
            }
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE &&
                    !sortPopupOpen) {
                    hidePicker()
                    true
                } else false
            }
        }
        val height = ShortcutSettings.panelHeightDp(context)
        val maxHeightDp = (unDp(context.resources.displayMetrics.heightPixels) - 48)
            .coerceAtLeast(540)
        var normalHeightDp = height
        var expanded = false
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dp(height),
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }

        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
        }
        val handle = label("━━━━", 16f, muted).apply {
            gravity = Gravity.CENTER
            contentDescription = "Arrastrar hacia arriba o abajo para ajustar el tamaño"
        }
        header.addView(handle, LinearLayout.LayoutParams(dp(56), dp(38)))
        header.addView(label("stickit", 17f).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(38), 1f))

        fun action(title: String, description: String, callback: () -> Unit) {
            header.addView(label(title, 22f, accent).apply {
                gravity = Gravity.CENTER
                contentDescription = description
                setOnClickListener { callback() }
            }, LinearLayout.LayoutParams(dp(42), dp(38)))
        }
        val expandButton = label("⤢", 22f, accent).apply {
            gravity = Gravity.CENTER
            contentDescription = "Expandir selector casi a pantalla completa"
        }
        fun setExpanded(value: Boolean) {
            if (value == expanded && params.height ==
                dp(if (value) maxHeightDp else normalHeightDp)) return
            if (value && !expanded) {
                normalHeightDp = unDp(params.height).coerceIn(230, 540)
            }
            expanded = value
            params.height = dp(if (expanded) maxHeightDp else normalHeightDp)
            expandButton.text = if (expanded) "⤡" else "⤢"
            expandButton.contentDescription = if (expanded)
                "Restaurar tamaño del selector" else "Expandir selector casi a pantalla completa"
            try { windows.updateViewLayout(root, params) } catch (_: Exception) {}
        }
        var showQuickCreation: (() -> Unit)? = null
        action("+", "Abrir opciones de creación") { showQuickCreation?.invoke() }
        header.addView(expandButton, LinearLayout.LayoutParams(dp(42), dp(38)))
        expandButton.setOnClickListener { setExpanded(!expanded) }
        action("×", "Cerrar selector") { hidePicker() }
        root.addView(header)
        var startY = 0f
        var startHeight = 0
        var startedExpanded = false
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    startHeight = unDp(params.height)
                    startedExpanded = expanded
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!startedExpanded) {
                        val delta = unDp((startY - event.rawY).roundToInt())
                        val newSize = (startHeight + delta).coerceIn(230, maxHeightDp)
                        params.height = dp(newSize)
                        try { windows.updateViewLayout(root, params) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val delta = unDp((startY - event.rawY).roundToInt())
                    when {
                        startedExpanded -> {
                            if (delta < -70) setExpanded(false)
                            else setExpanded(true)
                        }
                        delta > 70 -> {
                            // Preserve the previous compact height, not the
                            // intermediate drag height, for later restoration.
                            params.height = dp(startHeight)
                            setExpanded(true)
                        }
                        else -> {
                            normalHeightDp = unDp(params.height).coerceIn(230, 540)
                            params.height = dp(normalHeightDp)
                            try { windows.updateViewLayout(root, params) } catch (_: Exception) {}
                            ShortcutSettings.setPanelHeightDp(context, normalHeightDp)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        val search = object : EditText(context) {
            override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) hidePicker()
                    return true
                }
                return super.onKeyPreIme(keyCode, event)
            }
        }.apply {
            hint = "Buscar por nombre, etiqueta, emoji o paquete"
            textSize = 14f
            setSingleLine(true)
            setTextColor(ink)
            setHintTextColor(muted)
            setPadding(dp(14), 0, dp(14), 0)
            background = shape(fieldBg, 13, edge)
            contentDescription = "Buscar stickers"
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) hidePicker()
                    true
                } else false
            }
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(45)))
        val filters = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(7), 0, dp(7))
        }
        val filterScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(filters)
        }
        root.addView(filterScroll, LinearLayout.LayoutParams(-1, dp(45)))
        val grid = android.widget.GridView(context).apply {
            numColumns = 4
            verticalSpacing = dp(6)
            horizontalSpacing = dp(6)
            setPadding(dp(2), dp(4), dp(2), dp(4))
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            stretchMode = android.widget.GridView.STRETCH_COLUMN_WIDTH
        }
        val noResults = label("No hay stickers para esta búsqueda", 14f,
            muted).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        val holder = FrameLayout(context).apply {
            addView(grid, FrameLayout.LayoutParams(-1, -1))
            addView(noResults, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(holder, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = label("Toca para copiar · mantén pulsado para otras opciones", 11f,
            muted).apply { gravity = Gravity.CENTER }
        root.addView(footer, LinearLayout.LayoutParams(-1, dp(26)))

        // Keep the options within the overlay instead of opening Files
        // immediately; clipboard access itself happens in the foreground app.
        val createContents = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(7), dp(4), dp(7))
        }
        val createMenu = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            visibility = View.GONE
            addView(createContents)
        }
        fun showLibrary(show: Boolean) {
            createMenu.visibility = if (show) View.GONE else View.VISIBLE
            val state = if (show) View.VISIBLE else View.GONE
            search.visibility = state
            filterScroll.visibility = state
            holder.visibility = state
            footer.visibility = state
        }
        showQuickCreation = { showLibrary(false) }
        createContents.addView(label("‹  Volver a mis stickers", 13f, accent).apply {
            setPadding(dp(8), 0, 0, 0)
            setOnClickListener { showLibrary(true) }
        }, LinearLayout.LayoutParams(-1, dp(33)))
        createContents.addView(label("Crear sticker", 17f, ink).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(8), 0, 0, 0)
        }, LinearLayout.LayoutParams(-1, dp(35)))
        fun quickAction(actionName: String) {
            try {
                context.startActivity(Intent(context, MainActivity::class.java).apply {
                    action = actionName
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP)
                })
                hidePicker()
            } catch (_: Exception) {
                Toast.makeText(context, "No se pudo abrir el creador",
                    Toast.LENGTH_SHORT).show()
            }
        }
        fun option(symbol: String, title: String, description: String, actionName: String) {
            val line = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                orientation = LinearLayout.HORIZONTAL
                background = shape(fieldBg, 14, edge)
                setPadding(dp(12), dp(5), dp(12), dp(5))
                contentDescription = title
                isClickable = true
                isFocusable = true
                setOnClickListener { quickAction(actionName) }
            }
            line.addView(label(symbol, 21f, accent).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(dp(43), -1))
            line.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                orientation = LinearLayout.VERTICAL
                addView(label(title, 14f, ink).apply {
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                addView(label(description, 11f, muted))
            }, LinearLayout.LayoutParams(0, -1, 1f))
            createContents.addView(line, LinearLayout.LayoutParams(-1, dp(67)).apply {
                bottomMargin = dp(9)
            })
        }
        option("▣", "Pegar imagen copiada", "Desde el portapapeles",
            MainActivity.ACTION_QUICK_PASTE)
        option("▧", "Galería u otra aplicación", "Elige tu app de fotos o imágenes",
            MainActivity.ACTION_QUICK_IMPORT)
        option("▤", "Examinar archivos", "Abre directamente el explorador de Android",
            MainActivity.ACTION_QUICK_FILES)
        root.addView(createMenu, 1, LinearLayout.LayoutParams(-1, 0, 1f))

        val packs = store.packNames()
        var order = StickerOrdering.current(context)
        var activeFilter = "Todos"
        val choices = listOf("Todos", "Favoritos") + packs.map { "Paquete: $it" }
        var visibleItems = emptyList<Sticker>()
        // Recycle views so even a large collection does not decode hundreds
        // of animated GIFs simultaneously. Only visible cells are loaded.
        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount(): Int = visibleItems.size
            override fun getItem(position: Int): Any = visibleItems[position]
            override fun getItemId(position: Int): Long = visibleItems[position].id
            override fun getView(position: Int, convertView: View?,
                parent: android.view.ViewGroup): View {
                val view = (convertView as? ImageView) ?: ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(5), dp(5), dp(5), dp(5))
                    background = shape(tileBg, 12)
                    layoutParams = android.widget.AbsListView.LayoutParams(-1, dp(82))
                }
                (view.drawable as? AnimatedImageDrawable)?.stop()
                view.setImageDrawable(null)
                val sticker = visibleItems[position]
                view.contentDescription = "Copiar ${sticker.name}"
                try {
                    val drawable = StickerSendWebp.preview(store.stickerFile(sticker))
                    view.setImageDrawable(drawable)
                    (drawable as? AnimatedImageDrawable)?.start()
                } catch (_: Exception) { }
                view.setOnClickListener { copyAndClose(sticker) }
                view.setOnLongClickListener {
                    showStickerActions(view, sticker)
                    true
                }
                return view
            }
        }
        grid.adapter = adapter
        fun render() {
            val query = search.text.toString().trim()
            visibleItems = StickerOrdering.sort(store.all().filter {
                it.matches(query)
            }.filter {
                when {
                    activeFilter == "Favoritos" -> it.favorite
                    activeFilter.startsWith("Paquete: ") ->
                        it.pack == activeFilter.removePrefix("Paquete: ")
                    else -> true
                }
            }, order)
            adapter.notifyDataSetChanged()
            noResults.visibility = if (visibleItems.isEmpty()) View.VISIBLE else View.GONE
            grid.visibility = if (visibleItems.isEmpty()) View.GONE else View.VISIBLE
        }
        val ordering = label("↕ " + StickerOrdering.options[order], 12f, accent).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            background = shape(chipBg, 14)
        }
        filters.addView(ordering, LinearLayout.LayoutParams(-2, dp(32)).apply {
            setMargins(0, 0, dp(7), 0)
        })
        ordering.setOnClickListener {
            val popup = android.widget.PopupMenu(context, ordering)
            StickerOrdering.options.forEachIndexed { index, name ->
                popup.menu.add(0, index, index, name)
            }
            popup.setOnMenuItemClickListener { item ->
                order = item.itemId
                StickerOrdering.save(context, order)
                ordering.text = "↕ " + StickerOrdering.options[order]
                render()
                true
            }
            sortPopupOpen = true
            popup.setOnDismissListener { sortPopupOpen = false }
            popup.show()
        }
        for (choice in choices) {
            filters.addView(label(if (choice.startsWith("Paquete: ")) choice.removePrefix("Paquete: ")
                else choice, 12f, if (choice == activeFilter) accentInk
                else accent).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                background = shape(if (choice == activeFilter) accent
                    else chipBg, 14)
                setOnClickListener {
                    activeFilter = choice
                    filters.children().forEachIndexed { index, view ->
                        view.background = shape(
                            if (choices[index] == choice) accent
                            else chipBg, 14)
                        (view as TextView).setTextColor(
                            if (choices[index] == choice) accentInk
                            else accent)
                    }
                    render()
                }
            }, LinearLayout.LayoutParams(-2, dp(32)).apply {
                setMargins(0, 0, dp(6), 0)
            })
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                render()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        render()
        try {
            windows.addView(root, params)
            picker = root
            pickerParams = params
            root.requestFocus()
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    val dispatcher = root.findOnBackInvokedDispatcher()
                    if (dispatcher != null) {
                        val callback = android.window.OnBackInvokedCallback {
                            hidePicker()
                        }
                        dispatcher.registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                            callback
                        )
                        backDispatcher = dispatcher
                        backCallback = callback
                    }
                } catch (_: Exception) {
                    // dispatchKeyEvent/onKeyPreIme handle legacy Back events.
                }
            }
        } catch (_: Exception) {
            Toast.makeText(context, "No se pudo abrir el selector", Toast.LENGTH_SHORT).show()
        }
    }

    private fun LinearLayout.children(): List<View> =
        (0 until childCount).map { getChildAt(it) }

    private fun imageView(sticker: Sticker): ImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(5), dp(5), dp(5), dp(5))
        background = shape(tileBg, 12)
        try {
            val drawable = StickerSendWebp.preview(store.stickerFile(sticker))
            setImageDrawable(drawable)
            (drawable as? AnimatedImageDrawable)?.start()
        } catch (_: Exception) { }
    }

    /** Long-press offers metadata editing without taking users out of WhatsApp. */
    private fun showStickerActions(anchor: View, sticker: Sticker) {
        val menu = android.widget.PopupMenu(context, anchor)
        menu.menu.add(0, 4, 0, "Editar etiquetas")
        menu.menu.add(0, 2, 1, "Compartir GIF")
        menu.menu.add(0, 3, 2, "Copiar GIF")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                4 -> {
                    editStickerAndClose(sticker)
                    true
                }
                2 -> {
                    shareAndClose(sticker)
                    true
                }
                3 -> {
                    copyAndClose(sticker)
                    true
                }
                else -> false
            }
        }
        menu.show()
    }

    private fun editStickerAndClose(sticker: Sticker) {
        // Launching a translucent Activity from an AccessibilityService is
        // unreliable on One UI. Open a focusable native overlay instead.
        hidePicker()
        hideSuggestions()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try {
                // The edit session is owned by an independent app overlay.
                // Accessibility focus changes, suggestion disappearance and
                // picker.dismiss() must not close the edit form.
                StickerOverlayEditor.showPersistent(context, sticker)
            } catch (failure: Exception) {
                Toast.makeText(context,
                    "No se pudo abrir la edición: ${failure.message}",
                    Toast.LENGTH_LONG).show()
            }
        }, 100L)
    }

    private fun shareAndClose(sticker: Sticker) {
        try {
            ClipboardBridge.shareGif(context, store.stickerFile(sticker))
            store.markUsed(sticker)
            hidePicker()
            hideSuggestions()
        } catch (e: Exception) {
            Toast.makeText(context, "No se pudo abrir el envío: ${e.message}",
                Toast.LENGTH_SHORT).show()
        }
    }

    /** Same delivery path as tapping the sole sticker suggestion. */
    fun sendQuickSticker(sticker: Sticker) {
        copyAndClose(sticker)
    }

    private fun copyAndClose(sticker: Sticker, removeEmoji: (() -> Boolean)? = null) {
        try {
            // Remove a trigger before keyboard focus changes. The main STK
            // trigger has already been removed when its panel was opened.
            removeEmoji?.invoke()
            val sentWithCurrentIme = StickitKeyboardService.sendFromFloatingPicker(sticker)
            val result = if (sentWithCurrentIme) DirectSendStart.STARTED else
                StickerShortcutService.active()?.sendFromFloatingSticker(sticker)
                    ?: DirectSendStart.SERVICE_UNAVAILABLE

            hidePicker()
            hideSuggestions()
            val message = when (result) {
                DirectSendStart.STARTED -> return
                DirectSendStart.SERVICE_UNAVAILABLE ->
                    "Accesibilidad de Stickit no está conectada. Revísala en Ajustes de Android."
                DirectSendStart.CHAT_NOT_FOUND ->
                    "No encontré el campo del chat de WhatsApp."
                DirectSendStart.KEYBOARD_DISABLED ->
                    "Habilita el teclado Stickit en Ajustes; Gboard seguirá siendo el principal."
                DirectSendStart.KEYBOARD_UNAVAILABLE -> "Android no indicó el teclado activo."
                DirectSendStart.FILE_MISSING -> "No se encontró el archivo del sticker."
                DirectSendStart.HANDOFF_BUSY -> "El envío anterior sigue en curso."
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(context, "No se pudo enviar: ${e.message}",
                Toast.LENGTH_SHORT).show()
        }
    }

    fun hidePicker() {
        if (Build.VERSION.SDK_INT >= 33) {
            val callback = backCallback
            if (callback != null) {
                try { backDispatcher?.unregisterOnBackInvokedCallback(callback) }
                catch (_: Exception) { }
            }
        }
        backCallback = null
        backDispatcher = null
        picker?.let { try { windows.removeView(it) } catch (_: Exception) {} }
        picker = null
        pickerParams = null
    }

    /**
     * Tag suggestion bar: compact for small sets, full-width for larger sets.
     * One complete row fits in the collapsed viewport. Vertical swipes show
     * further rows; the indicator tracks the page and the expand control
     * opens more rows of the same tag without entering the full library.
     */
    fun showSuggestions(matchedEmoji: String, suggestedStickers: List<Sticker>,
        removalSignature: String = "", removeEmoji: (() -> Boolean)? = null) {
        // A missing file used to count as a page entry even though its tile
        // could not render. Only count actual, readable sticker files; never
        // mutate the saved library or hide valid tags.
        val stickers = suggestedStickers.distinctBy { it.id }.filter {
            val file = store.stickerFile(it)
            file.isFile && file.length() > 0L
        }
        if (isOpen || stickers.isEmpty()) {
            hideSuggestions()
            return
        }
        // The visible list drives the adapter, row count and signature alike.
        val latest = matchedEmoji + ":" + stickers.joinToString(",") { it.id.toString() } +
            ":" + removalSignature
        if (suggestions != null && latest == suggestionSignature) return
        hideSuggestions()

        val screenWidthDp = unDp(context.resources.displayMetrics.widthPixels)
        val barPaddingDp = 6
        val grabWidthDp = 18
        val cellWidthDp = 38
        val cellHeightDp = 48
        val cellSpacingDp = 2
        val indicatorWidthDp = 46
        val expandWidthDp = 38
        // Reserve the paging controls when computing the column capacity,
        // even though they are hidden when all stickers fit on one row.
        val reservedDp = 2 * barPaddingDp + grabWidthDp +
            indicatorWidthDp + expandWidthDp
        val maxColumns = ((screenWidthDp - reservedDp + cellSpacingDp) /
            (cellWidthDp + cellSpacingDp)).coerceIn(1, 6)
        val columns = stickers.size.coerceAtMost(maxColumns)
        val rows = (stickers.size + columns - 1) / columns
        val canExpand = rows > 1
        val compactWidthDp = 2 * barPaddingDp + grabWidthDp +
            columns * cellWidthDp + (columns - 1) * cellSpacingDp
        // With only one row, do not reserve empty space for other stickers.
        val windowWidth = if (canExpand) WindowManager.LayoutParams.MATCH_PARENT
            else dp(compactWidthDp)

        // Handle swipes at the overlay root, which receives touch events for
        // both sticker tiles and the "1 de N" label. This avoids separate
        // gesture handlers racing with GridView's internal scroll state.
        val bar = object : LinearLayout(context) {
            var isPageArea: ((Float, Float) -> Boolean)? = null
            var onPageSwipe: ((Int) -> Unit)? = null
            private var pageTouch = false
            private var pageDragging = false
            private var startX = 0f
            private var startY = 0f

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) suggestionTouchActive = true
                try {
                    if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                        hideSuggestions()
                        return true
                    }
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            startX = event.x
                            startY = event.y
                            pageDragging = false
                            pageTouch = isPageArea?.invoke(startX, startY) == true
                        }
                        MotionEvent.ACTION_MOVE -> if (pageTouch) {
                            val dx = event.x - startX
                            val dy = event.y - startY
                            if (!pageDragging && abs(dy) >= dp(14) && abs(dy) > abs(dx)) {
                                pageDragging = true
                                // Cancel the target's pressed/click state before
                                // consuming the remaining swipe events.
                                val cancel = MotionEvent.obtain(event)
                                cancel.action = MotionEvent.ACTION_CANCEL
                                super.dispatchTouchEvent(cancel)
                                cancel.recycle()
                            }
                            if (pageDragging) return true
                        }
                        MotionEvent.ACTION_UP -> {
                            if (pageDragging) {
                                val dy = startY - event.y
                                if (abs(dy) >= dp(14)) {
                                    onPageSwipe?.invoke(if (dy > 0) 1 else -1)
                                }
                                pageDragging = false
                                pageTouch = false
                                return true
                            }
                            pageTouch = false
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            if (pageDragging) {
                                pageDragging = false
                                pageTouch = false
                                return true
                            }
                            pageTouch = false
                        }
                    }
                    return super.dispatchTouchEvent(event)
                } finally {
                    if (event.actionMasked == MotionEvent.ACTION_UP ||
                        event.actionMasked == MotionEvent.ACTION_CANCEL) suggestionTouchActive = false
                }
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(barPaddingDp), dp(4), dp(barPaddingDp), dp(4))
            clipChildren = true
            clipToPadding = true
            background = shape(panelBg, 19, edge)
            elevation = dp(4).toFloat()
        }
        val params = WindowManager.LayoutParams(
            windowWidth,
            dp(56),
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            setTitle(SuggestionLayerPolicy.STICKIT_TITLE)
            gravity = Gravity.BOTTOM or Gravity.START
            x = 0 // Align both compact and full strips with the chat's left edge.
            y = dp(ShortcutSettings.suggestY(context))
        }

        val header = label("${matchedEmoji} · ${stickers.size} stickers", 12f, muted).apply {
            visibility = View.GONE
            setPadding(dp(23), 0, 0, 0)
            contentDescription = "Stickers de la etiqueta ${matchedEmoji}"
        }
        bar.addView(header, LinearLayout.LayoutParams(-1, dp(24)))

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))

        val grab = label("⋮⋮", 18f, muted).apply {
            gravity = Gravity.CENTER
            contentDescription = "Mover sugerencias verticalmente"
        }
        row.addView(grab, LinearLayout.LayoutParams(dp(grabWidthDp), -1))

        // Only the currently visible rows enter the adapter. GridView no
        // longer has off-screen rows to freely scroll or fling through.
        // Changes in page are explicit, one row at a time.
        var firstRow = 0
        var expanded = false
        val grid = android.widget.GridView(context).apply {
            numColumns = columns
            verticalSpacing = dp(4)
            horizontalSpacing = dp(cellSpacingDp)
            stretchMode = android.widget.GridView.STRETCH_COLUMN_WIDTH
            setPadding(0, 0, 0, 0)
            clipToPadding = true
            clipChildren = true
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = false
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        // Recycling prevents dozens of animated GIFs from being decoded at
        // once when a label matches a large library.
        // Expanded GridView owns native, inertial scrolling of the entire
        // collection; only a single row is loaded while compact.
        fun stickerIndex(position: Int) =
            if (expanded) position else firstRow * columns + position
        val gridAdapter = object : android.widget.BaseAdapter() {
            override fun getCount(): Int = if (expanded) stickers.size
                else (stickers.size - firstRow * columns)
                    .coerceAtLeast(0).coerceAtMost(columns)
            override fun getItem(position: Int): Any = stickers[stickerIndex(position)]
            override fun getItemId(position: Int): Long = stickers[stickerIndex(position)].id

            override fun getView(position: Int, convertView: View?,
                parent: android.view.ViewGroup): View {
                val image = (convertView as? ImageView) ?: ImageView(context).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    background = shape(tileBg, 12)
                    layoutParams = AbsListView.LayoutParams(-1, dp(cellHeightDp))
                }
                (image.drawable as? AnimatedImageDrawable)?.stop()
                image.setImageDrawable(null)
                val sticker = stickers[stickerIndex(position)]
                image.contentDescription = "Enviar sugerencia: ${sticker.name}"
                try {
                    val drawable = StickerSendWebp.preview(store.stickerFile(sticker))
                    image.setImageDrawable(drawable)
                    (drawable as? AnimatedImageDrawable)?.start()
                } catch (_: Exception) { }
                image.setOnClickListener { copyAndClose(sticker, removeEmoji) }
                // A PopupMenu opened inside a non-focusable accessibility
                // overlay closes on the long-press release on One UI before
                // the user can tap "Editar etiquetas". Skip that transient
                // menu for trigger suggestions and open the persistent editor
                // directly. Ordinary tap still sends the sticker.
                image.setOnLongClickListener {
                    editStickerAndClose(sticker)
                    true
                }
                return image
            }
        }
        grid.adapter = gridAdapter
        row.addView(grid, if (canExpand)
            LinearLayout.LayoutParams(0, -1, 1f)
        else LinearLayout.LayoutParams(
            dp(columns * cellWidthDp + (columns - 1) * cellSpacingDp), -1))

        val pageIndicator = label("1 de $rows", 11f, muted).apply {
            gravity = Gravity.CENTER
            visibility = if (canExpand) View.VISIBLE else View.GONE
            maxLines = 1
            contentDescription = "Página 1 de $rows. Desliza arriba o abajo para cambiar"
        }
        row.addView(pageIndicator, LinearLayout.LayoutParams(
            if (canExpand) dp(indicatorWidthDp) else 0, -1))

        // Corner-to-corner expansion arrows, in the same 38dp footprint.
        val expandButton = ImageView(context).apply {
            visibility = if (canExpand) View.VISIBLE else View.GONE
            background = shape(chipBg, 11)
            contentDescription = "Expandir ${stickers.size} stickers de ${matchedEmoji}"
            setImageDrawable(object : android.graphics.drawable.Drawable() {
                val pen = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = accent
                    style = android.graphics.Paint.Style.STROKE
                    strokeWidth = dp(2).toFloat()
                    strokeCap = android.graphics.Paint.Cap.ROUND
                    strokeJoin = android.graphics.Paint.Join.ROUND
                }
                override fun draw(canvas: android.graphics.Canvas) {
                    val x = bounds.exactCenterX()
                    val y = bounds.exactCenterY()
                    val outer = dp(9).toFloat()
                    val inner = dp(2).toFloat()
                    val barb = dp(5).toFloat()
                    if (!expanded) {
                        canvas.drawLine(x + inner, y - inner, x + outer, y - outer, pen)
                        canvas.drawLine(x + outer - barb, y - outer, x + outer, y - outer, pen)
                        canvas.drawLine(x + outer, y - outer, x + outer, y - outer + barb, pen)
                        canvas.drawLine(x - inner, y + inner, x - outer, y + outer, pen)
                        canvas.drawLine(x - outer + barb, y + outer, x - outer, y + outer, pen)
                        canvas.drawLine(x - outer, y + outer, x - outer, y + outer - barb, pen)
                    } else {
                        canvas.drawLine(x + outer, y - outer, x + inner, y - inner, pen)
                        canvas.drawLine(x + inner, y - inner - barb, x + inner, y - inner, pen)
                        canvas.drawLine(x + inner, y - inner, x + inner + barb, y - inner, pen)
                        canvas.drawLine(x - outer, y + outer, x - inner, y + inner, pen)
                        canvas.drawLine(x - inner, y + inner + barb, x - inner, y + inner, pen)
                        canvas.drawLine(x - inner, y + inner, x - inner - barb, y + inner, pen)
                    }
                }
                override fun setAlpha(alpha: Int) { pen.alpha = alpha }
                override fun setColorFilter(filter: android.graphics.ColorFilter?) {
                    pen.colorFilter = filter
                }
                @Deprecated("Drawable contract")
                override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
            })
        }
        row.addView(expandButton, LinearLayout.LayoutParams(
            if (canExpand) dp(expandWidthDp) else 0, -1))

        fun setPageText(page: Int) {
            if (!canExpand) return
            val displayed = page.coerceIn(1, rows)
            pageIndicator.text = "$displayed de $rows"
            pageIndicator.contentDescription =
                "Página $displayed de $rows. Desliza arriba o abajo para cambiar"
        }

        // The text always shows the first displayed row out of all rows.
        // Expanded mode displays up to five complete rows in one viewport.
        fun setPageText() {
            pageIndicator.text = "${firstRow + 1} de $rows"
            pageIndicator.contentDescription =
                "Página ${firstRow + 1} de $rows. Desliza arriba o abajo para cambiar"
        }

        fun lastStartRow() = (rows - 1).coerceAtLeast(0)

        fun goToPage(next: Int) {
            val target = next.coerceIn(0, lastStartRow())
            if (firstRow != target) {
                firstRow = target
                gridAdapter.notifyDataSetChanged()
            }
            // The adapter contains only these rows; no hidden scroll offset.
            grid.setSelection(0)
            setPageText()
        }

        pageIndicator.setOnClickListener {
            val limit = lastStartRow()
            goToPage(if (firstRow >= limit) 0 else firstRow + 1)
        }

        // Include both the image grid and the page number in one swipe zone.
        // Keep the grab handle (moving the overlay) and expand button separate.
        bar.isPageArea = { x, y ->
            !expanded && x >= row.left + grid.left &&
                x < row.left + pageIndicator.right &&
                y >= row.top + grid.top &&
                y < row.top + grid.bottom
        }
        bar.onPageSwipe = { direction -> goToPage(firstRow + direction) }

        fun setExpanded(value: Boolean) {
            if (!canExpand || expanded == value) return
            if (!value) {
                // Preserve the visible row when returning from free scrolling.
                firstRow = (grid.firstVisiblePosition / columns)
                    .coerceIn(0, rows - 1)
            }
            expanded = value
            header.visibility = if (value) View.VISIBLE else View.GONE
            pageIndicator.visibility = if (value) View.GONE else View.VISIBLE
            expandButton.contentDescription = if (value)
                "Contraer sugerencias de ${matchedEmoji}"
                else "Expandir sugerencias de ${matchedEmoji}"
            expandButton.invalidate()
            expandButton.drawable?.invalidateSelf()
            val desiredDp = 8 + 24 + rows * cellHeightDp + (rows - 1) * 4
            val roomDp = (unDp(context.resources.displayMetrics.heightPixels -
                params.y) - 30).coerceAtLeast(56)
            params.height = dp(if (value) desiredDp.coerceAtMost(roomDp) else 56)
            grid.isVerticalScrollBarEnabled = value && desiredDp > roomDp
            gridAdapter.notifyDataSetChanged()
            try { windows.updateViewLayout(bar, params) } catch (_: Exception) { }
            grid.post { grid.setSelection(if (value) firstRow * columns else 0) }
            setPageText()
        }
        expandButton.setOnClickListener { setExpanded(!expanded) }

        var yStart = 0f
        var originY = 0
        grab.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    yStart = event.rawY
                    originY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val available = context.resources.displayMetrics.heightPixels
                    params.y = (originY - (event.rawY - yStart).roundToInt())
                        .coerceIn(0, (available - params.height - dp(28)).coerceAtLeast(0))
                    try { windows.updateViewLayout(bar, params) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    ShortcutSettings.saveSuggestionPosition(context, 0, unDp(params.y))
                    true
                }
                else -> false
            }
        }

        try {
            windows.addView(bar, params)
            suggestions = bar
            suggestionParams = params
            suggestionSignature = latest
            suggestionGeneration++
        } catch (_: Exception) {
            suggestionSignature = ""
        }
    }

    /**
     * Android orders accessibility overlays by window, not by View elevation.
     * Reattach only our existing suggestion bar, preserving its contents and
     * keyboard focus. Never interrupt a touch or recreate the sticker picker.
     */
    fun raiseSuggestionsAboveExpanda(): Boolean {
        val bar = suggestions ?: return false
        val params = suggestionParams ?: return false
        if (suggestionTouchActive || !bar.isAttachedToWindow) return false
        return try {
            windows.removeViewImmediate(bar)
            windows.addView(bar, params)
            true
        } catch (_: Exception) {
            if (!bar.isAttachedToWindow) {
                suggestions = null
                suggestionParams = null
                suggestionSignature = ""
            }
            false
        }
    }

    fun hideSuggestions() {
        suggestions?.let { try { windows.removeView(it) } catch (_: Exception) {} }
        suggestions = null
        suggestionParams = null
        suggestionSignature = ""
        suggestionTouchActive = false
    }

    fun dismiss() {
        // Do not dismiss an already-open sticker editor. The editor has its
        // own explicit Save/Cancel/Back lifetime independent of this picker.
        hidePicker()
        hideSuggestions()
    }
}
