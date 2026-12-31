package com.barccelo.stickit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import com.aureusapps.android.webpandroid.decoder.WebPDecoder
import androidx.core.content.FileProvider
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
internal object StickerDirectWebp {
    private const val SIDE = 512
    private const val MAX_WEBP_BYTES = 500_000L
    private const val MAX_STICKER_DURATION_MS = 10_000
    private const val MAX_SOURCE_BYTES = 20_000_000L
    private const val FIDELITY_REVISION = "text-edges-v1"
    private val legacyLocks = Array(32) { Any() }

    private fun sourceWebp(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.source.webp")
    private fun sourceGif(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.source.gif")
    private fun cached(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.direct.webp")

    private fun edited(gif: File): Boolean =
        File(gif.parentFile, "${gif.nameWithoutExtension}.unedited.gif").isFile
    private fun qualityCache(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.send.webp")
    private fun qualityRevision(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.send.rev")

    private fun fidelity(gif: File) =
        File(gif.parentFile, "${gif.nameWithoutExtension}.fidelity.webp")
    private fun checked(gif: File) =
        File(gif.parentFile, "${gif.nameWithoutExtension}.fidelity.rev")
    private fun fingerprint(gif: File): String {
        val visual = StickerSendWebp.visualSource(gif)
        return FIDELITY_REVISION + ":" + listOf(gif, sourceGif(gif),
            sourceWebp(gif), visual).joinToString(":") { "${it.name}:${it.length()}:${it.lastModified()}" }
    }
    private fun legacy(gif: File): File? {
        val latest = maxOf(gif.lastModified(), sourceGif(gif).lastModified(),
            sourceWebp(gif).lastModified(), StickerSendWebp.visualSource(gif).lastModified())
        val direct = cached(gif)
        if (direct.lastModified() >= latest && isStickerCompatible(direct)) return direct
        val old = qualityCache(gif)
        if (!qualityRevision(gif).isFile && old.lastModified() >= latest &&
            isStickerCompatible(old)) return old
        return null
    }

    /** An untouched compatible source is sent byte-for-byte. All converted
     * stickers are rechecked once after this quality revision, including
     * stickers saved by older versions. */
    fun ready(gif: File): File? {
        val original = sourceWebp(gif)
        if (!edited(gif) && isStickerCompatible(original)) return original
        val current = try { checked(gif).readText() == fingerprint(gif) }
            catch (_: Exception) { false }
        // A valid existing native sticker must never be blocked merely
        // because the optional fidelity cache has not been rebuilt yet.
        if (!current) return legacy(gif)
        return fidelity(gif).takeIf { isStickerCompatible(it) } ?: legacy(gif)
    }

    /** Native-sticker fallback only; never a GIF or clipboard. */
    fun fallback(gif: File, excluding: File): File? =
        legacy(gif)?.takeIf { it != excluding }

    fun invalidate(gif: File) {
        cached(gif).delete()
        fidelity(gif).delete()
        checked(gif).delete()
        File(gif.parentFile, "${gif.nameWithoutExtension}.direct.pending.webp").delete()
        File(gif.parentFile, "${gif.nameWithoutExtension}.fidelity.pending.webp").delete()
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

    /**
     * Delivery is latency-sensitive. Prepare the proven native-sticker
     * profile first, rather than running several optional fidelity encodes
     * while the user is waiting to send a newly added sticker.
     */
    fun prepareForSend(context: Context, gif: File): File? {
        ready(gif)?.let { return it }
        return legacyPrepared(context, gif)
    }

    // Serialize only the legacy output for this sticker. A simultaneous
    // optional fidelity encode must not hold the send path's lock.
    private fun legacyPrepared(context: Context, gif: File): File? {
        val lock = legacyLocks[(gif.absolutePath.hashCode() and Int.MAX_VALUE) % legacyLocks.size]
        return synchronized(lock) {
            legacy(gif) ?: try { prepareLegacy(context, gif) }
                catch (_: Exception) { null }
        }
    }

    /** An actionable explanation for a failed background preparation.
     * Never reads chat text or changes the source. */
    fun failureReason(gif: File): String {
        if (!gif.isFile) return "No se encontró el archivo del sticker"
        val source = if (edited(gif)) gif else sourceGif(gif).takeIf { it.isFile } ?: gif
        if (source.length() > MAX_SOURCE_BYTES) return "El GIF supera 20 MB"
        return try {
            val delays = GifFrameTiming.delaysCentiseconds(source.readBytes())
            when {
                delays.isEmpty() -> "No se pudo leer la animación"
                GifFrameTiming.effectiveDurationMs(delays) > MAX_STICKER_DURATION_MS ->
                    "WhatsApp admite stickers de hasta 10 segundos"
                else -> "No se pudo crear un WebP compatible para este sticker"
            }
        } catch (_: Exception) { "No se pudo leer la animación" }
    }

    /** Run on an import/background worker, never on the WhatsApp UI thread. */
    @Synchronized
    fun prepare(context: Context, gif: File): File? {
        ready(gif)?.let { return it }
        if (!gif.isFile || gif.length() !in 30L..MAX_SOURCE_BYTES) return null
        // A stale candidate must not be selected if the new source cannot
        // produce a fidelity copy. Original media is never deleted here.
        fidelity(gif).delete()
        checked(gif).delete()
        val best = try { prepareFidelity(context, gif) } catch (_: Exception) { null }
        // Keep a compatible native WebP fallback for a rejected content commit.
        val safe = legacyPrepared(context, gif)
        val result = best ?: safe ?: return null
        try { checked(gif).writeText(fingerprint(gif)) } catch (_: Exception) { }
        return result
    }

    private fun prepareLegacy(context: Context, gif: File): File? {
        if (!gif.isFile || gif.length() !in 30L..MAX_SOURCE_BYTES) return null
        val visual = StickerSendWebp.visualSource(gif)
        // Retain original RGB when a WebP was resized, or when the only
        // high-resolution copy is the 0.6.41 video WebP. The output still
        // uses the legacy, WhatsApp-compatible lossy encoder settings.
        if (!edited(gif) && visual.extension.equals("webp", true) &&
            !File(gif.parentFile, "${gif.nameWithoutExtension}.still").isFile) {
            val direct = prepareWebp(context, visual, gif)
            if (direct != null) return direct
        }
        val source = if (edited(gif)) gif else sourceGif(gif).takeIf { it.isFile } ?: gif
        if (source.length() !in 30L..MAX_SOURCE_BYTES) return null

        val bytes = source.readBytes()
        val header = GifHeaderParser().setData(ByteBuffer.wrap(bytes)).parseHeader()
        if (header.numFrames !in 1..900) return null
        val delays = GifFrameTiming.delaysCentiseconds(bytes)
        if (delays.size != header.numFrames) return null
        val durationMs = GifFrameTiming.effectiveDurationMs(delays)
        // WhatsApp's animated-sticker limit: never cut or accelerate a long
        // GIF. A direct sticker cannot be prepared if it exceeds the limit.
        if (durationMs > MAX_STICKER_DURATION_MS) return null

        val final = cached(gif)
        val temporary = File(gif.parentFile,
            "${gif.nameWithoutExtension}.direct.pending.webp")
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

    private enum class Fidelity { LOSSLESS, SHARP, LEGACY }

    private fun prepareFidelity(context: Context, gif: File): File? {
        val visual = StickerSendWebp.visualSource(gif)
        val temp = File(gif.parentFile, "${gif.nameWithoutExtension}.fidelity.pending.webp")
        val source = if (edited(gif)) gif else sourceGif(gif).takeIf { it.isFile } ?: gif
        val fromWebp = !edited(gif) && visual.extension.equals("webp", true)
        if (File(gif.parentFile, "${gif.nameWithoutExtension}.still").isFile) return null
        try {
            if (fromWebp) {
                if (visual.length() !in 30L..MAX_SOURCE_BYTES) return null
                for ((profile, quality) in listOf(Fidelity.LOSSLESS to 100f,
                    Fidelity.SHARP to 92f, Fidelity.SHARP to 84f)) {
                    temp.delete()
                    try {
                        encodeWebp(context, visual, quality, temp, profile)
                        if (validFidelity(temp, profile)) return publish(temp, fidelity(gif))
                    } catch (_: Exception) { }
                }
            } else {
                if (source.length() !in 30L..MAX_SOURCE_BYTES) return null
                val bytes = source.readBytes()
                val header = GifHeaderParser().setData(ByteBuffer.wrap(bytes)).parseHeader()
                if (header.numFrames !in 2..900) return null
                val delays = GifFrameTiming.delaysCentiseconds(bytes)
                if (delays.size != header.numFrames) return null
                val duration = GifFrameTiming.effectiveDurationMs(delays)
                if (duration !in 100..MAX_STICKER_DURATION_MS) return null
                for ((profile, quality) in listOf(Fidelity.LOSSLESS to 100f,
                    Fidelity.SHARP to 92f, Fidelity.SHARP to 84f)) {
                    temp.delete()
                    try {
                        encodeAnimated(context, bytes, header, delays, duration,
                            quality, 110, temp, profile)
                        if (validFidelity(temp, profile)) return publish(temp, fidelity(gif))
                    } catch (_: Exception) { }
                }
            }
            return null
        } finally { temp.delete() }
    }

    private fun validFidelity(file: File, profile: Fidelity): Boolean {
        if (!isStickerCompatible(file)) return false
        val bytes = file.readBytes()
        val animation = WebpAnimationInspector.inspect(bytes) ?: return false
        if (animation.durationMs !in 16L..MAX_STICKER_DURATION_MS.toLong() ||
            animation.minFrameMs < 8) return false
        return profile != Fidelity.LOSSLESS ||
            WebpAnimationInspector.isLosslessSticker(bytes)
    }

    private fun config(quality: Float, profile: Fidelity): WebPConfig =
        when (profile) {
            Fidelity.LOSSLESS -> WebPConfig(lossless = WebPConfig.COMPRESSION_LOSSLESS,
                quality = 100f, method = 4, alphaQuality = 100, threadLevel = 1,
                nearLossless = 100)
            Fidelity.SHARP -> WebPConfig(lossless = WebPConfig.COMPRESSION_LOSSY,
                quality = quality, method = 4, alphaQuality = 100, threadLevel = 1,
                useSharpYUV = true)
            Fidelity.LEGACY -> WebPConfig(lossless = WebPConfig.COMPRESSION_LOSSY,
                quality = quality, method = 3, alphaQuality = 90, threadLevel = 1)
        }

    private fun prepareWebp(context: Context, source: File, gif: File): File? {
        if (source.length() !in 30L..MAX_SOURCE_BYTES) return null
        val temporary = File(gif.parentFile,
            "${gif.nameWithoutExtension}.direct.pending.webp")
        try {
            for (quality in listOf(85f, 65f, 45f, 30f)) {
                temporary.delete()
                try {
                    encodeWebp(context, source, quality, temporary)
                    if (isStickerCompatible(temporary))
                        return publish(temporary, cached(gif))
                } catch (_: Exception) { /* Try the next legacy profile. */ }
            }
            return null
        } finally { temporary.delete() }
    }

    private fun encodeWebp(context: Context, source: File, quality: Float, output: File,
        profile: Fidelity = Fidelity.LEGACY) {
        val decoder = WebPDecoder(context)
        try {
            decoder.setDataSource(FileProvider.getUriForFile(context,
                "${context.packageName}.fileprovider", source))
            val info = decoder.decodeInfo()
            require(info.width in 1..4096 && info.height in 1..4096)
            val encoder = WebPAnimEncoder(context, SIDE, SIDE,
                WebPAnimEncoderOptions(minimizeSize = profile == Fidelity.LOSSLESS,
                    allowMixed = profile == Fidelity.LEGACY,
                    animParams = WebPMuxAnimParams(
                        backgroundColor = Color.TRANSPARENT, loopCount = 0)))
            try {
                encoder.configure(config(quality, profile), WebPPreset.WEBP_PRESET_PICTURE)
                var end = 0L
                var count = 0
                while (decoder.hasNextFrame()) {
                    require(++count <= WebPFrameTiming.MAX_SOURCE_FRAMES)
                    val frame = decoder.decodeNextFrame()
                    val bitmap = requireNotNull(frame.frame)
                    val next = frame.timestamp.toLong()
                    require(next >= end && next <= MAX_STICKER_DURATION_MS)
                    if (next > end) {
                        val square = square(bitmap)
                        try { encoder.addFrame(end, square) }
                        finally { square.recycle() }
                        end = next
                    }
                }
                require(count > 1 && end >= 100)
                encoder.assemble(end, Uri.fromFile(output))
            } finally { encoder.release() }
        } finally { decoder.release() }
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
        quality: Float, frameCap: Int, output: File,
        profile: Fidelity = Fidelity.LEGACY) {
        val samples = GifFrameTiming.samples(durationMs, frameCap = frameCap)
        val selection = GifFrameTiming.sourceIndicesFor(delays,
            samples.map {
                GifTimeline.Frame(it.timeMs.toLong() * 1000L,
                    it.delayCentiseconds)
            })
        val reader = decoder(bytes, header)
        val encoder = WebPAnimEncoder(context, SIDE, SIDE,
            WebPAnimEncoderOptions(minimizeSize = profile == Fidelity.LOSSLESS,
                allowMixed = profile == Fidelity.LEGACY,
                animParams = WebPMuxAnimParams(
                    backgroundColor = Color.TRANSPARENT, loopCount = 0)))
        try {
            encoder.configure(config(quality, profile), WebPPreset.WEBP_PRESET_PICTURE)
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
