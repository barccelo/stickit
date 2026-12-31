package com.barccelo.stickit

/** Inspect the encoded frame bitstreams, not just the outer VP8X header. */
object WebpAnimationInspector {
    data class Animation(val frames: Int, val durationMs: Long,
        val losslessFrames: Int, val lossyFrames: Int, val minFrameMs: Int)

    fun inspect(bytes: ByteArray): Animation? {
        fun tag(p: Int, s: String): Boolean = p >= 0 && p <= bytes.size - s.length &&
            s.indices.all { bytes[p + it].toInt() == s[it].code }
        fun u(p: Int) = bytes[p].toInt() and 255
        fun u24(p: Int) = u(p) or (u(p + 1) shl 8) or (u(p + 2) shl 16)
        fun u32(p: Int): Long = u(p).toLong() or (u(p + 1).toLong() shl 8) or
            (u(p + 2).toLong() shl 16) or (u(p + 3).toLong() shl 24)
        if (bytes.size < 12 || !tag(0, "RIFF") || !tag(8, "WEBP")) return null
        val limit = u32(4) + 8L
        if (limit !in 12L..bytes.size.toLong()) return null
        var p = 12
        var frames = 0
        var lossless = 0
        var lossy = 0
        var duration = 0L
        var minFrameMs = Int.MAX_VALUE
        while (p.toLong() + 8 <= limit) {
            val size = u32(p + 4)
            val end = p.toLong() + 8 + size
            val next = end + (size and 1)
            if (end > limit || next > limit) return null
            if (tag(p, "ANMF")) {
                if (size < 24) return null
                val start = p + 8
                val frameMs = u24(start + 12)
                duration += frameMs.toLong()
                minFrameMs = minOf(minFrameMs, frameMs)
                var q = start + 16
                var image = 0
                while (q.toLong() + 8 <= end) {
                    val subSize = u32(q + 4)
                    val subEnd = q.toLong() + 8 + subSize
                    val subNext = subEnd + (subSize and 1)
                    if (subEnd > end || subNext > end) return null
                    if (tag(q, "VP8L")) { lossless++; image++ }
                    if (tag(q, "VP8 ")) { lossy++; image++ }
                    q = subNext.toInt()
                }
                if (q.toLong() != end || image != 1) return null
                frames++
            }
            p = next.toInt()
        }
        if (p.toLong() != limit || frames < 2) return null
        return Animation(frames, duration, lossless, lossy, minFrameMs)
    }

    fun isLosslessSticker(bytes: ByteArray): Boolean {
        val animation = inspect(bytes) ?: return false
        return animation.durationMs in 16L..10_000L && animation.minFrameMs >= 8 &&
            animation.losslessFrames == animation.frames && animation.lossyFrames == 0
    }
}
