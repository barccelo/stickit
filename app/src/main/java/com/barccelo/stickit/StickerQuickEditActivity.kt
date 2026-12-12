package com.barccelo.stickit

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.io.File

/**
 * Edits a saved sticker without navigating to Stickit's main library.
 * The translucent Activity is deliberately not exported. The sending app
 * remains underneath it and becomes visible again on Save/Cancel/Back.
 */
class StickerQuickEditActivity : ComponentActivity() {
    companion object {
        const val EXTRA_STICKER_ID = "com.barccelo.stickit.extra.STICKER_ID"
    }

    private lateinit var store: StickerStore
    private var saveError by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        store = StickerStore(this)
        val stickerId = intent.getLongExtra(EXTRA_STICKER_ID, -1L)
        val sticker = runCatching {
            store.all().firstOrNull { it.id == stickerId }
        }.getOrNull()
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
                if (sticker == null) {
                    AlertDialog(
                        onDismissRequest = { finish() },
                        title = { Text("Sticker no disponible") },
                        text = { Text("No se encontró el sticker en la biblioteca.") },
                        confirmButton = {
                            TextButton(onClick = { finish() }) { Text("Cerrar") }
                        }
                    )
                } else {
                    QuickStickerEditDialog(
                        sticker = sticker,
                        file = store.stickerFile(sticker),
                        packages = store.packNames(),
                        error = saveError,
                        onDismiss = { finish() },
                        onSave = { name, tags, pack, favorite ->
                            try {
                                store.update(sticker, name, tags, pack)
                                if (sticker.favorite != favorite) {
                                    store.setFavorite(sticker.id, favorite)
                                }
                                Toast.makeText(this, "Sticker actualizado",
                                    Toast.LENGTH_SHORT).show()
                                finish()
                            } catch (failure: Exception) {
                                saveError = failure.message ?: "No se pudieron guardar los cambios"
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        if (::store.isInitialized) store.close()
        super.onDestroy()
    }
}

@Composable
private fun QuickStickerEditDialog(
    sticker: Sticker,
    file: File,
    packages: List<String>,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean) -> Unit
) {
    var name by remember(sticker.id) { mutableStateOf(sticker.name) }
    var tags by remember(sticker.id) { mutableStateOf(sticker.tags) }
    var pack by remember(sticker.id) { mutableStateOf(sticker.pack) }
    var favorite by remember(sticker.id) { mutableStateOf(sticker.favorite) }
    val tagDraft = remember(sticker.id) { mutableStateOf("") }
    // On Samsung, a touch-up from the just-closed floating PopupMenu can be
    // delivered as an outside click to this new translucent Activity. Ignore
    // that transient event; genuine Back/outside dismissal still works after
    // the dialog has settled. Cancel and Save always work immediately.
    val openedAt = remember(sticker.id) { android.os.SystemClock.uptimeMillis() }

    AlertDialog(
        onDismissRequest = {
            if (android.os.SystemClock.uptimeMillis() - openedAt >= 650L) {
                onDismiss()
            }
        },
        title = { Text("Editar sticker") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 470.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StickerPreview(file, Modifier.size(66.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Nombre, etiquetas y paquete",
                        style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(150) },
                    label = { Text("Nombre") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                CapsuleEditor("Etiquetas", tags, { tags = it },
                    "Ej.: reacción, 😂, amigo", tagDraft)
                PackSelector(value = pack, packages = packages, onChange = { pack = it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = favorite, onCheckedChange = { favorite = it })
                    Text("Favorito")
                }
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val merged = (tags.split(",") + tagDraft.value.split(","))
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase() }
                    .joinToString(", ")
                onSave(name, merged, pack, favorite)
            }) { Text("Guardar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
