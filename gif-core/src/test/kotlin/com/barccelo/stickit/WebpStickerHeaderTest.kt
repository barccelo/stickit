package com.barccelo.stickit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebpStickerHeaderTest {
    private fun baseline(fourcc: String): ByteArray =
        ByteArray(32).also {
            "RIFF".toByteArray().copyInto(it, 0)
            "WEBP".toByteArray().copyInto(it, 8)
            fourcc.toByteArray().copyInto(it, 12)
        }

    @Test fun extended512IsCompatible() {
        val h = baseline("VP8X")
        h[24] = 0xff.toByte()
        h[25] = 0x01
        h[27] = 0xff.toByte()
        h[28] = 0x01
        assertEquals(WebpStickerHeader.Size(512, 512),
            WebpStickerHeader.canvasSize(h))
        // Static WebPs have a stricter 100 KB WhatsApp limit.
        assertTrue(WebpStickerHeader.canSendAsSticker(h, 100_000))
        assertFalse(WebpStickerHeader.canSendAsSticker(h, 100_001))
        // A VP8X animation has a 500 KB allowance.
        h[20] = 0x02
        assertTrue(WebpStickerHeader.canSendAsSticker(h, 450_000))
        assertTrue(WebpStickerHeader.canSendAsSticker(h, 500_000))
        assertFalse(WebpStickerHeader.canSendAsSticker(h, 500_001))
    }

    @Test fun rejectsOriginalStickerWithNonstandardDimensions() {
        val h = baseline("VP8X")
        h[24] = 0xff.toByte()
        h[25] = 0x00
        h[27] = 0xff.toByte()
        h[28] = 0x00
        assertEquals(WebpStickerHeader.Size(256, 256),
            WebpStickerHeader.canvasSize(h))
        assertFalse(WebpStickerHeader.canSendAsSticker(h, 110_000))
    }

    @Test fun readsLossyWebp512() {
        val h = baseline("VP8 ")
        h[23] = 0x9d.toByte()
        h[24] = 0x01
        h[25] = 0x2a
        h[27] = 0x02
        h[29] = 0x02
        assertEquals(WebpStickerHeader.Size(512, 512),
            WebpStickerHeader.canvasSize(h))
    }

    @Test fun readsLosslessWebp512() {
        val h = baseline("VP8L")
        h[20] = 0x2f
        h[21] = 0xff.toByte()
        h[22] = 0xc1.toByte()
        h[23] = 0x7f
        h[24] = 0x00
        // 512x512: packed width=511 (ff 01), height=511 (c0 7f)
        assertEquals(WebpStickerHeader.Size(512, 512),
            WebpStickerHeader.canvasSize(h))
    }

    @Test fun malformedAndOversizedFilesNotEligible() {
        assertNull(WebpStickerHeader.canvasSize(ByteArray(8)))
        assertFalse(WebpStickerHeader.canSendAsSticker(ByteArray(8), 1024))
        val wrongRiff = baseline("VP8X")
        assertNull(WebpStickerHeader.canvasSize(wrongRiff.apply { this[0] = 0 }))
    }
}
