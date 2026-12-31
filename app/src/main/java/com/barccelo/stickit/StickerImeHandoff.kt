package com.barccelo.stickit

import android.os.SystemClock
import android.view.inputmethod.InputMethodSubtype

/** Result of handling a floating-picker tap. */
internal enum class DirectSendStart {
    STARTED, SERVICE_UNAVAILABLE, CHAT_NOT_FOUND, KEYBOARD_DISABLED,
    KEYBOARD_UNAVAILABLE, FILE_MISSING, HANDOFF_BUSY
}

/**
 * One-shot delivery requested by an explicit tap in the floating picker.
 *
 * The accessibility service changes to the already-enabled Stickit IME for
 * one content commit. That IME then returns to the precise keyboard that was
 * selected when the tap happened. No messages or typed text are retained.
 *
 * All callers are on the application's main thread; synchronization also
 * guards against asynchronous service lifecycle callbacks.
 */
internal object StickerImeHandoff {
    data class Request(
        val token: Long,
        val stickerId: Long,
        val targetPackage: String,
        val returnImeId: String,
        val keyboardHeightDp: Int,
        val returnSubtype: InputMethodSubtype?,
        val createdAtMs: Long
    )

    private const val MAX_AGE_MS = 5_000L
    private var serial = 0L
    private var pending: Request? = null

    @Synchronized
    fun start(stickerId: Long, targetPackage: String, returnImeId: String,
        keyboardHeightDp: Int, returnSubtype: InputMethodSubtype?): Request? {
        if (peek() != null) return null
        if (stickerId < 0 || returnImeId.isBlank() ||
            targetPackage !in setOf("com.whatsapp", "com.whatsapp.w4b")) return null
        return Request(++serial, stickerId, targetPackage, returnImeId,
            keyboardHeightDp.coerceIn(180, 430), returnSubtype,
            SystemClock.elapsedRealtime()).also { pending = it }
    }

    @Synchronized
    fun peek(): Request? {
        val request = pending ?: return null
        if (SystemClock.elapsedRealtime() - request.createdAtMs !in 0..MAX_AGE_MS) {
            pending = null
            return null
        }
        return request
    }

    @Synchronized
    fun claim(token: Long, targetPackage: String): Request? {
        val request = peek() ?: return null
        if (request.token != token || request.targetPackage != targetPackage) return null
        pending = null
        return request
    }

    @Synchronized
    fun cancel(token: Long): Request? {
        val request = pending ?: return null
        if (request.token != token) return null
        pending = null
        return request
    }
}
