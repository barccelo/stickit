package com.barccelo.stickit

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import java.io.File
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.provider.Settings
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import java.lang.ref.WeakReference

/**
 * Optional keyboard shortcut detection, strictly limited to WhatsApp and
 * WhatsApp Business. It inspects only the transient suffix of an editable
 * field, never passwords, and never persists or transmits entered text.
 *
 * No key injection and no attempts to interact with Gboard internals.
 */
class StickerShortcutService : AccessibilityService() {
    companion object {
        private var activeRef: WeakReference<StickerShortcutService>? = null

        fun active(): StickerShortcutService? = activeRef?.get()

        fun isEnabled(context: Context): Boolean {
            val component = ComponentName(context, StickerShortcutService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabled.split(':').any {
                it.equals(component.flattenToString(), ignoreCase = true) ||
                    it.equals(component.flattenToShortString(), ignoreCase = true)
            }
        }
    }

    private lateinit var picker: StickerFloatingPicker
    private lateinit var store: StickerStore
    private var shortcutArmed = true
    private var quickInsertBlockedUntil = 0L
    private var lastChatPackage: String? = null
    private var lastChatObservedAt = 0L
    private val handoffHandler = Handler(Looper.getMainLooper())
    // Android does not consistently broadcast Home/Recents to third-party
    // overlays. Observe the already-authorized accessibility window state
    // only while Stickit's picker is actually visible.
    private val navigationHandler = Handler(Looper.getMainLooper())
    private val homePackages = setOf(
        "com.sec.android.app.launcher",
        "com.android.launcher3",
        "com.google.android.apps.nexuslauncher",
        "com.miui.home",
        "com.huawei.android.launcher"
    )
    private val navigationWatchdog = object : Runnable {
        override fun run() {
            if (!::picker.isInitialized ||
                (!picker.isOpen && !StickerOverlayEditor.isVisible())) return
            if (launcherIsForeground()) {
                closeFloatingWindows()
                return
            }
            navigationHandler.postDelayed(this, 250L)
        }
    }
    private fun watchNavigation() {
        navigationHandler.removeCallbacks(navigationWatchdog)
        navigationHandler.postDelayed(navigationWatchdog, 200L)
    }

    // An open editor may outlive the suggestion bar. Keep monitoring the
    // launcher/Recents while the editor is visible, even when picker is gone.
    fun watchEditorNavigation() = watchNavigation()

    // The suggestion bar deliberately remains NOT_FOCUSABLE so that Gboard and
    // WhatsApp retain input focus. The Back gesture therefore goes to WhatsApp
    // or to the IME, not to the overlay. When Back hides the keyboard, close
    // the suggestions in response to that visible IME window disappearing.
    private var suggestionSawIme = false
    private var suggestionImeGoneSince = 0L
    private fun imeWindowVisible(): Boolean = try {
        windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
    } catch (_: Exception) { false }

    private fun stopSuggestionWatch() {
        navigationHandler.removeCallbacks(suggestionWatchdog)
        suggestionSawIme = false
        suggestionImeGoneSince = 0L
    }

    private val suggestionWatchdog = object : Runnable {
        override fun run() {
            if (!::picker.isInitialized || !picker.hasSuggestions) {
                stopSuggestionWatch()
                return
            }
            if (launcherIsForeground()) {
                closeFloatingWindows()
                return
            }
            if (imeWindowVisible()) {
                suggestionSawIme = true
                suggestionImeGoneSince = 0L
            } else if (suggestionSawIme) {
                val now = android.os.SystemClock.uptimeMillis()
                if (suggestionImeGoneSince == 0L) {
                    suggestionImeGoneSince = now
                } else if (now - suggestionImeGoneSince >= 150L) {
                    picker.hideSuggestions()
                    stopSuggestionWatch()
                    return
                }
            }
            navigationHandler.postDelayed(this, 100L)
        }
    }

    private fun watchSuggestions() {
        navigationHandler.removeCallbacks(suggestionWatchdog)
        suggestionSawIme = imeWindowVisible()
        suggestionImeGoneSince = 0L
        navigationHandler.postDelayed(suggestionWatchdog, 100L)
    }
    private fun launcherIsForeground(): Boolean {
        if (rootInActiveWindow?.packageName?.toString() in homePackages) return true
        return try {
            windows.any { window ->
                window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    (window.isActive || window.isFocused) &&
                    window.root?.packageName?.toString() in homePackages
            }
        } catch (_: Exception) { false }
    }
    private fun closeFloatingWindows() {
        navigationHandler.removeCallbacks(navigationWatchdog)
        stopSuggestionWatch()
        picker.dismiss()
        StickerOverlayEditor.dismissExternal()
        OverlayService.dismissOpenPicker()
        lastChatPackage = null
        shortcutArmed = true
    }
    private var handoffSequence: Long? = null
    private var preparingSticker = false

    /**
     * The overlay may own accessibility focus after the picker opens.
     * Remember only the package of the last allowed chat (never its text).
     */
    fun currentChatPackage(): String? {
        val direct = rootInActiveWindow?.packageName?.toString()
            ?.takeIf { ShortcutSettings.isAllowedApp(it) }
        if (direct != null) return direct
        val age = android.os.SystemClock.elapsedRealtime() - lastChatObservedAt
        return lastChatPackage?.takeIf { age in 0..60_000L }
    }

    /**
     * Hand over exactly one animated WebP to WhatsApp while preserving Gboard.
     * No conversation picker. A successful request returns immediately; after
     * the overlay disappears, Accessibility's official keyboard controller
     * temporarily activates our IME to call commitContent on the same chat.
     *
     * Stickit must be enabled ONCE as an Android input method; it does not
     * have to be the default keyboard.
     */
    fun sendFromFloatingSticker(sticker: Sticker): Boolean {
        if (!::store.isInitialized) return false
        // A GIF or static-image import may not have .source.webp.
        // The one-tap IME path must work for every retained GIF.
        val file = store.stickerFile(sticker)
        if (!file.isFile) return false

        val target = currentChatPackage() ?: return false
        val sinceChat = android.os.SystemClock.elapsedRealtime() - lastChatObservedAt
        val currentTop = rootInActiveWindow?.packageName?.toString()
        if (!isChatWindowPresent(target) &&
            currentTop != target && sinceChat !in 0..4_000L) return false

        val previous = Settings.Secure.getString(contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        if (previous.isBlank()) return false

        val inputManager = getSystemService(Context.INPUT_METHOD_SERVICE)
            as InputMethodManager
        val ourMethod = inputManager.enabledInputMethodList.firstOrNull { candidate ->
            candidate.packageName == packageName &&
                candidate.serviceName == StickitKeyboardService::class.java.name
        }
        if (ourMethod == null) {
            Toast.makeText(this,
                "Habilita «Teclado Stickit» una sola vez en Ajustes; Gboard seguirá como principal",
                Toast.LENGTH_LONG).show()
            return false
        }
        if (previous == ourMethod.id) return false
        // Capture the currently selected Gboard/Samsung subtype BEFORE changing
        // IMEs. A plain switchInputMethod(previousId) can reset the language.
        @Suppress("DEPRECATION")
        val previousSubtype = try { inputManager.currentInputMethodSubtype }
            catch (_: Exception) { null }
        // Native WebP stickers are ready immediately. For imported GIFs
        // prepare a separate animated/static WebP first, on a worker.
        // Old library items are prepared on first use, not on the UI thread.
        if (StickerSendWebp.ready(file) == null) {
            if (preparingSticker) return false
            preparingSticker = true
            Thread({
                try { StickerSendWebp.prepare(this, file) }
                catch (_: Exception) { }
                handoffHandler.post {
                    preparingSticker = false
                    val selected = Settings.Secure.getString(contentResolver,
                        Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
                    if (selected == previous && isChatWindowPresent(target)) {
                        if (!beginHandoff(sticker.id, target, previous, ourMethod.id,
                                previousSubtype)) {
                            copyFallbackSticker(sticker.id, "No se pudo iniciar el envío")
                        }
                    } else {
                        copyFallbackSticker(sticker.id, "Cambió la conversación o el teclado")
                    }
                }
            }, "Stickit-Webp-Prepare").start()
            return true
        }
        return beginHandoff(sticker.id, target, previous, ourMethod.id,
            previousSubtype)
    }

    /** Maintain the current keyboard height so WhatsApp does not jump. */
    private fun keyboardHeightDp(): Int {
        return try {
            val rect = Rect()
            windows.firstOrNull {
                it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD
            }?.getBoundsInScreen(rect)
            if (rect.height() > 0)
                (rect.height() / resources.displayMetrics.density).toInt()
                    .coerceIn(180, 430)
            else 270
        } catch (_: Exception) { 270 }
    }

    private fun beginHandoff(id: Long, target: String,
        previous: String, ourId: String,
        previousSubtype: InputMethodSubtype?): Boolean {
        val request = StickerImeHandoff.start(
            id, target, previous, keyboardHeightDp(), previousSubtype)
            ?: return false
        handoffSequence = request.token

        // The picker closes synchronously after this returns. Wait until the
        // chat has recovered focus before switching input method.
        handoffHandler.postDelayed({
            if (StickerImeHandoff.peek()?.token != request.token) return@postDelayed
            if (currentChatPackage() != target ||
                (!isChatWindowPresent(target) &&
                    android.os.SystemClock.elapsedRealtime() -
                        lastChatObservedAt > 4_000L)) {
                failTemporarySend(request, "El chat perdió el foco")
                return@postDelayed
            }
            val changed = try {
                softKeyboardController.switchToInputMethod(ourId)
            } catch (_: Exception) {
                false
            }
            if (!changed) {
                failTemporarySend(request, "No se pudo activar el puente Stickit")
            }
        }, 75L)

        // A lost focus or an IME restart must never leave Stickit selected.
        handoffHandler.postDelayed({
            if (handoffSequence != request.token) return@postDelayed
            val waiting = StickerImeHandoff.cancel(request.token)
            if (waiting != null) {
                copyFallbackSticker(waiting.stickerId,
                    "El envío directo no respondió")
            }
            val selected = Settings.Secure.getString(contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
            if (selected == ourId) {
                try { softKeyboardController.switchToInputMethod(previous) }
                catch (_: Exception) {}
            }
            handoffSequence = null
        }, 4_300L)
        return true
    }

    private fun failTemporarySend(request: StickerImeHandoff.Request, note: String) {
        if (StickerImeHandoff.cancel(request.token) != null) {
            copyFallbackSticker(request.stickerId, note)
        }
        if (handoffSequence == request.token) handoffSequence = null
    }

    private fun copyFallbackSticker(id: Long, note: String) {
        try {
            store.all().firstOrNull { it.id == id }?.let {
                ClipboardBridge.copyGif(this, store.stickerFile(it))
            }
            Toast.makeText(this, "$note; GIF copiado como alternativa",
                Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(this, note, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * The floating panel is focusable and can remain open for a while.
     * Inspect all interactive windows rather than assuming the last typing
     * event was recent; WhatsApp may remain visible UNDER our picker.
     */
    private fun isChatWindowPresent(target: String): Boolean {
        if (rootInActiveWindow?.packageName?.toString() == target) return true
        return try {
            windows.any { window ->
                window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    window.root?.packageName?.toString() == target
            }
        } catch (_: Exception) { false }
    }

    private var catalogCache: List<Sticker> = emptyList()
    private var reloadAfter = 0L

    private fun catalog(): List<Sticker> {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now >= reloadAfter) {
            catalogCache = store.all()
            reloadAfter = now + 3000L
        }
        return catalogCache
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = StickerStore(this)
        picker = StickerFloatingPicker(
            this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, store
        )
        activeRef = WeakReference(this)
    }

    fun openPicker() {
        if (::picker.isInitialized) {
            picker.showPicker()
            watchNavigation()
        }
    }

    fun togglePicker() {
        if (!::picker.isInitialized) return
        if (picker.isOpen) {
            closePicker()
        } else {
            picker.showPicker()
            watchNavigation()
        }
    }

    fun closePicker() {
        navigationHandler.removeCallbacks(navigationWatchdog)
        if (::picker.isInitialized) picker.hidePicker()
    }

    /**
     * Remove only the exact trigger the user typed at the END of an editable
     * WhatsApp message. Never edit older text, a selection or other apps.
     */
    private fun removeTypedSuffix(editor: AccessibilityNodeInfo?, suffix: String,
        ignoreCase: Boolean = true, wordBoundary: Boolean = false): Boolean {
        if (suffix.isBlank() || editor == null) return false
        if (!ShortcutSettings.isAllowedApp(editor.packageName) ||
            !editor.isEditable || editor.isPassword || !editor.isFocused) return false
        val current = editor.text?.toString() ?: return false
        if (!current.endsWith(suffix, ignoreCase) ||
            editor.textSelectionStart != current.length ||
            editor.textSelectionEnd != current.length) return false
        val first = current.length - suffix.length
        if (wordBoundary && first > 0 && current[first - 1].isLetterOrDigit()) return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                current.dropLast(suffix.length))
        }
        return editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun removeSuggestion(suffix: String): Boolean =
        removeTypedSuffix(rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT),
            suffix, ignoreCase = true)

    /**
     * Match EXACTLY the same set of stickers as the live suggestion bar.
     * An exact registered tag wins over a partial prefix; otherwise a typed
     * word fragment can suggest multiple stickers.
     */
    private fun suggestionsFor(input: String, library: List<Sticker>):
        Pair<String, List<Sticker>>? {
        val labels = library.flatMap { it.tagList() }
        val exact = InputTriggerMatcher.exactLabel(input, labels)
        if (exact != null) {
            return exact to library.filter { sticker ->
                sticker.tagList().any { it.equals(exact, ignoreCase = true) }
            }
        }
        val suffix = input.takeLast(48)
        return InputTriggerMatcher.trailingCandidates(suffix).firstNotNullOfOrNull {
            candidate ->
            val matches = library.filter { sticker ->
                InputTriggerMatcher.matchesLabel(candidate, sticker.name) ||
                    sticker.tagList().any {
                        InputTriggerMatcher.matchesLabel(candidate, it)
                    }
            }
            if (matches.isEmpty()) null else candidate to matches
        }
    }

    /**
     * Explicit final punctuation is a one-shot click on a uniquely matched
     * sticker. Always delete the typed trigger+marker BEFORE committing media.
     * If accessibility cannot clear it, leave the message untouched and do
     * not insert anything.
     */
    private fun handleQuickInsert(source: AccessibilityNodeInfo,
        beforeCaret: String, library: List<Sticker>): Boolean {
        if (!ShortcutSettings.quickInsertEnabled(this)) return false
        val quick = InputTriggerMatcher.quickInsertSuffix(
            beforeCaret, ShortcutSettings.quickInsertMarkers(this)) ?: return false
        val selection = suggestionsFor(quick.messageBeforeMarker, library) ?: return false
        // The live selector may have exactly one matching sticker even when
        // the typed label is only a PREFIX of its saved name or tag.
        // The visual selector excludes missing/unreadable assets. Count only
        // the same sendable items so one VISIBLE sticker is always enough.
        val visible = selection.second.distinctBy { it.id }.filter { candidate ->
            val file = store.stickerFile(candidate)
            file.isFile && file.length() > 0L
        }
        val sticker = visible.singleOrNull() ?: return false
        val typed = InputTriggerMatcher.quickInsertTypedSuffix(
            quick.messageBeforeMarker, selection.first) ?: return false
        // Only delete precisely the text that the user really typed.
        if (!removeTypedSuffix(source, typed + quick.marker, wordBoundary = true))
            return false

        quickInsertBlockedUntil = android.os.SystemClock.elapsedRealtime() + 850L
        picker.hideSuggestions()
        stopSuggestionWatch()
        // Reuse the exact same WebP/IME handoff and clipboard fallback as a tap;
        // do not change the selected keyboard or the animation pipeline here.
        picker.sendQuickSticker(sticker)
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !::picker.isInitialized) return
        // Some Samsung builds do not deliver ACTION_OUTSIDE to accessibility
        // overlays. Treat a genuine click in WhatsApp as a fallback outside
        // tap without inspecting the clicked view's text or touching the IME.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            if (StickerOverlayEditor.isVisible() &&
                ShortcutSettings.isAllowedApp(event.packageName)) {
                // Fallback for Samsung builds that do not deliver ACTION_OUTSIDE.
                StickerOverlayEditor.dismissExternal()
            }
            if (picker.hasSuggestions && ShortcutSettings.isAllowedApp(event.packageName)) {
                picker.hideSuggestions()
                stopSuggestionWatch()
            }
            return
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            val target = event.packageName?.toString().orEmpty()
            val clazz = event.className?.toString().orEmpty()
            // Home/Recents can be hosted by One UI Home or the launcher.
            // Only treat SystemUI as overview if its class explicitly says
            // Recents/Overview; generic SystemUI keyboard/notification events
            // must not dismiss a still-active WhatsApp selector.
            val overview = target == "com.android.systemui" &&
                (clazz.contains("Recents", ignoreCase = true) ||
                    clazz.contains("Overview", ignoreCase = true))
            if (target in homePackages || launcherIsForeground() || overview) {
                closeFloatingWindows()
            } else if (picker.hasSuggestions &&
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                ShortcutSettings.isAllowedApp(event.packageName)) {
                // Back may navigate within WhatsApp without a hardware key
                // event, even when the IME was not shown. A new chat/window
                // state is no longer the same suggestion context.
                picker.hideSuggestions()
                stopSuggestionWatch()
            } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                val top = rootInActiveWindow?.packageName
                if (top != null && !ShortcutSettings.isAllowedApp(top) &&
                    top.toString() != packageName &&
                    target != "com.google.android.inputmethod.latin") {
                    picker.hideSuggestions()
                    shortcutArmed = true
                    if (target != packageName &&
                        target != "com.google.android.inputmethod.latin") {
                        lastChatPackage = null
                    }
                }
            }
            return
        }
        val textChanged = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
        val caretMoved =
            event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        if ((!textChanged && !caretMoved) ||
            !ShortcutSettings.isAllowedApp(event.packageName)) return

        lastChatPackage = event.packageName.toString()
        lastChatObservedAt = android.os.SystemClock.elapsedRealtime()

        // Selection notifications also follow normal typing. Hide only when
        // the caret genuinely moves INSIDE the message (or text is selected),
        // not when Android reports the new end-of-text cursor after typing.
        if (caretMoved) {
            val source = event.source
            val contents = source?.text?.toString().orEmpty()
            if (source == null || InputTriggerMatcher.suffixAtCursor(
                    contents, source.textSelectionStart,
                    source.textSelectionEnd) == null) {
                picker.hideSuggestions()
            }
            return
        }

        // Accessibility exposes the WHOLE message. Only use the suffix
        // when the caret is collapsed after the final character. In
        // "¿texto?" a cursor just after the initial ¿ must not trigger
        // the closing-question-mark label.
        if (event.isPassword) return
        val source = event.source ?: return
        if (!source.isEditable || source.isPassword) return
        val text = source.text?.toString() ?: return
        val beforeCaret = InputTriggerMatcher.suffixAtCursor(
            text, source.textSelectionStart, source.textSelectionEnd
        )
        if (beforeCaret == null) {
            picker.hideSuggestions()
            shortcutArmed = true
            return
        }
        val suffix = beforeCaret.takeLast(48)
        if (android.os.SystemClock.elapsedRealtime() < quickInsertBlockedUntil) {
            picker.hideSuggestions()
            return
        }

        val trigger = InputTriggerMatcher.shortcut(suffix, ShortcutSettings.phrases(this))
        if (trigger != null) {
            picker.hideSuggestions()
            if (shortcutArmed) {
                shortcutArmed = false
                // Do this while the WhatsApp edit field still owns focus:
                // showing a focusable overlay can move accessibility focus.
                removeTypedSuffix(source, trigger, wordBoundary = true)
                picker.showPicker()
                watchNavigation()
            }
            return
        }
        shortcutArmed = true

        val suggestionEnabled = ShortcutSettings.suggestionsEnabled(this)
        val quickEnabled = ShortcutSettings.quickInsertEnabled(this)
        if (!suggestionEnabled && !quickEnabled) {
            picker.hideSuggestions()
            return
        }
        val catalog = catalog()
        if (quickEnabled && handleQuickInsert(source, beforeCaret, catalog)) return
        if (!suggestionEnabled) {
            picker.hideSuggestions()
            return
        }
        // After a configured marker, keep the same live matches visible when
        // sending was not possible (multiple matches or an unsafe context).
        val marker = if (quickEnabled) InputTriggerMatcher.quickInsertSuffix(
            beforeCaret, ShortcutSettings.quickInsertMarkers(this)) else null
        val searchText = marker?.messageBeforeMarker ?: beforeCaret
        val chosen = suggestionsFor(searchText, catalog)
        if (chosen == null) {
            picker.hideSuggestions()
            return
        }
        val matches = chosen.second.sortedWith(
            compareByDescending<Sticker> { it.favorite }
                .thenByDescending { it.lastUsed }
                .thenByDescending { it.uses })
        val typedForRemoval = marker?.let {
            InputTriggerMatcher.quickInsertTypedSuffix(searchText, chosen.first)
                ?.plus(it.marker)
        } ?: chosen.first
        picker.showSuggestions(chosen.first, matches, typedForRemoval) {
            removeSuggestion(typedForRemoval)
        }
        if (picker.hasSuggestions) watchSuggestions()
    }

    override fun onInterrupt() {
        navigationHandler.removeCallbacks(navigationWatchdog)
        stopSuggestionWatch()
        if (::picker.isInitialized) picker.dismiss()
        StickerOverlayEditor.dismissExternal()
    }

    override fun onDestroy() {
        navigationHandler.removeCallbacks(navigationWatchdog)
        stopSuggestionWatch()
        handoffSequence?.let { StickerImeHandoff.cancel(it) }
        handoffHandler.removeCallbacksAndMessages(null)
        if (::picker.isInitialized) picker.dismiss()
        StickerOverlayEditor.dismissExternal()
        if (activeRef?.get() === this) activeRef = null
        super.onDestroy()
    }
}
