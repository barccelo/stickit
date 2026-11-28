package com.barccelo.stickit

import android.graphics.Bitmap
import com.bumptech.glide.gifdecoder.GifDecoder
import com.bumptech.glide.gifdecoder.GifHeaderParser
import com.bumptech.glide.gifdecoder.StandardGifDecoder
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Normalize an imported GIF to one full-duration fallback GIF.
 * Source frame timestamps are preserved through safe 25 fps resampling, not
 * clipped to the first 2.4 s. Actual WhatsApp GIF presentation depends on
 * transport: sending an H.264 MP4 is a separate path.
 */
internal object GifImportNormalizer {
    internal class BitmapProvider : GifDecoder.BitmapProvider {
        override fun obtain(width: Int, height: Int, config: Bitmap.Config): Bitmap =
            Bitmap.createBitmap(width, height, config)

        override fun release(bitmap: Bitmap) {
            if (!bitmap.isRecycled) bitmap.recycle()
        }

        override fun obtainByteArray(size: Int): ByteArray = ByteArray(size)
        override fun release(bytes: ByteArray) = Unit
        override fun obtainIntArray(size: Int): IntArray = IntArray(size)
        override fun release(array: IntArray) = Unit
    }

    fun normalize(
        input: ByteArray,
        destination: File,
        squarePixels: (Bitmap) -> IntArray
    ) {
        val byteBuffer = ByteBuffer.wrap(input).asReadOnlyBuffer()
        val header = GifHeaderParser().setData(byteBuffer).parseHeader()
        require(header.numFrames > 0) { "El GIF no contiene fotogramas válidos" }

        val delaysCs = GifFrameTiming.delaysCentiseconds(input)
        require(delaysCs.size == header.numFrames) {
            "No se pudieron interpretar los tiempos del GIF"
        }
        // Do not clip longer imports. The source is preserved separately
        // so a video/MP4 export can bypass the GIF paste route entirely.
        val duration = GifFrameTiming.effectiveDurationMs(delaysCs)
        require(duration in 40..WebPFrameTiming.MAX_DURATION_MS) {
            "El GIF dura más de 30 segundos; no se recortará."
        }
        val timeline = GifFrameTiming.samples(duration, frameCap = 750).map {
            GifTimeline.Frame(it.timeMs.toLong() * 1000L, it.delayCentiseconds)
        }
        val sourceIndices = GifFrameTiming.sourceIndicesFor(delaysCs, timeline)
        val decoder = StandardGifDecoder(BitmapProvider(), header, ByteBuffer.wrap(input))
        try {
            var sampleCursor = 0
            FileOutputStream(destination).use { stream ->
                val writer = GifWriter(stream)
                for (frameIndex in 0..sourceIndices.last()) {
                    decoder.advance()
                    // Decode intermediate source frames too, because disposal
                    // and partial-frame overlays depend on previous frames.
                    val bitmap = decoder.nextFrame
                        ?: throw IllegalArgumentException("No se pudo decodificar un fotograma del GIF")
                    try {
                        if (sampleCursor < sourceIndices.size &&
                            sourceIndices[sampleCursor] == frameIndex) {
                            val pixels = squarePixels(bitmap)
                            while (sampleCursor < sourceIndices.size &&
                                sourceIndices[sampleCursor] == frameIndex) {
                                writer.frame(pixels, timeline[sampleCursor].delayCentiseconds)
                                sampleCursor++
                            }
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
                require(sampleCursor == timeline.size) {
                    "No se generaron todos los fotogramas del GIF"
                }
                writer.finish()
            }
        } finally {
            decoder.clear()
        }
    }
}
