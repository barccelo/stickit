package com.barccelo.stickit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import com.aureusapps.android.webpandroid.encoder.WebPAnimEncoder
import com.aureusapps.android.webpandroid.encoder.WebPAnimEncoderOptions
import com.aureusapps.android.webpandroid.encoder.WebPConfig
import com.aureusapps.android.webpandroid.encoder.WebPMuxAnimParams
import com.aureusapps.android.webpandroid.encoder.WebPPreset
import com.bumptech.glide.gifdecoder.GifHeader
import com.bumptech.glide.gifdecoder.GifHeaderParser
import com.bumptech.glide.gifdecoder.StandardGifDecoder
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.min

/**
 * Creates a separate WebP for direct WhatsApp sticker input from an imported
 * GIF or static image, without changing the original GIF or its frame timing.
 * Uses the libwebp encoder already bundled for the WebP decoder.
 */
internal object StickerSendWebp {
    private const val SIDE = 512
    private const val MAX_WEBP_BYTES = 500_000L
    private const val MAX_STICKER_DURATION_MS = 10_000
    private const val MAX_SOURCE_BYTES = 20_000_000L

    /** Video sending path: preserve 512px and full RGB before WebP encoding. */
    @Synchronized
    fun prepareVideo(context: Context, uri: Uri, gif: File): File? {
        val retriever = android.media.MediaMetadataRetriever()
        val temporary = File(gif.parentFile,
            "${gif.nameWithoutExtension}.sending.pending.webp")
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(
                android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: return null
            if (duration !in 100L..MAX_STICKER_DURATION_MS.toLong()) return null
            // Prefer sharper encodings, then reduce quality/fps only to fit WhatsApp.
            for ((quality, frameCap) in listOf(85f to 110, 70f to 90,
                60f to 75, 45f to 55, 30f to 40)) {
                temporary.delete()
                try {
                    encodeVideo(context, retriever, duration.toInt(),
                        quality, frameCap, temporary)
                    if (isStickerCompatible(temporary))
                        return publish(temporary, cached(gif))
                } catch (_: Exception) { /* Next candidate. */ }
            }
            return null
        } finally {
            temporary.delete()
            retriever.release()
        }
    }

    private fun encodeVideo(
        context: Context,
        retriever: android.media.MediaMetadataRetriever,
        durationMs: Int,
        quality: Float,
        frameCap: Int,
        output: File
    ) {
        val samples = GifFrameTiming.samples(durationMs, frameCap = frameCap)
        val encoder = WebPAnimEncoder(context, SIDE, SIDE,
            WebPAnimEncoderOptions(minimizeSize = false, allowMixed = true,
                animParams = WebPMuxAnimParams(
                    backgroundColor = Color.TRANSPARENT, loopCount = 0)))
        try {
            encoder.configure(WebPConfig(
                lossless = WebPConfig.COMPRESSION_LOSSY,
                quality = quality, method = 3,
                alphaQuality = 90, threadLevel = 1),
                WebPPreset.WEBP_PRESET_PICTURE)
            var written = 0
            var previousFrame: Bitmap? = null
            try {
                for (sample in samples) {
                    val extracted = retriever.getFrameAtTime(
                        sample.timeMs.toLong() * 1000L,
                        android.media.MediaMetadataRetriever.OPTION_CLOSEST)
                    val frame = if (extracted != null) try {
                        square(extracted)
                    } finally { extracted.recycle() } else previousFrame
                    if (frame != null) {
                        encoder.addFrame(sample.timeMs.toLong(), frame)
                        if (frame !== previousFrame) {
                            previousFrame?.recycle()
                            previousFrame = frame
                        }
                        written++
                    }
                }
            } finally { previousFrame?.recycle() }
            check(written == samples.size && written > 0)
            encoder.assemble(durationMs.toLong(), Uri.fromFile(output))
        } finally { encoder.release() }
    }

