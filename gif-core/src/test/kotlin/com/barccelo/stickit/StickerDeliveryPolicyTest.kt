package com.barccelo.stickit

import org.junit.Assert.assertEquals
import org.junit.Test

class StickerDeliveryPolicyTest {
    @Test fun whatsappOnlyReceivesNativeStickerEvenWhenGifIsAccepted() {
        assertEquals(listOf(StickerDeliveryPolicy.WHATSAPP_STICKER),
            StickerDeliveryPolicy.formats(true, true, true, true, true))
    }
    @Test fun missingNativeStickerDoesNotFallBackToGif() {
        assertEquals(emptyList<String>(),
            StickerDeliveryPolicy.formats(true, false, true, true, true))
    }
    @Test fun otherEditorsUseOnlyAdvertisedFormats() {
        assertEquals(listOf(StickerDeliveryPolicy.GIF),
            StickerDeliveryPolicy.formats(false, true, true, false, true))
        assertEquals(emptyList<String>(),
            StickerDeliveryPolicy.formats(false, true, true, false, false))
    }
}
