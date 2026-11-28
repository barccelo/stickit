package com.barccelo.stickit

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.Executors

private data class OperationProgress(
    val title: String,
    val detail: String = "Preparando…",
    val completed: Int? = null,
    val total: Int? = null
)

private val StickitIndigo = Color(0xFF4855B2)
private val StickitInk = Color(0xFF1D2233)

/**
 * Stickit: all content stays on-device. Opening an imported pack and saving a
 * ZIP backup are user-initiated Storage Access Framework operations.
 */
class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_QUICK_IMPORT = "com.barccelo.stickit.QUICK_IMPORT"
        const val ACTION_QUICK_PASTE = "com.barccelo.stickit.QUICK_PASTE"
        const val ACTION_QUICK_FILES = "com.barccelo.stickit.QUICK_FILES"
        const val ACTION_ADD_NATIVE_STICKER = "com.barccelo.stickit.ADD_NATIVE_STICKER"
        const val EXTRA_STICKER_ID = "com.barccelo.stickit.STICKER_ID"
    }
    private lateinit var store: StickerStore
    private val worker = Executors.newSingleThreadExecutor()

    private var entries by mutableStateOf<List<Sticker>>(emptyList())
    private var packNames by mutableStateOf<List<String>>(emptyList())
    private var themeMode by mutableIntStateOf(AppearanceSettings.SYSTEM)
    private var stickerOrder by mutableIntStateOf(StickerOrdering.NEWEST)
    private var pendingPackLink by mutableStateOf<String?>(null)
    private var pasteWhenFocused = false
    private var overlayActive by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var operationProgress by mutableStateOf<OperationProgress?>(null)
    private var previewVersion by mutableIntStateOf(0)
    private var shortcutEnabled by mutableStateOf(false)
    private var shortcutPhrases by mutableStateOf<List<String>>(listOf("STK"))
    private var emojiSuggestions by mutableStateOf(true)
    private var pickerHeight by mutableIntStateOf(340)

    private var pendingImport by mutableStateOf<List<Uri>>(emptyList())
    private var pendingZip by mutableStateOf<Uri?>(null)
    private var editing by mutableStateOf<Sticker?>(null)
    private var artwork by mutableStateOf<Sticker?>(null)

    private val mediaPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) pendingImport = uris.take(100)
    }
    // ACTION_GET_CONTENT offers other installed galleries and image apps via
    // Android's system chooser instead of forcing OpenDocument's file picker.
    private val galleryPicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val intent = result.data
            val chosen = mutableListOf<Uri>()
            intent?.data?.let { chosen.add(it) }
            intent?.clipData?.let { clips ->
                for (index in 0 until clips.itemCount) {
                    clips.getItemAt(index).uri?.let(chosen::add)
                }
            }
            if (chosen.isNotEmpty()) pendingImport = chosen.distinct().take(100)
        }
    }
    private val zipPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingZip = uri
    }
    private val directoryPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runTask(title = "Importando carpeta") {
            val report = StickitPackImport.folder(this, store, uri) { done, total ->
                publishProgress("Importando carpeta", "Procesando stickers…", done, total)
            }
            "Carpeta importada: ${report.added} stickers, ${report.skipped} omitidos."
        }
    }
    private val backupWriter = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) runTask {
            val count = StickitBackup.export(this, store, uri)
            "Respaldo guardado: ${count} stickers."
        }
    }
    private val backupReader = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask {
            val count = StickitBackup.restore(this, store, uri)
            "Respaldo restaurado: $count stickers nuevos, sin borrar los existentes."
        }
    }
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = StickerStore(this)
        themeMode = AppearanceSettings.mode(this)
        stickerOrder = StickerOrdering.current(this)
        refreshShortcutSettings()
        refresh()
        processShareIntent(intent)
        setContent {
            val systemDark = isSystemInDarkTheme()
            val dark = themeMode == AppearanceSettings.DARK ||
                (themeMode == AppearanceSettings.SYSTEM && systemDark)
            val colors = if (dark) darkColorScheme(
                primary = Color(0xFFAEBBFF), onPrimary = Color(0xFF182350),
                secondary = Color(0xFFAEBBFF), background = Color(0xFF10121B),
                surface = Color(0xFF1B1E29), onSurface = Color(0xFFF3F3FA),
                surfaceVariant = Color(0xFF292D3B),
                onSurfaceVariant = Color(0xFFB4BBD0),
                outlineVariant = Color(0xFF3C4254),
                secondaryContainer = Color(0xFF303758),
                tertiary = Color(0xFFE8BE75)
            ) else lightColorScheme(
                primary = StickitIndigo, onPrimary = Color.White,
                secondary = StickitIndigo, background = Color(0xFFFAFAFC),
                surface = Color.White, onSurface = StickitInk,
                surfaceVariant = Color(0xFFF1F2F8),
                onSurfaceVariant = Color(0xFF80889A),
                outlineVariant = Color(0xFFE8EAF2),
                secondaryContainer = Color(0xFFEDEFFC),
                tertiary = Color(0xFFCE9A39)
            )
            MaterialTheme(colorScheme = colors) {
                StickitHome(
                    stickers = entries,
                    sortOrder = stickerOrder,
                    onSortChange = { selection ->
                        StickerOrdering.save(this, selection)
                        stickerOrder = selection
                    },
                    packs = packNames,
                    onCreatePack = { name ->
                        runTask { store.createPack(name); "Paquete creado." }
                    },
                    onRenamePack = { old, name ->
                        runTask { store.renamePack(old, name); "Paquete renombrado." }
                    },
                    onMovePack = { name, delta ->
                        runTask { store.movePack(name, delta); "Orden de paquetes actualizado." }
                    },
                    onDeletePack = { name, deleteContents ->
                        runTask {
                            store.deletePack(name, deleteContents)
                            "Paquete eliminado."
                        }
                    },
                    fileOf = { store.stickerFile(it) },
                    previewVersion = previewVersion,
                    busy = busy, overlayEnabled = overlayActive,
                    themeMode = themeMode,
                    onChangeTheme = { mode ->
                        themeMode = mode
                        AppearanceSettings.save(this, mode)
                    },
                    shortcutEnabled = shortcutEnabled,
                    shortcutPhrases = shortcutPhrases,
                    emojiSuggestions = emojiSuggestions,
                    pickerHeight = pickerHeight,
                    onEnableShortcuts = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onAddShortcut = { text ->
                        ShortcutSettings.savePhrases(this, shortcutPhrases + text)
                        refreshShortcutSettings()
                    },
                    onRemoveShortcut = { text ->
                        ShortcutSettings.savePhrases(this, shortcutPhrases.filterNot { it == text })
                        refreshShortcutSettings()
                    },
                    onToggleSuggestions = { enabled ->
                        ShortcutSettings.setSuggestionsEnabled(this, enabled)
                        refreshShortcutSettings()
                    },
                    onChangePickerHeight = { height ->
                        ShortcutSettings.setPanelHeightDp(this, height)
                        refreshShortcutSettings()
                    },
                    onShowPicker = { showPickerPreview() },
                    onToggleOverlay = { if (it) enableOverlay() else disableOverlay() },
                    onPick = { openMediaChooser() },
                    onPaste = { fromClipboard() },
                    onZip = { zipPicker.launch(arrayOf("application/zip",
                        "application/x-zip-compressed", "application/octet-stream")) },
                    onFolder = { directoryPicker.launch(null) },
                    onExportBackup = {
                        backupWriter.launch("Stickit-respaldo-${System.currentTimeMillis()}.zip")
                    },
                    onImportBackup = {
                        backupReader.launch(arrayOf("application/zip",
                            "application/x-zip-compressed", "application/octet-stream"))
                    },
                    onOptimizeAnimated = { optimizeAnimatedStickers() },
                    onCopy = { copySticker(it) },
                    onEdit = { editing = it },
                    onFavorite = { store.toggleFavorite(it); refresh() },
                    onBulkEdit = { ids, pack, tags, favorite ->
                        runTask {
                            store.editMany(ids, pack, tags, favorite)
                            "${ids.size} stickers actualizados."
                        }
                    },
                    onBulkDelete = { ids ->
                        runTask {
                            store.removeMany(ids)
                            "${ids.size} stickers eliminados."
                        }
                    }
                )

                val progress = operationProgress
                if (progress != null) {
                    AlertDialog(
                        onDismissRequest = { /* Importation runs until completion. */ },
                        title = { Text(progress.title) },
                        text = {
                            Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(
                                12.dp)) {
                                Text(progress.detail)
                                val total = progress.total
                                val completed = progress.completed
                                if (total != null && total > 0 && completed != null) {
                                    LinearProgressIndicator(
                                        progress = { completed.toFloat() / total.toFloat() },
                                        modifier = androidx.compose.ui.Modifier.fillMaxWidth())
                                    Text("${completed.coerceIn(0, total)} de $total archivos",
                                        style = MaterialTheme.typography.bodySmall)
                                } else {
                                    LinearProgressIndicator(
                                        modifier = androidx.compose.ui.Modifier.fillMaxWidth())
                                }
                                Text("La operación continúa sin interrumpir ni perder los archivos.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        confirmButton = {}
                    )
                }

                val sharedLink = pendingPackLink
                if (sharedLink != null) {
                    AlertDialog(
                        onDismissRequest = { pendingPackLink = null },
                        title = { Text("Paquete compartido por WhatsApp") },
                        text = {
                            Text("WhatsApp ha compartido un enlace al paquete, no sus archivos. " +
                                "Stickit no puede descargar directamente un paquete privado " +
                                "desde ese enlace. Puedes abrirlo en WhatsApp o importar el ZIP " +
                                "exportado del paquete desde Stickit.")
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val url = sharedLink
                                pendingPackLink = null
                                try {
                                    val uri = Uri.parse(url)
                                    val host = uri.host.orEmpty().lowercase()
                                    if (uri.scheme == "https" &&
                                        (host == "wa.me" || host == "whatsapp.com" ||
                                            host.endsWith(".whatsapp.com"))) {
                                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                                    } else notify("El enlace no es de WhatsApp")
                                } catch (_: Exception) {
                                    notify("No se pudo abrir el enlace")
                                }
                            }) { Text("Abrir en WhatsApp") }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingPackLink = null }) {
                                Text("Cerrar")
                            }
                        }
                    )
                }

                if (pendingImport.isNotEmpty()) {
                    val sources = pendingImport
                    val label = if (sources.size == 1) nameOf(sources.first()) else "Sticker"
                    ImportStickersDialog(
                        count = sources.size, suggestedName = label,
                        packages = packNames,
                        onDismiss = { pendingImport = emptyList() },
                        onImport = { name, tags, pack, emojis, editAfterImport ->
                            pendingImport = emptyList()
                            var editId: Long? = null
                            runTask(title = "Importando ${sources.size} sticker(s)", task = {
                                publishProgress("Importando stickers", "Leyendo archivos…",
                                    0, sources.size)
                                var success = 0
                                var failed = 0
                                var firstFailure: String? = null
                                sources.forEachIndexed { position, uri ->
                                    publishProgress("Importando stickers",
                                        "Convirtiendo ${nameOf(uri)}", position, sources.size)
                                    var generated: File? = null
                                    try {
                                        generated = GifConverter.import(this, uri)
                                        val storedId = store.add(generated,
                                            if (sources.size == 1) name else nameOf(uri),
                                            tags, pack, emojis)
                                        if (editAfterImport && sources.size == 1) editId = storedId
                                        success++
                                    } catch (e: Exception) {
                                        generated?.delete()
                                        failed++
                                        if (firstFailure == null) {
                                            firstFailure = e.message?.take(180)
                                                ?.takeIf { it.isNotBlank() }
                                                ?: "No se pudo leer o convertir el archivo"
                                        }
                                    }
                                }
                                publishProgress("Importando stickers", "Finalizando…",
                                    sources.size, sources.size)
                                if (success == 0) {
                                    error("No se importó el sticker: ${firstFailure ?: "Error desconocido"}")
                                }
                                "$success guardados" + if (failed > 0)
                                    " · $failed omitidos: ${firstFailure ?: "Error de formato"}" else ""
                            }, onSuccess = {
                                val id = editId
                                if (id != null) artwork = entries.firstOrNull { it.id == id }
                            })
                        }
                    )
                }

                if (pendingZip != null) {
                    val uri = pendingZip!!
                    PackNameDialog(
                        onDismiss = { pendingZip = null },
                        onConfirm = { pack ->
                            pendingZip = null
                            runTask(title = "Importando paquete ZIP") {
                                val result = StickitPackImport.zip(this, store, uri, pack) { done, total ->
                                    publishProgress("Importando paquete ZIP",
                                        "Procesando archivos del paquete…", done, total)
                                }
                                "${result.added} stickers importados · ${result.skipped} omitidos."
                            }
                        }
                    )
                }

                val current = editing
                if (current != null) {
                    val gifFile = store.stickerFile(current)
                    val base = gifFile.nameWithoutExtension
                    val isWebpSource =
                        File(gifFile.parentFile, "$base.source.webp").isFile
                    val isGifSource =
                        File(gifFile.parentFile, "$base.source.gif").isFile
                    val gifPlaybackInfo = remember(gifFile.path, previewVersion) {
                        try {
                            val delays = GifFrameTiming.delaysCentiseconds(
                                gifFile.readBytes())
                            val durationCs = delays.sum()
                            val kilobytes = gifFile.length() / 1024.0
                            String.format(java.util.Locale.ROOT,
                                "GIF guardado: %d cuadros · %.2f s · %.0f KB",
                                delays.size, durationCs / 100.0, kilobytes)
                        } catch (_: Exception) {
                            "No se pudieron leer los datos de reproducción"
                        }
                    }
                    StickerMetadataDialog(
                        sticker = current,
                        canReprocess = isWebpSource || isGifSource,
                        reprocessLabel = if (isWebpSource)
                            "Corregir animación WebP original"
                            else "Reprocesar GIF para WhatsApp",
                        canUndo = StickerArtworkEditor.canUndo(gifFile),
                        playbackInfo = gifPlaybackInfo,
                        onWebpProfile = if (isWebpSource) ({ selected: Int ->
                            editing = null
                            val profile = when (selected) {
                                1 -> WebPPlaybackProfile.HIGH_FPS
                                2 -> WebPPlaybackProfile.SHORT_REFERENCE
                                3 -> WebPPlaybackProfile.FULL_REFERENCE_RHYTHM
                                4 -> WebPPlaybackProfile.LIGHT_FULL
                                5 -> WebPPlaybackProfile.EXTRA_LIGHT_FULL
                                else -> WebPPlaybackProfile.WHATSAPP_COMPAT
                            }
                            runTask {
                                GifConverter.reprocessStoredWebp(this, gifFile,
                                    profile)
                                when (profile) {
                                    WebPPlaybackProfile.WHATSAPP_COMPAT ->
                                        "GIF completo en modo WhatsApp: máximo 60 cuadros."
                                    WebPPlaybackProfile.HIGH_FPS ->
                                        "GIF completo con máxima fluidez."
                                    WebPPlaybackProfile.SHORT_REFERENCE ->
                                        "GIF de referencia: solo los primeros 2,4 segundos."
                                    WebPPlaybackProfile.FULL_REFERENCE_RHYTHM ->
                                        "GIF completo con el mismo muestreo de la referencia de 2,4 s; conserva la duración."
                                    WebPPlaybackProfile.LIGHT_FULL ->
                                        "GIF completo de menor peso, con cuadros recortados y velocidad original."
                                    WebPPlaybackProfile.EXTRA_LIGHT_FULL ->
                                        "GIF completo de peso mínimo, con resolución menor y velocidad original."
                                }
                            }
                        }) else null,
                        onSendGif = {
                            editing = null
                            try {
                                ClipboardBridge.shareGif(this, gifFile)
                                store.markUsed(current)
                                refresh()
                            } catch (error: Exception) {
                                notify("No se pudo abrir el envío: ${error.message}")
                            }
                        },
                        // No sticker packs: sending must remain a normal
                        // one-tap copy/paste workflow. Leave native export
                        // dormant rather than exposing a failed pack action.
                        onAddNativeWhatsApp = null,
                        onDismiss = { editing = null },
                        packages = packNames,
                        onSave = { name, tags, pack, emojis ->
                            store.update(current, name, tags, pack, emojis)
                            editing = null
                            refresh()
                        },
                        onArtwork = { editing = null; artwork = current },
                        onReprocess = {
                            editing = null
                            runTask {
                                if (isWebpSource) {
                                    GifConverter.reprocessStoredWebp(this, gifFile)
                                    "GIF reconstruido con la duración original. Para animación nativa, añádelo a WhatsApp."
                                } else {
                                    GifConverter.reprocessStoredGif(gifFile)
                                    "GIF reprocesado. Puedes copiarlo nuevamente."
                                }
                            }
                        },
                        onUndo = {
                            editing = null
                            runTask {
                                StickerArtworkEditor.undo(gifFile)
                                "Edición de imagen deshecha."
                            }
                        },
                        onDelete = {
                            editing = null
                            runTask {
                                store.remove(current)
                                "Sticker eliminado."
                            }
                        }
                    )
                }

                val art = artwork
                if (art != null) {
                    val gif = store.stickerFile(art)
                    StickerArtworkDialog(
                        file = gif,
                        hasUndo = StickerArtworkEditor.canUndo(gif),
                        onDismiss = { artwork = null },
                        onSave = { edits ->
                            artwork = null
                            runTask {
                                StickerArtworkEditor.apply(gif, edits)
                                "Imagen editada. El GIF está listo para compartir."
                            }
                        },
                        onUndo = {
                            artwork = null
                            runTask {
                                StickerArtworkEditor.undo(gif)
                                "Versión anterior restaurada."
                            }
                        }
                    )
                }
            }
        }
        when (intent?.action) {
            ACTION_QUICK_IMPORT -> window.decorView.post { openMediaChooser() }
            ACTION_QUICK_FILES -> window.decorView.post {
                mediaPicker.launch(arrayOf("image/*", "video/*"))
            }
            ACTION_QUICK_PASTE -> requestClipboardPaste()
            ACTION_ADD_NATIVE_STICKER -> window.decorView.post {
                addNativeSticker(intent.getLongExtra(EXTRA_STICKER_ID, -1L))
            }
        }
    }

    /**
     * Bring native sticker-pack preparation into the foreground Activity.
     * The overlay never decodes WebP on the UI thread, and WhatsApp is started
     * by an Activity rather than by a background accessibility service.
     */
    private fun addNativeSticker(id: Long) {
        if (busy) {
            notify("Hay una operación en curso.")
            return
        }
        val sticker = store.all().firstOrNull { it.id == id }
        if (sticker == null) {
            notify("No se encontró el sticker seleccionado.")
            return
        }
        var prepared: PreparedNativePack? = null
        runTask(title = "Preparando stickers animados para WhatsApp",
            onSuccess = {
                prepared?.let { pack ->
                    try {
                        startActivity(WhatsAppNativePacks.addIntent(this, pack))
                    } catch (_: android.content.ActivityNotFoundException) {
                        notify("WhatsApp no está disponible para añadir el paquete.")
                    } catch (e: Exception) {
                        notify("WhatsApp no pudo abrir el paquete: ${e.message}")
                    }
                }
            }) {
            prepared = WhatsAppNativePacks.prepareQuick(this, store, sticker)
            "Paquete de ${prepared?.count ?: 0} animados listo. " +
                "Confirma su incorporación en WhatsApp."
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.post { consumeClipboardPaste() }
    }

    private fun requestClipboardPaste() {
        pasteWhenFocused = true
        if (hasWindowFocus()) window.decorView.post { consumeClipboardPaste() }
    }

    private fun consumeClipboardPaste() {
        if (!pasteWhenFocused || !hasWindowFocus()) return
        pasteWhenFocused = false
        fromClipboard()
    }

    override fun onResume() {
        super.onResume()
        overlayActive = getSharedPreferences("stickit_ui", Context.MODE_PRIVATE)
            .getBoolean("overlay_enabled", false)
        refreshShortcutSettings()
        themeMode = AppearanceSettings.mode(this)
        stickerOrder = StickerOrdering.current(this)
        if (::store.isInitialized) refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        when (intent.action) {
            ACTION_QUICK_IMPORT -> window.decorView.post { openMediaChooser() }
            ACTION_QUICK_FILES -> window.decorView.post {
                mediaPicker.launch(arrayOf("image/*", "video/*"))
            }
            ACTION_QUICK_PASTE -> window.decorView.post { requestClipboardPaste() }
            ACTION_ADD_NATIVE_STICKER -> window.decorView.post {
                addNativeSticker(intent.getLongExtra(EXTRA_STICKER_ID, -1L))
            }
            else -> processShareIntent(intent)
        }
    }

    private fun optimizeAnimatedStickers() {
        val originals = store.all().filter { sticker ->
            val gif = store.stickerFile(sticker)
            File(gif.parentFile, "${gif.nameWithoutExtension}.source.webp").isFile
        }
        if (originals.isEmpty()) {
            notify("No hay WebP animados originales para optimizar.")
            return
        }
        runTask(title = "Optimizando GIFs animados") {
            var converted = 0
            var failed = 0
            var reason: String? = null
            originals.forEachIndexed { index, sticker ->
                publishProgress("Optimizando GIFs animados",
                    "Procesando ${sticker.name}", index, originals.size)
                try {
                    GifConverter.reprocessStoredWebp(this, store.stickerFile(sticker),
                        WebPPlaybackProfile.LIGHT_FULL)
                    converted++
                } catch (e: Exception) {
                    failed++
                    if (reason == null) reason = e.message?.take(130)
                }
            }
            publishProgress("Optimizando GIFs animados",
                "Finalizando", originals.size, originals.size)
            "${converted} GIFs optimizados sin cortar la animación" +
                if (failed > 0) " · ${failed} omitidos: ${reason ?: "Error de conversión"}"
                else "."
        }
    }

    private fun openMediaChooser() {
        val target = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            galleryPicker.launch(Intent.createChooser(
                target, "Elegir galería o aplicación"
            ))
        } catch (_: android.content.ActivityNotFoundException) {
            mediaPicker.launch(arrayOf("image/*", "video/*"))
        }
    }

    private fun processShareIntent(intent: Intent?) {
        if (intent == null) return
        val received = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (uri != null) received.add(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                if (list != null) received.addAll(list)
            }
        }
        if (received.isEmpty() && intent.action in
            listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            intent.clipData?.let { clips ->
                for (i in 0 until clips.itemCount) clips.getItemAt(i).uri?.let { received.add(it) }
            }
        }
        val message = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        val link = Regex("https://(?:[a-zA-Z0-9-]+\\.)*(?:whatsapp\\.com|wa\\.me)/[^\\s]+",
            RegexOption.IGNORE_CASE).find(message)?.value?.takeIf {
                it.contains("sticker", ignoreCase = true)
            }
        if (received.isNotEmpty()) {
            val unique = received.distinct().take(100)
            val packages = unique.filter(::isZipContent)
            if (packages.size == 1 && unique.size == 1) {
                pendingZip = packages.first()
            } else if (link != null && packages.isEmpty()) {
                // WhatsApp pack sharing can attach an image thumbnail along
                // with the link. Do not mistake that preview for the pack.
                pendingPackLink = link
            } else {
                pendingImport = unique.filterNot(::isZipContent)
                if (packages.isNotEmpty()) {
                    notify("Selecciona un ZIP de paquete a la vez para importarlo.")
                }
            }
            return
        }
        if (link != null) pendingPackLink = link
        else if (intent.action == Intent.ACTION_SEND && message.isNotBlank()) {
            notify("WhatsApp compartió texto, no archivos de stickers.")
        }
    }

    private fun isZipContent(uri: Uri): Boolean {
        try {
            contentResolver.openInputStream(uri).use { input ->
                val bytes = ByteArray(4)
                if (input != null && input.read(bytes) == 4) {
                    return bytes[0] == 'P'.code.toByte() &&
                        bytes[1] == 'K'.code.toByte() &&
                        bytes[2] == 3.toByte() &&
                        bytes[3] == 4.toByte()
                }
            }
        } catch (_: Exception) {}
        return contentResolver.getType(uri).orEmpty().contains("zip", ignoreCase = true)
    }

    private fun nameOf(uri: Uri): String {
        var name: String? = null
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0)
            }
        } catch (_: Exception) {}
        return (name ?: uri.lastPathSegment ?: "Nuevo sticker")
            .substringAfterLast('/').substringBeforeLast('.')
            .take(90).ifBlank { "Nuevo sticker" }
    }

    private fun fromClipboard() {
        try {
            // Android restricts clipboard reads outside the foreground app.
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboard.primaryClip
            if (clip == null || clip.itemCount == 0) {
                notify("El portapapeles está vacío. Copia primero una imagen.")
                return
            }
            val uri = (0 until clip.itemCount).asSequence().mapNotNull { index ->
                val item = clip.getItemAt(index)
                val image = item.uri ?: item.intent?.data ?: item.text?.toString()
                    ?.takeIf { it.startsWith("content://") }?.let(Uri::parse)
                image?.takeIf { candidate ->
                    candidate.scheme in listOf("content", "file") && try {
                        contentResolver.openInputStream(candidate).use { it?.read() != null }
                    } catch (_: Exception) { false }
                }
            }.firstOrNull()
            if (uri != null) pendingImport = listOf(uri)
            else notify("Has copiado un enlace o texto, no una imagen. " +
                "Copia la imagen directamente o usa Compartir con Stickit.")
        } catch (e: Exception) {
            notify("No se pudo leer la imagen copiada: ${e.message}")
        }
    }

    private fun refresh() {
        entries = store.all()
        packNames = store.packNames()
    }

    private fun refreshShortcutSettings() {
        shortcutEnabled = StickerShortcutService.isEnabled(this)
        shortcutPhrases = ShortcutSettings.phrases(this)
        emojiSuggestions = ShortcutSettings.suggestionsEnabled(this)
        pickerHeight = ShortcutSettings.panelHeightDp(this)
    }

    private fun showPickerPreview() {
        val service = StickerShortcutService.active()
        if (service != null) {
            service.openPicker()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            notify("Para abrir el selector, activa Acceso rápido o los atajos de accesibilidad.")
            return
        }
        val intent = Intent(this, OverlayService::class.java)
            .setAction(OverlayService.ACTION_SHOW)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun publishProgress(title: String, detail: String,
        completed: Int? = null, total: Int? = null) {
        runOnUiThread {
            if (busy) operationProgress = OperationProgress(
                title, detail, completed, total)
        }
    }

    private fun runTask(title: String = "Procesando…",
        onSuccess: (() -> Unit)? = null, task: () -> String) {
        if (busy) { notify("Hay una operación en curso"); return }
        busy = true
        operationProgress = OperationProgress(title)
        worker.execute {
            try {
                val message = task()
                runOnUiThread {
                    busy = false
                    operationProgress = null
                    previewVersion++
                    refresh()
                    refreshShortcutSettings()
                    themeMode = AppearanceSettings.mode(this)
                    stickerOrder = StickerOrdering.current(this)
                    onSuccess?.invoke()
                    notify(message)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    busy = false
                    operationProgress = null
                    previewVersion++
                    refresh()
                    notify("No se pudo completar: ${e.message ?: "Error inesperado"}")
                }
            }
        }
    }

    private fun copySticker(sticker: Sticker) {
        try {
            ClipboardBridge.copyGif(this, store.stickerFile(sticker))
            store.markUsed(sticker)
            refresh()
            notify("GIF copiado. Pégalo en WhatsApp como sticker.")
        } catch (e: Exception) {
            notify("No se pudo copiar: ${e.message}")
        }
    }

    private fun notify(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun enableOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")))
            notify("Permite la ventana flotante y regresa a Stickit.")
        } else {
            if (Build.VERSION.SDK_INT >= 33)
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
            getSharedPreferences("stickit_ui", Context.MODE_PRIVATE)
                .edit().putBoolean("overlay_enabled", true).apply()
            overlayActive = true
        }
    }

    private fun disableOverlay() {
        stopService(Intent(this, OverlayService::class.java))
        getSharedPreferences("stickit_ui", Context.MODE_PRIVATE)
            .edit().putBoolean("overlay_enabled", false).apply()
        overlayActive = false
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
