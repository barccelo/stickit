package com.barccelo.stickit

/** Only reorder the two named suggestion windows, never other app dialogs. */
object SuggestionLayerPolicy {
    const val STICKIT_TITLE = "Stickit suggestions"
    const val EXPANDA_TITLE = "Expanda suggestions"

    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun overlaps(other: Bounds): Boolean =
            left < other.right && right > other.left && top < other.bottom && bottom > other.top
    }

    data class Layer(val id: Int, val title: String, val layer: Int, val bounds: Bounds)

    fun expandaAbove(stickit: Layer?, windows: List<Layer>): Layer? {
        if (stickit == null || stickit.title != STICKIT_TITLE) return null
        return windows.filter {
            it.title == EXPANDA_TITLE && it.layer > stickit.layer && it.bounds.overlaps(stickit.bounds)
        }.maxByOrNull { it.layer }
    }
}
