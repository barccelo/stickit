package com.barccelo.stickit

import org.junit.Assert.assertEquals
import org.junit.Test
import com.barccelo.stickit.StickerArtworkSource.Kind

class StickerArtworkSourceTest {
    @Test fun originalWebpBypassesQuantizedGif() {
        assertEquals(Kind.ORIGINAL_WEBP, StickerArtworkSource.choose(false, true, true))
    }
    @Test fun originalGifIsNotReencoded() {
        assertEquals(Kind.ORIGINAL_GIF, StickerArtworkSource.choose(false, false, true))
    }
    @Test fun editsAlwaysWinOverOriginals() {
        assertEquals(Kind.EDITED_GIF, StickerArtworkSource.choose(true, true, true))
        assertEquals(Kind.EDITED_GIF, StickerArtworkSource.choose(true, false, false))
    }
    @Test fun oldBackupsRemainUsable() {
        assertEquals(Kind.STORED_GIF, StickerArtworkSource.choose(false, false, false))
    }
}
