package com.barccelo.stickit

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.concurrent.Executors

/**
 * Receives Android Shares without navigating to the main Stickit library.
 * A translucent activity keeps the sender visible; only a compact Compose
 * dialog is presented. Closing it returns directly to the sending app.
 */
class ShareImportActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var store: StickerStore

    private var sharedMedia by mutableStateOf<List<Uri>>(emptyList())
    private var sharedZip by mutableStateOf<Uri?>(null)
    private var sharedPackLink by mutableStateOf<String?>(null)
    private var busy by mutableStateOf(false)
    private var progressLabel by mutableStateOf("Preparando…")
    private var errorMessage by mutableStateOf<String?>(null)
    private var artworkToEdit by mutableStateOf<File?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        store = StickerStore(this)
        readShare(intent)
        setContent {
            val dark = AppearanceSettings.isDark(this)
            MaterialTheme(colorScheme = if (dark) darkColorScheme(
                primary = Color(0xFFAEBBFF), onPrimary = Color(0xFF182350),
                surface = Color(0xFF1B1E29), onSurface = Color(0xFFF3F3FA),
                surfaceVariant = Color(0xFF292D3B),
                onSurfaceVariant = Color(0xFFB4BBD0)
            ) else lightColorScheme(
                primary = Color(0xFF4855B2), onPrimary = Color.White,
                surface = Color.White, onSurface = Color(0xFF1D2233),
                surfaceVariant = Color(0xFFF1F2F8),
                onSurfaceVariant = Color(0xFF80889A)
            )) {
                val failure = errorMessage
                when {
                    busy -> AlertDialog(
                        onDismissRequest = {},
                        title = { Text("Guardando en Stickit") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(progressLabel)
                            }
                        },
                        confirmButton = {}
                    )
                    failure != null -> AlertDialog(
                        onDismissRequest = { errorMessage = null },
                        title = { Text("No se pudo importar") },
                        text = { Text(failure) },
                        confirmButton = {
                            TextButton(onClick = {
                                errorMessage = null
                                if (sharedMedia.isEmpty() && sharedZip == null) finish()
                            }) { Text("Entendido") }
                        }
                    )
                    artworkToEdit != null -> {
                        val file = artworkToEdit!!
                        StickerArtworkDialog(
                            file = file,
                            hasUndo = false,
                            onDismiss = { finish() },
                            onSave = { edits -> saveArtwork(file, edits) },
                            onUndo = {}
                        )
                    }
                    sharedMedia.isNotEmpty() -> ImportStickersDialog(
                        count = sharedMedia.size,
                        suggestedName = if (sharedMedia.size == 1)
                            fileName(sharedMedia.first()) else "Sticker",
                        packages = store.packNames(),
                        tagLibrary = remember(sharedMedia) { store.all() },
                        allowArtwork = true,
                        onDismiss = { finish() },
                        onImport = { name, tags, pack, editAfterImport ->
                            importStickers(sharedMedia, name, tags, pack, editAfterImport)
                        }
                    )
                    sharedZip != null -> PackNameDialog(
                        onDismiss = { finish() },
                        onConfirm = { pack ->
                            val uri = sharedZip ?: return@PackNameDialog
                            importZip(uri, pack)
                        }
                    )
                    sharedPackLink != null -> AlertDialog(
                        onDismissRequest = { finish() },
                        title = { Text("Enlace a paquete de WhatsApp") },
                        text = { Text(
                            "WhatsApp compartió un enlace, no los archivos del paquete. " +
                                "Para importar todos los stickers necesitarás un ZIP " +
                                "exportado o compartir los stickers individualmente."
                        ) },
                        confirmButton = {
                            TextButton(onClick = { finish() }) { Text("Cerrar") }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                val link = sharedPackLink ?: return@TextButton
                                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                                catch (_: Exception) { }
                                finish()
                            }) { Text("Abrir enlace") }
                        }
                    )
                    else -> AlertDialog(
                        onDismissRequest = { finish() },
                        title = { Text("No hay un sticker para importar") },
                        text = { Text("Comparte una imagen, GIF, vídeo, WebP o ZIP con Stickit.") },
                        confirmButton = {
                            TextButton(onClick = { finish() }) { Text("Cerrar") }
                        }
                    )
                }
            }
        }
    }

    private fun readShare(received: Intent?) {
        if (received == null) return
        val images = mutableListOf<Uri>()
        when (received.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= 33)
                    received.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION")
                    received.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                uri?.let(images::add)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= 33)
                    received.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION")
                    received.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                list?.let(images::addAll)
            }
        }
        if (images.isEmpty()) {
            received.clipData?.let { clip ->
                for (index in 0 until clip.itemCount) {
                    clip.getItemAt(index).uri?.let(images::add)
                }
            }
        }
        val message = received.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val link = Regex("https://(?:[a-zA-Z0-9-]+\\.)*(?:whatsapp\\.com|wa\\.me)/[^\\s]+",
            RegexOption.IGNORE_CASE).find(message)?.value?.takeIf {
                it.contains("sticker", ignoreCase = true)
            }
        val distinct = images.distinct().take(100)
        val zipFiles = distinct.filter(::isZip)
        when {
            distinct.size == 1 && zipFiles.size == 1 -> sharedZip = zipFiles.first()
            link != null && zipFiles.isEmpty() -> sharedPackLink = link
            distinct.isNotEmpty() -> {
                sharedMedia = distinct.filterNot(::isZip)
                if (sharedMedia.isEmpty()) {
                    errorMessage = "Comparte un solo archivo ZIP por operación."
                }
            }
            link != null -> sharedPackLink = link
            else -> errorMessage = "WhatsApp no proporcionó un archivo de sticker."
        }
    }

    private fun isZip(uri: Uri): Boolean {
        return try {
            val hasZipHeader = contentResolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(4)
                input.read(header) == 4 && header[0] == 80.toByte() &&
                    header[1] == 75.toByte() && header[2] == 3.toByte() &&
                    header[3] == 4.toByte()
            } ?: false
            hasZipHeader || contentResolver.getType(uri).orEmpty()
                .contains("zip", ignoreCase = true)
        } catch (_: Exception) {
            contentResolver.getType(uri).orEmpty().contains("zip", ignoreCase = true)
        }
    }

    private fun fileName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    return cursor.getString(0)?.take(100) ?: "Sticker"
                }
            }
        } catch (_: Exception) { }
        return uri.lastPathSegment?.takeLast(80) ?: "Sticker"
    }

    private fun importStickers(sources: List<Uri>, name: String, tags: String,
        pack: String, editAfterImport: Boolean) {
        if (busy) return
        busy = true
        worker.execute {
            var saved = 0
            var editId: Long? = null
            var skipped = 0
            var firstError: String? = null
            for ((index, uri) in sources.withIndex()) {
                runOnUiThread { progressLabel = "Procesando ${index + 1} de ${sources.size}…" }
                var generated: File? = null
                try {
                    generated = GifConverter.import(this, uri)
                    val id = store.add(generated,
                        if (sources.size == 1) name else fileName(uri),
                        tags, pack)
                    if (editAfterImport && sources.size == 1) editId = id
                    saved++
                } catch (exception: Exception) {
                    generated?.delete()
                    skipped++
                    if (firstError == null)
                        firstError = exception.message?.take(160) ?: "Formato no compatible"
                }
            }
            runOnUiThread {
                busy = false
                if (saved > 0) {
                    val imported = editId?.let { id ->
                        store.all().firstOrNull { it.id == id }
                    }
                    if (imported != null) {
                        // Keep the sender visible behind the full-screen editor.
                        artworkToEdit = store.stickerFile(imported)
                    } else {
                        Toast.makeText(this,
                            if (skipped == 0) "$saved sticker(s) guardados en Stickit"
                            else "$saved guardados · $skipped omitidos",
                            Toast.LENGTH_LONG).show()
                        finish()
                    }
                } else {
                    errorMessage = "No se importó ningún sticker: ${firstError ?: "Error desconocido"}"
                }
            }
        }
    }

    private fun saveArtwork(file: File, edits: ArtworkEdits) {
        if (busy) return
        busy = true
        progressLabel = "Aplicando recorte y edición…"
        worker.execute {
            try {
                StickerArtworkEditor.apply(file, edits)
                runOnUiThread {
                    busy = false
                    Toast.makeText(this, "Sticker editado y guardado",
                        Toast.LENGTH_SHORT).show()
                    finish()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    busy = false
                    errorMessage = error.message ?: "No se pudo editar el sticker"
                }
            }
        }
    }

    private fun importZip(uri: Uri, pack: String) {
        if (busy) return
        busy = true
        worker.execute {
            try {
                val result = StickitPackImport.zip(this, store, uri, pack) { done, total ->
                    runOnUiThread {
                        progressLabel = "Procesando $done de $total stickers…"
                    }
                }
                runOnUiThread {
                    busy = false
                    Toast.makeText(this,
                        "${result.added} guardados · ${result.skipped} omitidos",
                        Toast.LENGTH_LONG).show()
                    finish()
                }
            } catch (exception: Exception) {
                runOnUiThread {
                    busy = false
                    errorMessage = exception.message ?: "No se pudo importar el ZIP"
                }
            }
        }
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
