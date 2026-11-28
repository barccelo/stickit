package com.barccelo.stickit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import androidx.core.content.FileProvider
import com.aureusapps.android.webpandroid.decoder.WebPDecoder
import com.bumptech.glide.gifdecoder.GifHeaderParser
import com.bumptech.glide.gifdecoder.StandardGifDecoder
import java.nio.ByteBuffer
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.min

/**
 * Encodes original animated WebP or GIF as silent H.264/MP4.
 * WhatsApp GIF messages use MP4 media with a private gifPlayback flag.
 * ACTION_SEND cannot set that flag; WhatsApp may require enabling "GIF".
 */
internal object WhatsAppVideoExport {
    private const val SIDE = 256
    private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val TIMEOUT_US = 10_000L

    fun originalWebpFor(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.source.webp")

    fun originalGifFor(gif: File): File =
        File(gif.parentFile, "${gif.nameWithoutExtension}.source.gif")

    fun supportsSource(gif: File): Boolean =
        originalWebpFor(gif).isFile || originalGifFor(gif).isFile

    fun prepare(context: Context, gif: File): File {
        val original = listOf(originalWebpFor(gif), originalGifFor(gif))
            .firstOrNull(File::isFile)
            ?: error("Este sticker no conserva su WebP o GIF animado original.")
        require(original.length() in 1..20_000_000L) {
            "El archivo animado original supera el límite de 20 MB."
        }
        val target = File(gif.parentFile, "${gif.nameWithoutExtension}.whatsapp.mp4")
        if (target.isFile && target.length() > 200 &&
            target.lastModified() >= maxOf(original.lastModified(), gif.lastModified())) {
            return target
        }
        val pending = File(gif.parentFile, "${gif.nameWithoutExtension}.pending.mp4")
        try {
            convert(context, original, pending)
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(pending.absolutePath)
                val ms = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                require(ms >= 100 && pending.length() > 200) {
                    "No se pudo generar un vídeo H.264 válido."
                }
            } finally { retriever.release() }
            try {
                Files.move(pending.toPath(), target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(pending.toPath(), target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING)
            }
            return target
        } finally { pending.delete() }
    }

    private fun convert(context: Context, source: File, destination: File) {
        val sourceIsGif = source.extension.equals("gif", true)
        val decoder = if (sourceIsGif) null else WebPDecoder(context)
        var gifDecoder: StandardGifDecoder? = null
        var inputCount = 0
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var codecStarted = false
        var muxerStarted = false
        try {
            val ends = ArrayList<Int>()
            if (sourceIsGif) {
                val bytes = source.readBytes()
                val header = GifHeaderParser().setData(
                    ByteBuffer.wrap(bytes)).parseHeader()
                require(header.numFrames >= 2 &&
                    header.numFrames <= WebPFrameTiming.MAX_SOURCE_FRAMES) {
                    "Este GIF no contiene animación compatible."
                }
                val delays = GifFrameTiming.delaysCentiseconds(bytes)
                require(delays.size == header.numFrames) {
                    "No se pudieron interpretar los tiempos del GIF."
                }
                var total = 0L
                delays.forEach { delay ->
                    total += GifFrameTiming.sourceDelayMs(delay)
                    require(total <= WebPFrameTiming.MAX_DURATION_MS) {
                        "El GIF supera 30 segundos."
                    }
                    ends.add(total.toInt())
                }
                gifDecoder = StandardGifDecoder(
                    GifImportNormalizer.BitmapProvider(), header,
                    ByteBuffer.wrap(bytes))
                inputCount = header.numFrames
            } else {
                val webp = requireNotNull(decoder)
                val uri = FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", source)
                webp.setDataSource(uri)
                val details = webp.decodeInfo()
                require(details.width in 1..4096 && details.height in 1..4096) {
                    "Dimensiones WebP no admitidas."
                }
                while (webp.hasNextFrame()) {
                    require(ends.size < WebPFrameTiming.MAX_SOURCE_FRAMES) {
                        "Demasiados fotogramas."
                    }
                    val frame = webp.decodeNextFrame()
                    requireNotNull(frame.frame) { "Error al leer el WebP." }
                    ends.add(frame.timestamp)
                    require(frame.timestamp <= WebPFrameTiming.MAX_DURATION_MS) {
                        "La animación supera 30 segundos."
                    }
                }
                inputCount = ends.size
                webp.reset()
            }
            val timeline = WebPFrameTiming.fullAtReferenceCadence(ends)
            val totalUs = timeline.sumOf { it.delayCentiseconds.toLong() * 10_000L }
            val format = MediaFormat.createVideoFormat(MIME, SIDE, SIDE).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, 650_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 25)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            }
            val encoder = MediaCodec.createEncoderByType(MIME)
            codec = encoder
            try {
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            } catch (_: IllegalArgumentException) {
                format.removeKey(MediaFormat.KEY_PROFILE)
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            }
            encoder.start()
            codecStarted = true

            val output = MediaMuxer(destination.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = output
            val info = MediaCodec.BufferInfo()
            var track = -1
            var finished = false
            fun drain(end: Boolean) {
                var retries = 0
                while (!finished) {
                    val id = encoder.dequeueOutputBuffer(info,
                        if (end) TIMEOUT_US else 0L)
                    when (id) {
                        MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!end) return
                            require(++retries < 3000) { "El codificador no respondió." }
                        }
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(track == -1) { "Formato de vídeo duplicado." }
                            track = output.addTrack(encoder.outputFormat)
                            output.start()
                            muxerStarted = true
                        }
                        else -> if (id >= 0) {
                            retries = 0
                            val bytes = encoder.getOutputBuffer(id)
                            if (info.size > 0 &&
                                info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                check(muxerStarted) { "MP4 sin pista de vídeo." }
                                val buffer = requireNotNull(bytes)
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                output.writeSampleData(track, buffer, info)
                            }
                            finished = info.flags and
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            encoder.releaseOutputBuffer(id, false)
                        }
                    }
                }
            }
            fun submit(pixels: IntArray?, pts: Long, eos: Boolean = false) {
                var input = encoder.dequeueInputBuffer(TIMEOUT_US)
                var retries = 0
                while (input < 0) {
                    drain(false)
                    input = encoder.dequeueInputBuffer(TIMEOUT_US)
                    require(++retries < 3000) { "Búfer de vídeo no disponible." }
                }
                if (eos) {
                    encoder.queueInputBuffer(input, 0, 0, pts,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                } else {
                    val image = requireNotNull(encoder.getInputImage(input)) {
                        "El codificador no admite YUV420 flexible."
                    }
                    try { fillYuv420(image, requireNotNull(pixels)) }
                    finally { image.close() }
                    encoder.queueInputBuffer(input, 0, SIDE * SIDE * 3 / 2, pts, 0)
                }
                drain(false)
            }

            var sourceIndex = 0
            var outputIndex = 0
            var pts = 0L
            var lastPixels: IntArray? = null
            var lastDelay = 0L
            while (sourceIndex < inputCount && outputIndex < timeline.size) {
                val bitmap = if (sourceIsGif) {
                    val reader = requireNotNull(gifDecoder)
                    reader.advance()
                    reader.nextFrame
                } else requireNotNull(decoder).decodeNextFrame().frame
                val frame = requireNotNull(bitmap) {
                    "No se pudo recuperar un fotograma animado."
                }
                try {
                    if (sourceIndex == timeline[outputIndex].sourceIndex) {
                        val pixels = opaqueSquare(frame)
                        submit(pixels, pts)
                        lastPixels = pixels
                        lastDelay = timeline[outputIndex].delayCentiseconds.toLong() * 10_000L
                        pts += lastDelay
                        outputIndex++
                    }
                } finally {
                    // Glide creates new bitmaps; libwebp recycles/owns its own.
                    if (sourceIsGif && !frame.isRecycled) frame.recycle()
                }
                sourceIndex++
            }
            require(outputIndex == timeline.size) { "Faltan fotogramas MP4." }
            // Preserve long held last frames: MP4 duration is derived from PTS.
            if (lastDelay > 80_000L && lastPixels != null) {
                submit(lastPixels, totalUs - 40_000L)
            }
            submit(null, totalUs, eos = true)
            drain(true)
            check(muxerStarted)
        } finally {
            if (codec != null) {
                if (codecStarted) try { codec.stop() } catch (_: Exception) {}
                codec.release()
            }
            if (muxer != null) {
                if (muxerStarted) try { muxer.stop() } catch (_: Exception) {}
                muxer.release()
            }
            gifDecoder?.clear()
            // libwebp owns and reuses decoded bitmaps; do not recycle them.
            decoder?.release()
        }
    }

    private fun opaqueSquare(bitmap: Bitmap): IntArray {
        val dest = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(dest)
            canvas.drawColor(Color.WHITE)
            val scale = min(SIDE.toFloat() / bitmap.width,
                SIDE.toFloat() / bitmap.height)
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            canvas.drawBitmap(bitmap, Rect(0, 0, bitmap.width, bitmap.height),
                RectF((SIDE - w) / 2f, (SIDE - h) / 2f,
                    (SIDE + w) / 2f, (SIDE + h) / 2f),
                Paint(Paint.FILTER_BITMAP_FLAG))
            return IntArray(SIDE * SIDE).also {
                dest.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE)
            }
        } finally { dest.recycle() }
    }

    /** Image planes can contain padding or interleaved U/V; honor strides. */
    private fun fillYuv420(image: Image, argb: IntArray) {
        require(image.width == SIDE && image.height == SIDE)
        val p = image.planes
        require(p.size == 3) { "El codificador no ofrece tres planos YUV." }
        val yPlane = p[0]
        val uPlane = p[1]
        val vPlane = p[2]
        for (y in 0 until SIDE step 2) for (x in 0 until SIDE step 2) {
            var uSum = 0
            var vSum = 0
            for (dy in 0..1) for (dx in 0..1) {
                val color = argb[(y + dy) * SIDE + x + dx]
                val rr = (color ushr 16) and 255
                val gg = (color ushr 8) and 255
                val bb = color and 255
                val yy = ((66 * rr + 129 * gg + 25 * bb + 128) shr 8) + 16
                val uu = ((-38 * rr - 74 * gg + 112 * bb + 128) shr 8) + 128
                val vv = ((112 * rr - 94 * gg - 18 * bb + 128) shr 8) + 128
                yPlane.buffer.put((y + dy) * yPlane.rowStride +
                    (x + dx) * yPlane.pixelStride, yy.coerceIn(0, 255).toByte())
                uSum += uu
                vSum += vv
            }
            uPlane.buffer.put((y / 2) * uPlane.rowStride +
                (x / 2) * uPlane.pixelStride, (uSum / 4).coerceIn(0, 255).toByte())
            vPlane.buffer.put((y / 2) * vPlane.rowStride +
                (x / 2) * vPlane.pixelStride, (vSum / 4).coerceIn(0, 255).toByte())
        }
    }
}
