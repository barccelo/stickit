package com.barccelo.stickit

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream

/**
 * Attempts the third-party single-sticker intent exposed by some WhatsApp
 * versions. No pack install, WebP->GIF conversion, or keyboard replacement.
 *
 * This is NOT InputConnection.commitContent: external apps cannot use Gboard's
 * connection. WhatsApp may display a recipient picker or reject this
 * undocumented entry point. An unsuccessful launch falls back to the legacy
 * GIF clipboard instead of claiming a sticker was sent.
 */
class WhatsAppSingleStickerDispatchActivity : Activity() {
    companion object {
        const val EXTRA_STICKER_ID = "com.barccelo.stickit.extra.SINGLE_STICKER_ID"
        const val EXTRA_WHATSAPP_PACKAGE = "com.barccelo.stickit.extra.WHATSAPP_PACKAGE"
        private const val SEND_STICKER = "com.whatsapp.intent.action.SEND_STICKER"
        private const val SEND_REQUEST = 9011
        private const val MAX_WEBP_BYTES = 500_000

        fun originalWebp(gif: File): File = File(
            gif.parentFile, "${gif.nameWithoutExtension}.source.webp"
        )

        /** Animated WhatsApp sticker input: 512x512 WebP, at most 500 KB. */
        fun canSendOriginal(gif: File): Boolean {
            val source = originalWebp(gif)
            if (StickerSendWebp.visualSource(gif) != source) return false
            if (!source.isFile || source.length() !in 30L..MAX_WEBP_BYTES.toLong()) {
                return false
            }
            return try {
                val header = ByteArray(30)
                FileInputStream(source).use { input ->
                    if (input.read(header) != header.size) return false
                }
                // Animated WebP carries VP8X extended header. RIFF + WEBP
                // + VP8X + 3-byte width-1 and height-1 at offsets 24..29.
                fun ascii(offset: Int, value: String): Boolean =
                    String(header, offset, value.length, Charsets.US_ASCII) == value
                if (!ascii(0, "RIFF") || !ascii(8, "WEBP") ||
                    !ascii(12, "VP8X")) return false
                fun u24(start: Int): Int =
                    (header[start].toInt() and 255) or
                        ((header[start + 1].toInt() and 255) shl 8) or
                        ((header[start + 2].toInt() and 255) shl 16)
                u24(24) + 1 == 512 && u24(27) + 1 == 512
            } catch (_: Exception) {
                false
            }
        }

        fun launch(
            context: Context, sticker: Sticker, whatsappPackage: String
        ): Boolean {
            if (whatsappPackage != "com.whatsapp" &&
                whatsappPackage != "com.whatsapp.w4b") return false
            val gif = File(File(context.filesDir, "stickers"), sticker.fileName)
            if (!canSendOriginal(gif)) return false
            val intent = Intent(context, WhatsAppSingleStickerDispatchActivity::class.java)
                .putExtra(EXTRA_STICKER_ID, sticker.id)
                .putExtra(EXTRA_WHATSAPP_PACKAGE, whatsappPackage)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return try {
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state != null) return

        val id = intent.getLongExtra(EXTRA_STICKER_ID, -1)
        val target = intent.getStringExtra(EXTRA_WHATSAPP_PACKAGE)
            ?.takeIf { it == "com.whatsapp" || it == "com.whatsapp.w4b" }
        val store = StickerStore(this)
        val sticker = store.all().firstOrNull { it.id == id }
        if (target == null || sticker == null) {
            finish()
            return
        }
        val gif = store.stickerFile(sticker)
        if (!canSendOriginal(gif)) {
            fallbackToGif(gif)
            finish()
            return
        }
        try {
            val webp = originalWebp(gif)
            val uri = FileProvider.getUriForFile(
                this, "${packageName}.fileprovider", webp
            )
            val command = Intent(SEND_STICKER).apply {
                setPackage(target)
                setDataAndType(uri, "image/webp")
                addCategory(Intent.CATEGORY_DEFAULT)
                clipData = ClipData.newUri(contentResolver,
                    sticker.name, uri)
                putExtra("sticker_accessibility_text", sticker.name.take(250))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            grantUriPermission(target, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // startActivityForResult supplies calling identity required by
            // some WhatsApp sticker integrations.
            startActivityForResult(command, SEND_REQUEST)
            store.markUsed(sticker)
        } catch (_: ActivityNotFoundException) {
            fallbackToGif(gif)
            finish()
        } catch (_: SecurityException) {
            fallbackToGif(gif)
            finish()
        } catch (_: Exception) {
            fallbackToGif(gif)
            finish()
        }
    }

    private fun fallbackToGif(gif: File) {
        try {
            ClipboardBridge.copyGif(this, gif)
            Toast.makeText(this,
                "WhatsApp no admitió el envío directo; GIF copiado para pegar",
                Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(this, "No se pudo enviar el sticker",
                Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == SEND_REQUEST) finish()
    }
}
