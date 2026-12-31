package com.barccelo.stickit

import android.content.ClipDescription
import android.content.Context
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.widget.FrameLayout
import android.widget.Toast
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.provider.Settings
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

/**
 * Optional GIF/sticker keyboard. A genuine IME can call commitContent() on
 * WhatsApp's InputConnection; the floating overlay alone CANNOT do that.
 *
 * WhatsApp receives only a native sticker WebP. Other editors receive
 * only advertised MIME types. A rejected send never copies to the clipboard.
 * Neither route needs a sticker pack. The app reads no password or message.
 */
class StickitKeyboardService : InputMethodService() {
    companion object {
        @Volatile private var activeService: StickitKeyboardService? = null

        /** Only called on UI thread from the same app's floating picker. */
        fun sendFromFloatingPicker(sticker: Sticker): Boolean =
            activeService?.sendOrPrepare(sticker) == true
    }

    private val store by lazy { StickerStore(applicationContext) }
    private val handoffHandler = Handler(Looper.getMainLooper())
    private var handoffScheduledToken: Long? = null
    private var inputSession = 0L
    private val directPreparation = StickerPreparationGate()
    private var usingTinyHandoffView = false
    private var handoffViewHeightDp: Int? = null
    private var entries: List<Sticker> = emptyList()
    private var filtered: List<Sticker> = emptyList()
    private var query = ""
    private var favoritesOnly = false
    private var searchVisible = false
    private var target: TextView? = null
    private var searchLabel: TextView? = null
    private var grid: GridView? = null
    private var alphabet: LinearLayout? = null
    private var adapter: StickerGridAdapter? = null

