package com.barccelo.stickit

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color

/**
 * Opens the same full-screen artwork/crop editor used by the library, reached
 * from the compact WhatsApp sticker editor. The user explicitly chooses this
 * fullscreen operation; routine tag editing stays over the existing keyboard.
 */
class StickerArtworkActivity : ComponentActivity() {
    companion object {
        const val EXTRA_STICKER_ID = "com.barccelo.stickit.extra.ARTWORK_STICKER_ID"
    }

    private lateinit var store: StickerStore
    private val busy = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = StickerStore(this)
        val id = intent.getLongExtra(EXTRA_STICKER_ID, -1L)
        val found = store.all().firstOrNull { it.id == id }
        if (found == null) {
            Toast.makeText(this, "Sticker no disponible", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val gif = store.stickerFile(found)
        setContent {
            val dark = AppearanceSettings.isDark(this)
            MaterialTheme(colorScheme = if (dark) darkColorScheme(
                primary = Color(0xFFAEBBFF), onPrimary = Color(0xFF182350),
                background = Color(0xFF10121B), surface = Color(0xFF1B1E29),
                onSurface = Color(0xFFF3F3FA)
            ) else lightColorScheme(
                primary = Color(0xFF4855B2), onPrimary = Color.White,
                background = Color(0xFFFAFAFC), surface = Color.White,
                onSurface = Color(0xFF1D2233)
            )) {
                StickerArtworkDialog(
                    file = gif,
                    hasUndo = StickerArtworkEditor.canUndo(gif),
                    onDismiss = { if (!busy.value) finish() },
                    onSave = { changes ->
                        if (!busy.value) runEdit("Imagen editada") {
                            StickerArtworkEditor.apply(gif, changes)
                        }
                    },
                    onUndo = {
                        if (!busy.value) runEdit("Edición anterior restaurada") {
                            StickerArtworkEditor.undo(gif)
                        }
                    }
                )
            }
        }
    }

    private fun runEdit(success: String, action: () -> Unit) {
        busy.value = true
        Thread {
            val result = runCatching(action)
            runOnUiThread {
                busy.value = false
                Toast.makeText(this,
                    if (result.isSuccess) success else
                        "No se pudo editar: " + result.exceptionOrNull()?.message,
                    Toast.LENGTH_LONG).show()
                if (result.isSuccess) finish()
            }
        }.start()
    }

    override fun onDestroy() {
        if (::store.isInitialized) store.close()
        super.onDestroy()
    }
}
