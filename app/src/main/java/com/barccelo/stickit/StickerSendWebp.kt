package com.barccelo.stickit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import com.aureusapps.android.webpandroid.decoder.WebPDecoder
import com.aureusapps.android.webpandroid.encoder.WebPAnimEncoder
import com.aureusapps.android.webpandroid.encoder.WebPAnimEncoderOptions
import com.aureusapps.android.webpandroid.encoder.WebPConfig
import com.aureusapps.android.webpandroid.encoder.WebPMuxAnimParams
import com.aureusapps.android.webpandroid.encoder.WebPPreset
import com.bumptech.glide.gifdecoder.GifHeader
import com.bumptech.glide.gifdecoder.GifHeaderParser
import com.bumptech.glide.gifdecoder.StandardGifDecoder
import androidx.core.content.FileProvider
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
    private const val CACHE_REVISION = "source-fidelity-v1"
    private const val VIDEO_REVISION = "video-original-v1"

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
            // Start with lossless RGB; only lower quality to meet the sticker
            // size limit. Keep the existing frame schedule and compatible
            // encoder settings as the final fallback.
            for ((quality, frameCap, lossless) in listOf(
                Triple(100f, 110, true), Triple(95f, 110, false),
                Triple(90f, 110, false), Triple(85f, 110, false),
                Triple(70f, 90, false), Triple(60f, 75, false),
                Triple(45f, 55, false), Triple(30f, 40, false))) {
                temporary.delete()
                try {
                    encodeVideo(context, retriever, duration.toInt(),
                        quality, frameCap, temporary, lossless)
                    if (isStickerCompatible(temporary))
                        return publish(temporary, cached(gif), VIDEO_REVISION)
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
        output: File,
        lossless: Boolean = false
    ) {
        val samples = GifFrameTiming.samples(durationMs, frameCap = frameCap)
        val encoder = WebPAnimEncoder(context, SIDE, SIDE,
            WebPAnimEncoderOptions(minimizeSize = false, allowMixed = !lossless,
                animParams = WebPMuxAnimParams(
                    backgroundColor = Color.TRANSPARENT, loopCount = 0)))
        try {
            configureEncoder(encoder, quality, lossless)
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

    private fun edited(gif: File): Boolean =
        File(gif.parentFile, "${gif.nameWithoutExtension}.unedited.gif").isFile

    private fun artworkKind(gif: File): StickerArtworkSource.Kind =
        StickerArtworkSource.choose(edited(gif), sourceWebp(gif).isFile,
            sourceGif(gif).isFile)

    /** Prefer the exact animated GIF when the user imported a GIF. It is
     * already a valid GIF: do not round-trip it through 256-color GIFs or a
     * lossy WebP merely to send it. An edit always takes precedence. */
    fun directGif(gif: File): File? {
        if (File(gif.parentFile, "${gif.nameWithoutExtension}.still").isFile) return null
        return when (artworkKind(gif)) {
            StickerArtworkSource.Kind.EDITED_GIF -> gif.takeIf { it.isFile }
            StickerArtworkSource.Kind.ORIGINAL_GIF -> sourceGif(gif)
            else -> null
        }
    }

    /** Preview the retained original instead of the quantized GIF derivative.
     * The editor's current pixels must remain visible after a visual edit. */
    fun visualSource(gif: File): File = when (artworkKind(gif)) {
        StickerArtworkSource.Kind.ORIGINAL_WEBP -> sourceWebp(gif)
        StickerArtworkSource.Kind.ORIGINAL_GIF -> sourceGif(gif)
        StickerArtworkSource.Kind.STORED_GIF -> {
            // Video imports have a higher-resolution WebP made directly from
            // the video. Do not preview their 256px indexed GIF derivative.
            val videoCache = try {
                revisionFile(gif).readText().trim() == VIDEO_REVISION
            } catch (_: Exception) { false }
            if (videoCache && isStickerCompatible(cached(gif))) cached(gif) else gif
        }
        else -> gif
    }

    /** Bound preview decoding without first converting the artwork to GIF. */
    fun preview(gif: File): android.graphics.drawable.Drawable {
        val source = visualSource(gif)
        return ImageDecoder.decodeDrawable(ImageDecoder.createSource(source)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val largest = maxOf(w, h)
            if (largest > SIDE) {
                decoder.setTargetSize((w.toLong() * SIDE / largest).toInt().coerceAtLeast(1),
                    (h.toLong() * SIDE / largest).toInt().coerceAtLeast(1))
            }
        }
    }

    private fun revisionFile(gif: File) =
        File(gif.parentFile, "${gif.nameWithoutExtension}.send.rev")

    private fun undoWebp(gif: File) =
        File(gif.parentFile, "${gif.nameWithoutExtension}.unedited.webp")

    /** A video import may have no retained source except its high-resolution
     * send WebP. Preserve that representation before editing the GIF. */
    fun preserveForUndo(gif: File) {
        if (sourceWebp(gif).isFile || sourceGif(gif).isFile) return
        val send = cached(gif)
        val backup = undoWebp(gif)
        if (isStickerCompatible(send) && !backup.exists()) send.copyTo(backup)
    }

    /** Invalidate only derived send files after an actual artwork change. */
    fun invalidate(gif: File) {
        StickerDirectWebp.invalidate(gif)
        cached(gif).delete()
        revisionFile(gif).delete()
    }

    fun restoreAfterUndo(gif: File) {
        invalidate(gif)
        val backup = undoWebp(gif)
        if (isStickerCompatible(backup)) publish(backup, cached(gif), VIDEO_REVISION)
    }

    /** A compliant original WebP is always passed through byte-for-byte.
     * Otherwise use only a fresh, versioned send cache for retained originals.
     * Old video-only caches have no original to rebuild from, so keep them. */
    fun ready(gif: File): File? {
        val kind = artworkKind(gif)
        if (kind == StickerArtworkSource.Kind.ORIGINAL_WEBP) {
            val original = sourceWebp(gif)
            if (isStickerCompatible(original)) return original
        }
        val output = cached(gif)
        val needsRevision = kind != StickerArtworkSource.Kind.STORED_GIF
        val revisionOk = !needsRevision || try {
            revisionFile(gif).readText().trim() == CACHE_REVISION
        } catch (_: Exception) { false }
        val newestSource = maxOf(gif.lastModified(), visualSource(gif).lastModified())
        return output.takeIf {
            revisionOk && it.lastModified() >= newestSource && isStickerCompatible(it)
        }
    }

    private fun configureEncoder(encoder: WebPAnimEncoder, quality: Float,
        lossless: Boolean) {
        // Use the previously compatible mux/encoder settings. Disable mixed
        // compression for the lossless attempt: otherwise libwebp may choose
        // a lossy frame even when lossless was requested.
        encoder.configure(WebPConfig(
            lossless = if (lossless) WebPConfig.COMPRESSION_LOSSLESS
                else WebPConfig.COMPRESSION_LOSSY,
            quality = quality, method = 3, alphaQuality = 100,
            threadLevel = 1, nearLossless = 100),
            WebPPreset.WEBP_PRESET_PICTURE)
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
        if (artworkKind(gif) == StickerArtworkSource.Kind.ORIGINAL_WEBP) {
            return prepareOriginalWebp(context, gif)
        }
        // Never replace a visual edit with the unedited original.
        val source = if (edited(gif)) gif else sourceGif(gif).takeIf { it.isFile } ?: gif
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

            for ((quality, frameCap, lossless) in listOf(
                Triple(100f, 110, true), Triple(95f, 110, false),
                Triple(90f, 110, false), Triple(85f, 110, false),
                Triple(75f, 110, false), Triple(65f, 110, false),
                Triple(45f, 75, false), Triple(30f, 46, false))) {
                temporary.delete()
                try {
                    encodeAnimated(context, bytes, header, delays, durationMs,
                        quality, frameCap, temporary, lossless)
                    if (isStickerCompatible(temporary))
                        return publish(temporary, final)
                } catch (_: Exception) { }
            }
            return null
        } finally { temporary.delete() }
    }

    private fun publish(temp: File, output: File,
        revision: String = CACHE_REVISION): File {
        try {
            Files.move(temp.toPath(), output.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), output.toPath(),
                StandardCopyOption.REPLACE_EXISTING)
        }
        File(output.parentFile, "${output.nameWithoutExtension}.rev")
            .writeText(revision)
        return output
    }

    /** Resize directly from the retained WebP's composited ARGB frames.
     * Going through the 256px indexed GIF introduces a second quantization
     * and loses details and alpha before WebP encoding. */
    private fun prepareOriginalWebp(context: Context, gif: File): File? {
        val source = sourceWebp(gif)
        if (source.length() !in 30L..MAX_SOURCE_BYTES) return null
        val still = File(gif.parentFile, "${gif.nameWithoutExtension}.still").isFile
        val temporary = File(gif.parentFile,
            "${gif.nameWithoutExtension}.sending.pending.webp")
        try {
            for ((quality, lossless) in listOf(
                100f to true, 95f to false, 90f to false,
                85f to false, 75f to false, 65f to false,
                45f to false, 30f to false)) {
                temporary.delete()
                try {
                    if (still) {
                        val original = BitmapFactory.decodeFile(source.absolutePath) ?: return null
                        try {
                            val frame = square(original)
                            try {
                                temporary.outputStream().use { stream ->
                                    val format = if (lossless) Bitmap.CompressFormat.WEBP_LOSSLESS
                                        else Bitmap.CompressFormat.WEBP_LOSSY
                                    check(frame.compress(format, quality.toInt(), stream))
                                }
                            } finally { frame.recycle() }
                        } finally { original.recycle() }
                    } else {
                        encodeOriginalWebp(context, source, quality, lossless, temporary)
                    }
                    if (isStickerCompatible(temporary))
                        return publish(temporary, cached(gif))
                } catch (_: Exception) { /* Try the next compatible profile. */ }
            }
            return null
        } finally { temporary.delete() }
    }

    private fun encodeOriginalWebp(context: Context, source: File,
        quality: Float, lossless: Boolean, output: File) {
        val decoder = WebPDecoder(context)
        try {
            decoder.setDataSource(FileProvider.getUriForFile(context,
                "${context.packageName}.fileprovider", source))
            val info = decoder.decodeInfo()
            require(info.width in 1..4096 && info.height in 1..4096)
            val encoder = WebPAnimEncoder(context, SIDE, SIDE,
                WebPAnimEncoderOptions(minimizeSize = false, allowMixed = !lossless,
                    animParams = WebPMuxAnimParams(
                        backgroundColor = Color.TRANSPARENT, loopCount = 0)))
            try {
                configureEncoder(encoder, quality, lossless)
                var endMs = 0L
                var frames = 0
                while (decoder.hasNextFrame()) {
                    require(++frames <= WebPFrameTiming.MAX_SOURCE_FRAMES)
                    val decoded = decoder.decodeNextFrame()
                    // The native decoder owns and reuses this bitmap. Never
                    // recycle it; only recycle the independent square copy.
                    val bitmap = requireNotNull(decoded.frame)
                    val nextEnd = decoded.timestamp.toLong()
                    require(nextEnd >= endMs && nextEnd <= MAX_STICKER_DURATION_MS)
                    if (nextEnd > endMs) {
                        val frame = square(bitmap)
                        try { encoder.addFrame(endMs, frame) }
                        finally { frame.recycle() }
                        endMs = nextEnd
                    }
                }
                require(frames > 1 && endMs >= 100)
                encoder.assemble(endMs, Uri.fromFile(output))
            } finally { encoder.release() }
        } finally { decoder.release() }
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
        quality: Float, frameCap: Int, output: File,
        lossless: Boolean = false) {
        val samples = GifFrameTiming.samples(durationMs, frameCap = frameCap)
        val selection = GifFrameTiming.sourceIndicesFor(delays,
            samples.map {
                GifTimeline.Frame(it.timeMs.toLong() * 1000L,
                    it.delayCentiseconds)
            })
        val reader = decoder(bytes, header)
        val encoder = WebPAnimEncoder(context, SIDE, SIDE,
            WebPAnimEncoderOptions(minimizeSize = false, allowMixed = !lossless,
                animParams = WebPMuxAnimParams(
                    backgroundColor = Color.TRANSPARENT, loopCount = 0)))
        try {
            configureEncoder(encoder, quality, lossless)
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
