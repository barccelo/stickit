package com.barccelo.stickit

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class WebpAnimationInspectorTest {
    private fun animation(vararg codecs: String): ByteArray {
        fun le(n: Int) = byteArrayOf(n.toByte(), (n ushr 8).toByte(),
            (n ushr 16).toByte(), (n ushr 24).toByte())
        fun chunk(tag: String, data: ByteArray): ByteArray =
            tag.toByteArray(Charsets.US_ASCII) + le(data.size) + data +
                if (data.size % 2 != 0) byteArrayOf(0) else byteArrayOf()
        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray())
        codecs.forEach {
            val header = ByteArray(16)
            header[12] = 40
            body.write(chunk("ANMF", header + chunk(it, byteArrayOf(1, 2, 3))))
        }
        return "RIFF".toByteArray() + le(body.size()) + body.toByteArray()
    }
    @Test fun detectsActualFrameEncoding() {
        val bytes = animation("VP8L", "VP8L")
        assertEquals(WebpAnimationInspector.Animation(2, 80, 2, 0, 40),
            WebpAnimationInspector.inspect(bytes))
        assertTrue(WebpAnimationInspector.isLosslessSticker(bytes))
        assertFalse(WebpAnimationInspector.isLosslessSticker(animation("VP8L", "VP8 ")))
    }
    @Test fun rejectsTruncatedOrSingleFrameFiles() {
        val bytes = animation("VP8L", "VP8L")
        assertNull(WebpAnimationInspector.inspect(bytes.copyOf(bytes.size - 1)))
        assertNull(WebpAnimationInspector.inspect(animation("VP8L")))
        assertNull(WebpAnimationInspector.inspect(ByteArray(12)))
    }

    @Test fun readsRealLibwebpAnimations() {
        val lossless = java.util.Base64.getDecoder().decode(
            "UklGRu4AAABXRUJQVlA4WAoAAAASAAAADwAADwAAQU5JTQYAAAAAAAAAAABBTk1GNgAAAAAAAAAAAA8AAA8AACgAAAJWUDhMHgAAAC8PwAMADzAUV1i/B8/8RxoEAoQT/6E0RPR/AkjXB0FOTUY+AAAAAAAAAgAABwAABQAAKAAAAFZQOEwmAAAALwdAARAXMBRiwWR3/pZJCARSHMkkz3/A6kEsmFDM/400hoj+hw5BTk1GPgAAAAEAAAIAAAgAAAUAACgAAABWUDhMJgAAAC8IQAEQFzAUYsFkd/6WSQgEUhzJJM9/wOpBQEKUjQZ660JE/8NY")
        val lossy = java.util.Base64.getDecoder().decode(
            "UklGRlwBAABXRUJQVlA4WAoAAAACAAAADwAADwAAQU5JTQYAAAAAAAAAAABBTk1GcAAAAAAAAAAAAA8AAA8AACgAAAJWUDggWAAAAPABAJ0BKhAAEAABABwlsAJ0LQzBrpAwAAD+/zoKMe7f5iv17pIPgN/1ID/fy0kUJujxQITS4zpOf/jt/8XPkF/n/z/9n7+p/g14MiH+CP8PUX5/i4BMVABBTk1GWAAAAAAAAAIAAAcAAAUAACgAAABWUDggQAAAALQBAJ0BKggABgAAABwlqAJ0AQ7+AuwA/v6q+JX9e8kI4tH+/90E/8oNn3/+Df//1dt//dtP/KDZ9//g3/9WUABBTk1GWAAAAAEAAAIAAAgAAAUAACgAAABWUDggQAAAAHQBAJ0BKgkABgAAABwlqAJ0AUAAAP7193/+RL//5Jv/yHL6/pT/2HX/mpEf6E///q7b/+w6/81Ij/Qn/+rKAAA=")
        assertTrue(WebpAnimationInspector.isLosslessSticker(lossless))
        assertFalse(WebpAnimationInspector.isLosslessSticker(lossy))
        assertEquals(3, WebpAnimationInspector.inspect(lossless)?.frames)
        assertEquals(3, WebpAnimationInspector.inspect(lossy)?.lossyFrames)
    }
}
