package com.barccelo.stickit

/**
 * The editable GIF is a compatibility derivative, not necessarily the best
 * representation of the artwork. Never read an original over a user's edit.
 */
object StickerArtworkSource {
    enum class Kind { EDITED_GIF, ORIGINAL_WEBP, ORIGINAL_GIF, STORED_GIF }

    fun choose(edited: Boolean, hasWebp: Boolean, hasGif: Boolean): Kind = when {
        edited -> Kind.EDITED_GIF
        hasWebp -> Kind.ORIGINAL_WEBP
        hasGif -> Kind.ORIGINAL_GIF
        else -> Kind.STORED_GIF
    }
}