    private val ink = Color.rgb(29, 33, 43)
    private val muted = Color.rgb(101, 109, 127)
    private val primary = Color.rgb(67, 77, 200)
    private val panel = Color.rgb(247, 248, 252)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun card(fill: Int, radius: Int = 12): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
        }

    private fun text(value: String, size: Float = 13f,
        bold: Boolean = false): TextView = TextView(this).apply {
        this.text = value
        textSize = size
        setTextColor(ink)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }

    private fun action(value: String, handler: () -> Unit): TextView =
        text(value, 12f, true).apply {
            background = card(Color.WHITE)
            setPadding(dp(9), dp(8), dp(9), dp(8))
            setOnClickListener { handler() }
        }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        val temporaryHeight = StickerImeHandoff.peek()?.keyboardHeightDp
            ?: handoffViewHeightDp
        if (temporaryHeight != null) {
            // Avoid the original 1px keyboard collapse during the brief IME
            // handoff. Android may still visibly redraw the keyboard.
            usingTinyHandoffView = true
            val pixels = dp(temporaryHeight)
            return FrameLayout(this).apply {
                layoutParams = ViewGroup.LayoutParams(-1, pixels)
                minimumHeight = pixels
                setBackgroundColor(Color.TRANSPARENT)
            }
        }
        usingTinyHandoffView = false
        return createFullKeyboardView()
    }

    private fun createFullKeyboardView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(panel)
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(text("Stickit · Stickers", 15f, true),
            LinearLayout.LayoutParams(0, dp(39), 1f))
        header.addView(action("Favoritos") {
            favoritesOnly = !favoritesOnly
            reload()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(37)))
        header.addView(action("Teclado") {
            if (!switchToPreviousInputMethod()) {
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showInputMethodPicker()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(37)).apply {
            leftMargin = dp(6)
        })
        root.addView(header)

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        searchLabel = action("Buscar stickers") {
            searchVisible = !searchVisible
            alphabet?.visibility = if (searchVisible) View.VISIBLE else View.GONE
            showSearchLabel()
        }
        searchRow.addView(searchLabel,
            LinearLayout.LayoutParams(0, dp(39), 1f))
        searchRow.addView(action("Borrar") {
            query = ""
            reload()
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply {
                leftMargin = dp(5)
            })
        root.addView(searchRow, LinearLayout.LayoutParams(-1, dp(42)))

        target = text("Elige un sticker para enviarlo directamente.", 11f).apply {
            setTextColor(muted)
            gravity = Gravity.CENTER_VERTICAL
        }
        root.addView(target, LinearLayout.LayoutParams(-1, dp(30)))

        val list = GridView(this).apply {
            numColumns = 4
            verticalSpacing = dp(5)
            horizontalSpacing = dp(5)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            isVerticalScrollBarEnabled = false
            setPadding(dp(2), dp(2), dp(2), dp(2))
            clipToPadding = false
            setBackgroundColor(panel)
        }
        grid = list
        adapter = StickerGridAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, index, _ ->
            filtered.getOrNull(index)?.let {
                val targetPackage = currentInputEditorInfo?.packageName
                val whatsapp = targetPackage == "com.whatsapp" ||
                    targetPackage == "com.whatsapp.w4b"
                if (whatsapp) sendOrPrepare(it, false)
                else if (commitSticker(it, false)) reload()
            }
        }
        root.addView(list, LinearLayout.LayoutParams(-1, dp(219)))

        alphabet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm").forEach { letters ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            letters.forEach { character ->
                val key = text(character.toString(), 15f, true).apply {
                    background = card(Color.WHITE, 7)
                    setOnClickListener {
                        query += character
                        reload()
                    }
                }
                line.addView(key, LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                    setMargins(dp(1), dp(1), dp(1), dp(1))
                })
            }
            alphabet?.addView(line, LinearLayout.LayoutParams(-1, dp(36)))
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottom.addView(action("Espacio") {
            query += " "
            reload()
        }, LinearLayout.LayoutParams(0, dp(34), 1f))
        bottom.addView(action("⌫") {
            if (query.isNotEmpty()) query = query.dropLast(1)
            reload()
        }, LinearLayout.LayoutParams(0, dp(34), 1f).apply {
            leftMargin = dp(5)
        })
        bottom.addView(action("Cerrar búsqueda") {
            searchVisible = false
            alphabet?.visibility = View.GONE
            showSearchLabel()
        }, LinearLayout.LayoutParams(0, dp(34), 2f).apply {
            leftMargin = dp(5)
        })
        alphabet?.addView(bottom)
        root.addView(alphabet, LinearLayout.LayoutParams(-1, -2))
        reload()
        return root
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        inputSession++
        activeService = this
        schedulePendingHandoff(info)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        activeService = this
        if (schedulePendingHandoff(info) || handoffViewHeightDp != null) return
        if (usingTinyHandoffView) {
            usingTinyHandoffView = false
            setInputView(createFullKeyboardView())
        }
        reload()
    }

    /**
     * onStartInput may arrive before currentInputConnection is ready. Schedule
     * a single asynchronous attempt; do not claim the request prematurely.
     */
    private fun schedulePendingHandoff(info: EditorInfo?): Boolean {
        val request = StickerImeHandoff.peek() ?: return false
        handoffViewHeightDp = request.keyboardHeightDp
        if (info?.packageName != request.targetPackage) return true
        if (handoffScheduledToken != request.token) {
            handoffScheduledToken = request.token
            handoffHandler.postDelayed({
                runPendingHandoff(request.token, 0)
            }, 10L)
        }
        return true
    }

    private fun runPendingHandoff(token: Long, attempt: Int) {
        val request = StickerImeHandoff.peek() ?: return
        if (request.token != token) return
        if (currentInputEditorInfo?.packageName != request.targetPackage ||
            currentInputConnection == null) {
            if (attempt < 15) {
                handoffHandler.postDelayed({ runPendingHandoff(token, attempt + 1) }, 60L)
            }
            return
        }
        val claimed = StickerImeHandoff.claim(token, request.targetPackage)
            ?: return
        val sticker = try {
            store.all().firstOrNull { it.id == claimed.stickerId }
        } catch (_: Exception) { null }
        val delivered = sticker?.let {
            try { commitSticker(it, floating = true) }
            catch (_: Exception) { false }
        } == true
        if (!delivered) {
            Toast.makeText(this, "WhatsApp no aceptó el sticker directo. No se copió nada.",
                Toast.LENGTH_LONG).show()
        }
        handoffHandler.postDelayed({
            returnToPreviousKeyboard(claimed.returnImeId, claimed.returnSubtype)
            StickerShortcutService.active()?.onHandoffFinished(claimed.token)
        }, 55L)
    }

    private fun returnToPreviousKeyboard(previousId: String,
        previousSubtype: InputMethodSubtype?) {
        // Do not restart Gboard if an IME handoff has already been rolled back.
        val current = Settings.Secure.getString(contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        if (current == previousId) return

        // Restore both IME and its selected language/layout when the previous
        // keyboard exposes a subtype (Android's official two-argument API).
        if (previousSubtype != null) {
            try {
                switchInputMethod(previousId, previousSubtype)
                return
            } catch (_: Exception) {
                // A keyboard may remove its subtype while Stickit is active.
            }
        }

        // The system tracks the last IME *and subtype*. Prefer this over
        // switching only by ID, which can reopen Gboard in its default English.
        try {
            if (switchToPreviousInputMethod()) {
                val restored = Settings.Secure.getString(contentResolver,
                    Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
                if (restored == previousId) return
            }
        } catch (_: Exception) { }

        // Last resort: always return control of typing to the prior keyboard.
        try {
            val manager = getSystemService(Context.INPUT_METHOD_SERVICE)
                as InputMethodManager
            if (manager.enabledInputMethodList.any { it.id == previousId }) {
                switchInputMethod(previousId)
            }
        } catch (_: Exception) { }
    }

    override fun onFinishInput() {
        directPreparation.cancel()
        inputSession++
        handoffViewHeightDp = null
        handoffScheduledToken = null
        if (activeService === this) activeService = null
        super.onFinishInput()
    }

    override fun onDestroy() {
        handoffHandler.removeCallbacksAndMessages(null)
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    private fun showSearchLabel() {
        searchLabel?.text =
            if (query.isEmpty()) "Buscar stickers"
            else "Buscar: $query"
    }

    private fun reload() {
        entries = try { store.all() } catch (_: Exception) { emptyList() }
        val word = query.trim()
        filtered = entries.asSequence()
            .filter { !favoritesOnly || it.favorite }
            .filter { word.isBlank() || it.matches(word) }
            .sortedWith(compareByDescending<Sticker> { it.favorite }
                .thenByDescending { it.lastUsed }.thenByDescending { it.uses })
            .take(240)
            .toList()
        showSearchLabel()
        adapter?.notifyDataSetChanged()
        val app = currentInputEditorInfo?.packageName.orEmpty()
        target?.text = when {
            app == "com.whatsapp" || app == "com.whatsapp.w4b" ->
                "${filtered.size} stickers · WebP original directo a WhatsApp"
            else -> "${filtered.size} stickers · toca para enviar al campo activo"
        }
    }

    /**
     * When Stickit is already the active IME, prepare new stickers off the
     * main thread. Never send into a different field after a chat/IME change.
     */
    private fun sendOrPrepare(sticker: Sticker, floating: Boolean = true): Boolean {
        val packageName = currentInputEditorInfo?.packageName ?: return false
        if (packageName !in setOf("com.whatsapp", "com.whatsapp.w4b")) return false
        val file = store.stickerFile(sticker)
        val ticket = directPreparation.begin(sticker.id) ?: return true
        if (StickerDirectWebp.ready(file) != null) {
            directPreparation.finish(ticket)
            val sent = commitSticker(sticker, floating)
            if (sent && !floating) reload()
            return sent
        }
        val session = inputSession
        Thread({
            val prepared = try { StickerDirectWebp.prepareForSend(this, file) }
                catch (_: Exception) { null }
            val reason = if (prepared == null) StickerDirectWebp.failureReason(file) else ""
            handoffHandler.post {
                if (!directPreparation.finish(ticket)) return@post
                val sameField = activeService === this && session == inputSession &&
                    currentInputEditorInfo?.packageName == packageName
                if (!sameField) {
                    Toast.makeText(this, "Cambió el chat. Toca el sticker de nuevo.",
                        Toast.LENGTH_LONG).show()
                } else if (prepared == null) {
                    Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
                } else if (!commitSticker(sticker, floating)) {
                    Toast.makeText(this, "WhatsApp no aceptó el sticker directo.",
                        Toast.LENGTH_LONG).show()
                } else if (!floating) reload()
            }
        }, "Stickit-Direct-Prepare").start()
        return true
    }

    private fun commitSticker(sticker: Sticker, floating: Boolean): Boolean {
        val connection = currentInputConnection ?: return false
        val editor = currentInputEditorInfo ?: return false
        val packageName = editor.packageName.orEmpty()
        if (packageName == this.packageName || packageName.isBlank()) return false
        val gif = store.stickerFile(sticker)
        // Original WhatsApp stickers use .source.webp; GIF and static image
        // imports use the losslessly retained source plus .send.webp cache.
        val originalWebp = StickerDirectWebp.ready(gif)
        val whatsapp = packageName == "com.whatsapp" ||
            packageName == "com.whatsapp.w4b"
        val supported = editor.contentMimeTypes.orEmpty()

        fun accepts(type: String): Boolean =
            supported.any { ClipDescription.compareMimeTypes(type, it) }

        val options = StickerDeliveryPolicy.formats(whatsapp,
            originalWebp?.isFile == true, gif.isFile,
            accepts(StickerDeliveryPolicy.WEBP), accepts(StickerDeliveryPolicy.GIF))
            .mapNotNull { type ->
                val file = if (type == StickerDeliveryPolicy.GIF) gif else originalWebp
                file?.let { it to type }
            }.toMutableList()
        if (whatsapp && originalWebp != null) {
            StickerDirectWebp.fallback(gif, originalWebp)?.let {
                options.add(it to StickerDeliveryPolicy.WHATSAPP_STICKER)
            }
        }

        for ((file, type) in options) {
            try {
                val uri = FileProvider.getUriForFile(this,
                    "${this.packageName}.fileprovider", file)
                val description = ClipDescription(sticker.name, arrayOf(type))
                val richContent = InputContentInfo(uri, description, null)
                val sent = connection.commitContent(richContent,
                    InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                    Bundle.EMPTY)
                if (sent) {
                    store.markUsed(sticker)
                    if (!floating) {
                        target?.text = if (type == "image/webp.wasticker")
                            "WebP animado enviado directamente como sticker"
                        else "GIF entregado al campo, sin usar el portapapeles"
                    }
                    return true
                }
            } catch (_: Exception) {
                // Try next advertised format instead of losing animation.
            }
        }
        if (!floating) {
            target?.text =
                "WhatsApp no aceptó el envío directo en este campo. Prueba otro chat."
        }
        return false
    }

    private inner class StickerGridAdapter : BaseAdapter() {
        override fun getCount(): Int = filtered.size
        override fun getItem(position: Int): Any = filtered[position]
        override fun getItemId(position: Int): Long = filtered[position].id

        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val tile = (recycled as? LinearLayout) ?: LinearLayout(this@StickitKeyboardService)
                .apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(5), dp(4), dp(5))
                    background = card(Color.WHITE)
                    val preview = ImageView(this@StickitKeyboardService).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    addView(preview, LinearLayout.LayoutParams(-1, dp(67)))
                    addView(text("", 10f), LinearLayout.LayoutParams(-1, dp(17)))
                }
            val sticker = filtered[position]
            val preview = tile.getChildAt(0) as ImageView
            (preview.drawable as? AnimatedImageDrawable)?.stop()
            preview.setImageDrawable(null)
            try {
                val image = StickerSendWebp.preview(store.stickerFile(sticker))
                preview.setImageDrawable(image)
                (image as? AnimatedImageDrawable)?.start()
            } catch (_: Exception) {}
            (tile.getChildAt(1) as TextView).apply {
                text = sticker.name
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            return tile
        }
    }
}
