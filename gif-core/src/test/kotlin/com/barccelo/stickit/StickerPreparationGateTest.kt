package com.barccelo.stickit

import org.junit.Assert.*
import org.junit.Test

class StickerPreparationGateTest {
    @Test fun repeatedTapDoesNotDuplicateSend() {
        val gate = StickerPreparationGate()
        val first = gate.begin(7)!!
        assertNull(gate.begin(7))
        assertTrue(gate.isCurrent(first))
        assertTrue(gate.finish(first))
        assertFalse(gate.finish(first))
    }
    @Test fun changingSelectionCannotSendTheOldSticker() {
        val gate = StickerPreparationGate()
        val old = gate.begin(1)!!
        val current = gate.begin(2)!!
        assertFalse(gate.finish(old))
        assertTrue(gate.isCurrent(current))
        gate.cancel()
        assertFalse(gate.finish(current))
    }
}
