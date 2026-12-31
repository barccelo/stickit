package com.barccelo.stickit

/** Coalesce repeated taps and prevent an obsolete background job from
 * sending after the user has chosen a different sticker. Main-thread only. */
class StickerPreparationGate {
    data class Ticket(val stickerId: Long, val generation: Long)
    private var generation = 0L
    private var pending: Ticket? = null

    fun begin(stickerId: Long): Ticket? {
        if (pending?.stickerId == stickerId) return null
        return Ticket(stickerId, ++generation).also { pending = it }
    }
    fun isCurrent(ticket: Ticket) = pending == ticket
    fun finish(ticket: Ticket): Boolean {
        if (!isCurrent(ticket)) return false
        pending = null
        return true
    }
    fun cancel() { generation++; pending = null }
}
