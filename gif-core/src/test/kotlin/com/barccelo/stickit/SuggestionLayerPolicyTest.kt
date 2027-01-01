package com.barccelo.stickit

import org.junit.Assert.*
import org.junit.Test

class SuggestionLayerPolicyTest {
    private val bounds = SuggestionLayerPolicy.Bounds(0, 20, 200, 100)
    private val stickit = SuggestionLayerPolicy.Layer(1, SuggestionLayerPolicy.STICKIT_TITLE, 3, bounds)
    private val expanda = SuggestionLayerPolicy.Layer(2, SuggestionLayerPolicy.EXPANDA_TITLE, 4, bounds)

    @Test fun onlyRaisesWhenExpandaIsAboveAndOverlapping() {
        assertEquals(expanda, SuggestionLayerPolicy.expandaAbove(stickit, listOf(stickit, expanda)))
        assertNull(SuggestionLayerPolicy.expandaAbove(stickit, listOf(expanda.copy(layer = 2))))
        assertNull(SuggestionLayerPolicy.expandaAbove(stickit, listOf(
            expanda.copy(bounds = SuggestionLayerPolicy.Bounds(0, 101, 200, 150)))))
    }

    @Test fun neverRaisesOverOtherWindowsOrWithoutStickit() {
        assertNull(SuggestionLayerPolicy.expandaAbove(null, listOf(expanda)))
        assertNull(SuggestionLayerPolicy.expandaAbove(stickit, listOf(expanda.copy(title = "Expanda editor"))))
        assertNull(SuggestionLayerPolicy.expandaAbove(stickit.copy(title = "Other"), listOf(expanda)))
    }
}
