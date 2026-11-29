package com.barccelo.stickit

/**
 * Minimal RIFF/WebP canvas-header parser.
 *
 * WhatsApp's sticker MIME is only attempted with compliant 512×512 WebPs.
 * A GIF/image import may contain a perfectly valid WebP of arbitrary size;
 * passing it directly as image/webp.wasticker was rejected by WhatsApp.
 *
 * This parser reads at most the first 30 bytes; no native decoder or
 * potentially expensive bitmap allocation is needed when choosing a sticker.
 */
internal object WebpStickerHeader {
    data class Size(val width: Int, val height: Int)

    fun canvasSize(data: ByteArray): Size? {
        if (data.size < 30) return null
        fun tag(offset: Int, value: String): Boolean {
            for (i in value.indices) {
                if (data[offset + i].toInt() != value[i].code) return false
            }
            return true
        }
        if (!tag(0, "RIFF") || !tag(8, "WEBP")) return null
        fun u(at: Int): Int = data[at].toInt() and 0xff

        val size = when {
            tag(12, "VP8X") -> {
                // Extended WebP: 24-bit canvas dimensions minus one.
                val w = 1 + (u(24) or (u(25) shl 8) or (u(26) shl 16))
                val h = 1 + (u(27) or (u(28) shl 8) or (u(29) shl 16))
                Size(w, h)
            }
            tag(12, "VP8 ") -> {
                // Lossy simple frame: width and height in 14-bit header fields.
                if (u(23) != 0x9d || u(24) != 0x01 || u(25) != 0x2a)
                    return null
                Size((u(26) or (u(27) shl 8)) and 0x3fff,
                    (u(28) or (u(29) shl 8)) and 0x3fff)
            }
            tag(12, "VP8L") -> {
                // Lossless simple frame: five-byte signature and packed size.
                if (u(20) != 0x2f) return null
                val w = 1 + (u(21) or ((u(22) and 0x3f) shl 8))
                val h = 1 + ((u(22) shr 6) or (u(23) shl 2) or
                    ((u(24) and 0x0f) shl 10))
                Size(w, h)
            }
            else -> return null
        }
        return size.takeIf { it.width in 1..4096 && it.height in 1..4096 }
    }

    fun canSendAsSticker(firstBytes: ByteArray, byteCount: Long): Boolean =
        byteCount in 30L..500_000L &&
            canvasSize(firstBytes) == Size(512, 512)
}
