package com.barccelo.stickit

/** Automatic WhatsApp sends must never degrade to a GIF/clipboard action. */
object StickerDeliveryPolicy {
    const val WHATSAPP_STICKER = "image/webp.wasticker"
    const val WEBP = "image/webp"
    const val GIF = "image/gif"

    fun formats(whatsapp: Boolean, hasWebp: Boolean, hasGif: Boolean,
        acceptsWebp: Boolean, acceptsGif: Boolean): List<String> {
        if (whatsapp) return if (hasWebp) listOf(WHATSAPP_STICKER) else emptyList()
        return buildList {
            if (hasWebp && acceptsWebp) add(WEBP)
            if (hasGif && acceptsGif) add(GIF)
        }
    }
}