    private fun sourceWebp(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.source.webp")
    private fun sourceGif(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.source.gif")
    private fun cached(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.send.webp")

    /**
     * A source WebP can be any dimensions/size (e.g. gallery imports).
     * WhatsApp's sticker MIME requires 512×512 and a small payload.
     * Keep original WhatsApp stickers byte-for-byte when they comply;
     * otherwise use the separately prepared and validated .send.webp.
     */
    fun ready(gif: File): File? {
        // v0.6.22–0.6.23 cached high-quality WebPs that some WhatsApp
        // versions reject at the input connection. Restore the proven
        // v0.6.21 encoder on first use, without touching the source GIF,
        // source WebP, sticker database, tags, or packages.
        val revision = File(gif.parentFile, "${gif.nameWithoutExtension}.send.rev")
        if (revision.isFile) {
            try {
                if (revision.readText().trim() == "high-fidelity-v2") {
                    cached(gif).delete()
                }
                revision.delete()
            } catch (_: Exception) { }
        }
        val original = sourceWebp(gif)
        if (isStickerCompatible(original)) return original
        val raw = sourceGif(gif).takeIf { it.isFile } ?: gif
        val output = cached(gif)
        return output.takeIf {
            it.lastModified() >= raw.lastModified() &&
                isStickerCompatible(it)
        }
    }

    private fun isStickerCompatible(file: File): Boolean {
        if (!file.isFile || file.length() !in 30L..MAX_WEBP_BYTES) return false
        return try {
            val signature = ByteArray(30)
            file.inputStream().use { input ->
                if (input.read(signature) != signature.size) return false
            }
            WebpStickerHeader.canSendAsSticker(signature, file.length())
        } catch (_: Exception) {
            false
        }
    }

    /** Run on an import/background worker, never on the WhatsApp UI thread. */
    @Synchronized
    fun prepare(context: Context, gif: File): File? {
        ready(gif)?.let { return it }
        if (!gif.isFile || gif.length() !in 30L..MAX_SOURCE_BYTES) return null
        val source = sourceGif(gif).takeIf { it.isFile } ?: gif
        if (source.length() !in 30L..MAX_SOURCE_BYTES) return null

        val bytes = source.readBytes()
        val header = GifHeaderParser().setData(ByteBuffer.wrap(bytes)).parseHeader()
        if (header.numFrames !in 1..900) return null
        val delays = GifFrameTiming.delaysCentiseconds(bytes)
        if (delays.size != header.numFrames) return null
        val durationMs = GifFrameTiming.effectiveDurationMs(delays)
        // WhatsApp's animated-sticker limit: do not cut or accelerate a long
        // GIF. The caller can send it as image/gif via commitContent instead.
        if (durationMs > MAX_STICKER_DURATION_MS) return null

        val final = cached(gif)
        val temporary = File(gif.parentFile,
            "${gif.nameWithoutExtension}.sending.pending.webp")
        try {
            // Legacy still imports are represented as two identical GIF
            // frames. Detect that and make a true static WebP.
            val isStatic = File(gif.parentFile,
                "${gif.nameWithoutExtension}.still").isFile ||
                header.numFrames == 1 ||
                (header.numFrames == 2 && firstTwoIdentical(bytes, header))
            if (isStatic) {
                val bitmap = firstFrame(bytes, header) ?: return null
                try {
                    val square = square(bitmap)
                    try {
                        // WhatsApp limits static stickers to 100 KB, not
                        // the 500 KB allowed for animated WebPs.
                        for (quality in listOf(85, 65, 45, 25, 12)) {
                            temporary.delete()
                            temporary.outputStream().use { stream ->
                                check(square.compress(Bitmap.CompressFormat.WEBP_LOSSY,
                                    quality, stream))
                            }
                            if (isStickerCompatible(temporary))
                                return publish(temporary, final)
                        }
                    } finally { square.recycle() }
                } finally { bitmap.recycle() }
                return null
            }

            for ((quality, frameCap) in listOf(65f to 110, 45f to 75, 30f to 46)) {
                temporary.delete()
                try {
                    encodeAnimated(context, bytes, header, delays, durationMs,
                        quality, frameCap, temporary)
                    if (isStickerCompatible(temporary))
                        return publish(temporary, final)
                } catch (_: Exception) { }
            }
            return null
        } finally { temporary.delete() }
    }

    private fun publish(temp: File, output: File): File {
        try {
            Files.move(temp.toPath(), output.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), output.toPath(),
                StandardCopyOption.REPLACE_EXISTING)
        }
        return output
    }

    private fun decoder(bytes: ByteArray, header: GifHeader): StandardGifDecoder =
        StandardGifDecoder(GifImportNormalizer.BitmapProvider(), header,
            ByteBuffer.wrap(bytes))

    private fun firstFrame(bytes: ByteArray, header: GifHeader): Bitmap? {
        val decoder = decoder(bytes, header)
        return try {
            decoder.advance()
            decoder.nextFrame?.copy(Bitmap.Config.ARGB_8888, false)
        } finally { decoder.clear() }
    }

    private fun firstTwoIdentical(bytes: ByteArray, header: GifHeader): Boolean {
        val decoder = decoder(bytes, header)
        return try {
            decoder.advance()
            val first = decoder.nextFrame ?: return false
            decoder.advance()
            val second = decoder.nextFrame ?: return false
            first.sameAs(second)
        } catch (_: Exception) { false }
        finally { decoder.clear() }
    }

    private fun encodeAnimated(context: Context, bytes: ByteArray,
        header: GifHeader, delays: List<Int>, durationMs: Int,
        quality: Float, frameCap: Int, output: File) {
        val samples = GifFrameTiming.samples(durationMs, frameCap = frameCap)
        val selection = GifFrameTiming.sourceIndicesFor(delays,
            samples.map {
                GifTimeline.Frame(it.timeMs.toLong() * 1000L,
                    it.delayCentiseconds)
            })
        val reader = decoder(bytes, header)
        val encoder = WebPAnimEncoder(context, SIDE, SIDE,
            WebPAnimEncoderOptions(minimizeSize = false, allowMixed = true,
                animParams = WebPMuxAnimParams(
                    backgroundColor = Color.TRANSPARENT, loopCount = 0)))
        try {
            encoder.configure(WebPConfig(
                lossless = WebPConfig.COMPRESSION_LOSSY,
                quality = quality, method = 3,
                alphaQuality = 90, threadLevel = 1),
                WebPPreset.WEBP_PRESET_PICTURE)
            var outputIndex = 0
            for (inputIndex in 0..selection.last()) {
                reader.advance()
                val bitmap = reader.nextFrame
                    ?: error("No se pudo leer un fotograma GIF")
                try {
                    if (outputIndex < selection.size &&
                        selection[outputIndex] == inputIndex) {
                        val frame = square(bitmap)
                        try {
                            while (outputIndex < selection.size &&
                                selection[outputIndex] == inputIndex) {
                                encoder.addFrame(
                                    samples[outputIndex].timeMs.toLong(), frame)
                                outputIndex++
                            }
                        } finally { frame.recycle() }
                    }
                } finally { if (!bitmap.isRecycled) bitmap.recycle() }
            }
            check(outputIndex == selection.size)
            encoder.assemble(durationMs.toLong(), Uri.fromFile(output))
        } finally {
            encoder.release()
            reader.clear()
        }
    }

    private fun square(original: Bitmap): Bitmap {
        val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT,
            android.graphics.PorterDuff.Mode.CLEAR)
        val scale = min(SIDE.toFloat() / original.width,
            SIDE.toFloat() / original.height)
        val width = original.width * scale
        val height = original.height * scale
        canvas.drawBitmap(original,
            Rect(0, 0, original.width, original.height),
            RectF((SIDE - width) / 2f, (SIDE - height) / 2f,
                (SIDE + width) / 2f, (SIDE + height) / 2f),
            Paint(Paint.FILTER_BITMAP_FLAG))
        return bitmap
    }
}
