package com.barccelo.stickit

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
private val Indigo: Color @Composable get() = MaterialTheme.colorScheme.primary
private val Secondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
private val Background: Color @Composable get() = MaterialTheme.colorScheme.background
private val Light: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
private val Stroke: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant

@Composable
fun StickerPreview(file: File, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                try {
                    val image = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file))
                    setImageDrawable(image)
                    (image as? AnimatedImageDrawable)?.start()
                } catch (_: Exception) { setImageDrawable(null) }
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StickerTile(
    sticker: Sticker,
    file: File,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onEdit: () -> Unit,
    onFavorite: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp,
            if (selected) Indigo else Stroke),
        modifier = Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Column(Modifier.padding(9.dp)) {
            Box(
                Modifier.fillMaxWidth().height(110.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Light),
                contentAlignment = Alignment.Center
            ) {
                StickerPreview(file, Modifier.fillMaxSize().padding(5.dp))
                if (selected) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = "Seleccionado",
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(23.dp),
                        tint = Indigo)
                } else if (selecting) {
                    Icon(Icons.Outlined.RadioButtonUnchecked, contentDescription = "No seleccionado",
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(21.dp),
                        tint = Secondary)
                }
                if (!selecting) {
                    IconButton(onClick = onFavorite,
                        modifier = Modifier.align(Alignment.TopEnd).size(33.dp)) {
                        Icon(if (sticker.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = if (sticker.favorite) "Quitar favorito" else "Fijar favorito",
                            tint = if (sticker.favorite) MaterialTheme.colorScheme.tertiary else Secondary,
                            modifier = Modifier.size(19.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(sticker.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f), fontSize = 12.sp,
                    lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                if (!selecting) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Outlined.MoreHoriz, contentDescription = "Editar sticker",
                            tint = Secondary, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Text(sticker.tags.ifBlank { sticker.pack }, color = Secondary, fontSize = 11.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun StickitHome(
    stickers: List<Sticker>,
    sortOrder: Int,
    onSortChange: (Int) -> Unit,
    packs: List<String>,
    onCreatePack: (String) -> Unit,
    onRenamePack: (String, String) -> Unit,
    onMovePack: (String, Int) -> Unit,
    onDeletePack: (String, Boolean) -> Unit,
    fileOf: (Sticker) -> File,
    previewVersion: Int,
    busy: Boolean,
    overlayEnabled: Boolean,
    themeMode: Int,
    onChangeTheme: (Int) -> Unit,
    shortcutEnabled: Boolean,
    shortcutPhrases: List<String>,
    emojiSuggestions: Boolean,
    quickInsertEnabled: Boolean,
    quickInsertMarkers: List<String>,
    pickerHeight: Int,
    onEnableShortcuts: () -> Unit,
    onEnableStickerKeyboard: () -> Unit,
    onAddShortcut: (String) -> Unit,
    onRemoveShortcut: (String) -> Unit,
    onToggleSuggestions: (Boolean) -> Unit,
    onToggleQuickInsert: (Boolean) -> Unit,
    onAddQuickInsertMarker: (String) -> Unit,
    onRemoveQuickInsertMarker: (String) -> Unit,
    onChangePickerHeight: (Int) -> Unit,
    onShowPicker: () -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onPick: () -> Unit,
    onPaste: () -> Unit,
    onZip: () -> Unit,
    onFolder: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onCopy: (Sticker) -> Unit,
    onEdit: (Sticker) -> Unit,
    onFavorite: (Sticker) -> Unit,
    onBulkEdit: (Set<Long>, String?, String?, Boolean?) -> Unit,
    onBulkDelete: (Set<Long>) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf("Todos") }
    val filterScrollState = rememberScrollState()
    val stickerGridState = rememberLazyGridState()
    val uiScope = rememberCoroutineScope()
    var sortMenu by remember { mutableStateOf(false) }
    var importMenu by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<Long>() }
    var bulkDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var packEditor by remember { mutableStateOf<String?>(null) }
    var newPack by remember { mutableStateOf(false) }
    var deletePack by remember { mutableStateOf<String?>(null) }
    val filters = listOf("Todos", "Recientes", "Favoritos") +
        packs.map { "Paquete: $it" }
    val shown = remember(stickers, search, activeFilter, sortOrder) {
        stickers.filter { it.matches(search) }.filter {
            when {
                activeFilter == "Favoritos" -> it.favorite
                activeFilter.startsWith("Paquete: ") -> it.pack ==
                    activeFilter.removePrefix("Paquete: ")
                else -> true
            }
        }.let {
            if (activeFilter == "Recientes") StickerOrdering.sort(it, StickerOrdering.RECENT_USED)
            else StickerOrdering.sort(it, sortOrder)
        }
    }

    Scaffold(
        containerColor = Background,
        bottomBar = {
            if (selected.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${selected.size} seleccionados", fontWeight = FontWeight.SemiBold,
                                color = Ink, modifier = Modifier.weight(1f))
                            TextButton(onClick = { selected.clear() }) { Text("Cancelar") }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { bulkDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(13.dp)) { Text("Editar lote", fontSize = 12.sp) }
                            OutlinedButton(onClick = { deleteDialog = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(13.dp)) {
                                Icon(Icons.Outlined.DeleteOutline, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Eliminar", fontSize = 12.sp)
                            }
                        }
                    }
                }
            } else {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                    listOf(
                        Triple("Biblioteca", Icons.Outlined.Collections, 0),
                        Triple("Paquetes", Icons.Outlined.Folder, 1),
                        Triple("Ajustes", Icons.Outlined.Tune, 2)
                    ).forEach { (name, icon, index) ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = {
                                if (index == 0) {
                                    // Library is also a "go to start" action, even
                                    // if the library tab is already selected.
                                    activeFilter = "Todos"
                                    search = ""
                                    uiScope.launch {
                                        filterScrollState.scrollTo(0)
                                        stickerGridState.scrollToItem(0)
                                    }
                                }
                                tab = index
                                selected.clear()
                            },
                            icon = { Icon(icon, contentDescription = name) },
                            label = { Text(name, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Indigo, indicatorColor = Light,
                                selectedTextColor = Indigo, unselectedIconColor = Secondary)
                        )
                    }
                }
            }
        }
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("stickit", color = Ink, fontWeight = FontWeight.Bold,
                        letterSpacing = (-1f).sp, style = MaterialTheme.typography.headlineMedium)
                    Text(when (tab) {
                        1 -> "Organiza tus colecciones"
                        2 -> "Personaliza y protege tu biblioteca"
                        else -> "Tus stickers, siempre a mano"
                    }, color = Secondary, fontSize = 12.sp)
                }
                if (busy) CircularProgressIndicator(modifier = Modifier.size(23.dp),
                    strokeWidth = 2.dp)
                else if (tab == 0) {
                    Box {
                        FilledTonalIconButton(
                            onClick = { importMenu = true },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Light, contentColor = Indigo)
                        ) { Icon(Icons.Outlined.Add, contentDescription = "Importar") }
                        DropdownMenu(expanded = importMenu, onDismissRequest = { importMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Fotos, GIF y vídeos") },
                                leadingIcon = { Icon(Icons.Outlined.AddPhotoAlternate, null) },
                                onClick = { importMenu = false; onPick() })
                            DropdownMenuItem(
                                text = { Text("Desde portapapeles") },
                                leadingIcon = { Icon(Icons.Outlined.ContentPaste, null) },
                                onClick = { importMenu = false; onPaste() })
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("Importar paquete ZIP") },
                                leadingIcon = { Icon(Icons.Outlined.Inventory2, null) },
                                onClick = { importMenu = false; onZip() })
                            DropdownMenuItem(
                                text = { Text("Importar carpeta") },
                                leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) },
                                onClick = { importMenu = false; onFolder() })
                        }
                    }
                }
            }
            when (tab) {
                0 -> {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        Surface(shape = RoundedCornerShape(17.dp), border = BorderStroke(1.dp, Stroke),
                            color = MaterialTheme.colorScheme.surface) {
                            OutlinedTextField(value = search, onValueChange = { search = it },
                                leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Secondary) },
                                placeholder = { Text("Buscar nombres, caras o etiquetas",
                                    color = Secondary, fontSize = 13.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(17.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = Color.Transparent))
                        }
                        Spacer(Modifier.height(10.dp))
                        // Wrap the package filters into actual lines instead of
                        // requiring sideways swipes. The strip stays compact:
                        // swiping up within it reveals the next line.
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .verticalScroll(filterScrollState),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            filters.forEach { filter ->
                                FilterChip(selected = activeFilter == filter,
                                    onClick = {
                                        activeFilter = filter
                                        selected.clear()
                                        uiScope.launch { stickerGridState.scrollToItem(0) }
                                    },
                                    modifier = Modifier.widthIn(max = 230.dp),
                                    label = {
                                        Text(filter.removePrefix("Paquete: "),
                                            fontSize = 12.sp, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = Light, selectedLabelColor = Indigo),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true, selected = activeFilter == filter,
                                        borderColor = Stroke, selectedBorderColor = Indigo),
                                    shape = RoundedCornerShape(12.dp))
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (selected.isEmpty()) "Mis stickers" else "Seleccionar stickers",
                                color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                                modifier = Modifier.weight(1f))
                            Text("${shown.size} stickers", color = Secondary, fontSize = 12.sp)
                            Box {
                                IconButton(onClick = { sortMenu = true },
                                    modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Outlined.Sort,
                                        contentDescription = "Ordenar stickers", tint = Indigo,
                                        modifier = Modifier.size(20.dp))
                                }
                                DropdownMenu(expanded = sortMenu,
                                    onDismissRequest = { sortMenu = false }) {
                                    StickerOrdering.options.forEachIndexed { index, label ->
                                        DropdownMenuItem(
                                            text = { Text(label) },
                                            leadingIcon = {
                                                if (sortOrder == index)
                                                    Icon(Icons.Outlined.Check, null,
                                                        tint = Indigo,
                                                        modifier = Modifier.size(18.dp))
                                            },
                                            onClick = {
                                                onSortChange(index)
                                                sortMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                            if (selected.isNotEmpty()) {
                                TextButton(onClick = {
                                    if (selected.size == shown.size) selected.clear()
                                    else { selected.clear(); selected.addAll(shown.map { it.id }) }
                                }) { Text("Todos") }
                            }
                        }
                    }
                    if (shown.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Surface(color = Light, shape = RoundedCornerShape(24.dp)) {
                                    Icon(Icons.Outlined.Collections, null, tint = Indigo,
                                        modifier = Modifier.padding(22.dp).size(37.dp))
                                }
                                Spacer(Modifier.height(16.dp))
                                Text(if (stickers.isEmpty()) "Tu colección comienza aquí"
                                    else "Sin coincidencias", color = Ink, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(6.dp))
                                Text(if (stickers.isEmpty()) "Importa imágenes o comparte stickers desde WhatsApp."
                                    else "Prueba con otra búsqueda o etiqueta.",
                                    color = Secondary, textAlign = TextAlign.Center,
                                    fontSize = 13.sp)
                                if (stickers.isEmpty()) {
                                    Spacer(Modifier.height(14.dp))
                                    Button(onClick = onPick, shape = RoundedCornerShape(13.dp)) {
                                        Text("Importar mis primeros stickers")
                                    }
                                }
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            state = stickerGridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            items(shown, key = { "${it.id}:$previewVersion" }) { sticker ->
                                val marked = sticker.id in selected
                                StickerTile(sticker, fileOf(sticker), marked, selected.isNotEmpty(),
                                    onClick = {
                                        if (selected.isEmpty()) onEdit(sticker)
                                        else if (marked) selected.remove(sticker.id)
                                        else selected.add(sticker.id)
                                    },
                                    onLongClick = {
                                        if (marked) selected.remove(sticker.id)
                                        else selected.add(sticker.id)
                                    },
                                    onEdit = { onEdit(sticker) },
                                    onFavorite = { onFavorite(sticker) })
                            }
                        }
                    }
                }
                1 -> {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 18.dp,
                            top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Paquetes", color = Ink, fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.titleMedium)
                                Text("Ordena tus colecciones como prefieras",
                                    color = Secondary, fontSize = 12.sp)
                            }
                            FilledTonalIconButton(onClick = { newPack = true }) {
                                Icon(Icons.Outlined.Add, contentDescription = "Crear paquete")
                            }
                        }
                        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp,
                            bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            lazyItems(packs) { pack ->
                                val list = stickers.filter { it.pack.equals(pack, true) }
                                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(19.dp),
                                    border = BorderStroke(1.dp, Stroke)) {
                                    Row(Modifier.fillMaxWidth().padding(9.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(55.dp).clip(RoundedCornerShape(14.dp))
                                            .background(Light).clickable {
                                                activeFilter = "Paquete: $pack"; tab = 0
                                            }, contentAlignment = Alignment.Center) {
                                            if (list.isNotEmpty()) StickerPreview(fileOf(list.first()),
                                                Modifier.fillMaxSize().padding(4.dp))
                                            else Icon(Icons.Outlined.Folder, null,
                                                tint = Secondary)
                                        }
                                        Spacer(Modifier.width(9.dp))
                                        Column(Modifier.weight(1f).clickable {
                                            activeFilter = "Paquete: $pack"; tab = 0
                                        }) {
                                            Text(pack, fontWeight = FontWeight.SemiBold,
                                                color = Ink, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis)
                                            Text("${list.size} stickers", color = Secondary,
                                                fontSize = 12.sp)
                                        }
                                        IconButton(onClick = { onMovePack(pack, -1) },
                                            enabled = packs.indexOf(pack) > 0,
                                            modifier = Modifier.size(33.dp)) {
                                            Icon(Icons.Outlined.KeyboardArrowUp,
                                                contentDescription = "Subir paquete", tint = Secondary)
                                        }
                                        IconButton(onClick = { onMovePack(pack, 1) },
                                            enabled = packs.indexOf(pack) < packs.lastIndex,
                                            modifier = Modifier.size(33.dp)) {
                                            Icon(Icons.Outlined.KeyboardArrowDown,
                                                contentDescription = "Bajar paquete", tint = Secondary)
                                        }
                                        var menuExpanded by remember(pack) { mutableStateOf(false) }
                                        Box {
                                            IconButton(onClick = { menuExpanded = true },
                                                modifier = Modifier.size(33.dp)) {
                                                Icon(Icons.Outlined.MoreVert,
                                                    contentDescription = "Opciones de paquete",
                                                    tint = Secondary)
                                            }
                                            DropdownMenu(expanded = menuExpanded,
                                                onDismissRequest = { menuExpanded = false }) {
                                                DropdownMenuItem(
                                                    text = { Text("Cambiar nombre") },
                                                    enabled = !pack.equals("General", true),
                                                    onClick = {
                                                        menuExpanded = false
                                                        packEditor = pack
                                                    })
                                                DropdownMenuItem(
                                                    text = { Text("Eliminar paquete") },
                                                    enabled = !pack.equals("General", true),
                                                    onClick = {
                                                        menuExpanded = false
                                                        deletePack = pack
                                                    })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(contentPadding = PaddingValues(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        item {
                            SettingsPanel("Apariencia", "Elige un tema o sigue los ajustes del teléfono") {
                                Row(horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    modifier = Modifier.fillMaxWidth()) {
                                    listOf("Sistema", "Claro", "Oscuro").forEachIndexed { index, option ->
                                        FilterChip(selected = themeMode == index,
                                            onClick = { onChangeTheme(index) },
                                            label = { Text(option, fontSize = 12.sp) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(13.dp))
                                    }
                                }
                            }
                        }
                        item {
                            SettingsPanel("Acceso rápido", "Controla cuándo se muestra Stickit") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Layers, null, tint = Indigo)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("Selector flotante", color = Ink, fontWeight = FontWeight.Medium)
                                        Text(if (overlayEnabled) "Activo sobre otras aplicaciones" else "Desactivado",
                                            color = Secondary, fontSize = 12.sp)
                                    }
                                    Switch(checked = overlayEnabled, onCheckedChange = onToggleOverlay)
                                }
                            }
                        }
                        item {
                            SettingsPanel("Envío directo con Gboard",
                                "Un toque en el selector flotante, sin abandonar el chat") {
                                Text("Stickit usa un puente instantáneo: al tocar el sticker, Android activa brevemente la conexión de Stickit, entrega el WebP original a la conversación abierta y restaura Gboard (o tu teclado anterior). No se abre ningún selector de conversaciones y no tienes que escribir en otro teclado.",
                                    color = Secondary, fontSize = 12.sp, lineHeight = 17.sp)
                                OutlinedButton(onClick = onEnableStickerKeyboard,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(13.dp)) {
                                    Icon(Icons.Outlined.Settings, null,
                                        modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Habilitar puente Stickit (una sola vez)")
                                }
                                Text("Solo necesitas tener habilitados los atajos de accesibilidad y el teclado Stickit como método disponible. No lo selecciones como teclado habitual: Gboard seguirá siendo el principal y se restaurará automáticamente. Si Android no permite el cambio, se copiará el GIF tradicional.",
                                    color = Secondary, fontSize = 11.sp, lineHeight = 16.sp)
                            }
                        }
                        item {
                            SettingsPanel("Atajos y sugerencias",
                                "Abre el selector escribiendo un código o encuentra stickers mediante emojis") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Keyboard, null, tint = Indigo)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("Detección de atajos", fontWeight = FontWeight.SemiBold,
                                            color = Ink, fontSize = 13.sp)
                                        Text(if (shortcutEnabled) "Habilitada en WhatsApp"
                                            else "Requiere activación manual",
                                            color = Secondary, fontSize = 11.sp)
                                    }
                                    if (shortcutEnabled) Icon(Icons.Filled.CheckCircle,
                                        contentDescription = "Activado", tint = Indigo)
                                }
                                OutlinedButton(onClick = onEnableShortcuts,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(13.dp)) {
                                    Text(if (shortcutEnabled) "Configurar permiso de accesibilidad"
                                        else "Habilitar atajos en Android")
                                }
                                Text("Se revisan únicamente los finales de los mensajes que escribes en WhatsApp y WhatsApp Business. No se guardan mensajes ni contraseñas.",
                                    color = Secondary, fontSize = 11.sp, lineHeight = 16.sp)
                                Text("Mis atajos", color = Ink, fontWeight = FontWeight.Medium,
                                    fontSize = 13.sp)
                                var newShortcut by remember { mutableStateOf("") }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    shortcutPhrases.forEach { phrase ->
                                        InputChip(selected = false,
                                            onClick = { onRemoveShortcut(phrase) },
                                            label = { Text(phrase, fontSize = 12.sp) },
                                            trailingIcon = {
                                                Icon(Icons.Outlined.Close,
                                                    contentDescription = "Quitar atajo $phrase",
                                                    modifier = Modifier.size(15.dp))
                                            },
                                            shape = RoundedCornerShape(50))
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = newShortcut,
                                        onValueChange = { newShortcut = it.take(20) },
                                        label = { Text("Nuevo atajo") },
                                        placeholder = { Text("STK, PEG, /stick") },
                                        singleLine = true, modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(13.dp))
                                    FilledIconButton(
                                        enabled = newShortcut.trim().length >= 2 &&
                                            shortcutPhrases.size < 20,
                                        onClick = {
                                            onAddShortcut(newShortcut)
                                            newShortcut = ""
                                        }
                                    ) {
                                        Icon(Icons.Outlined.Add, contentDescription = "Añadir atajo")
                                    }
                                }
                                Text("Los códigos se detectan al final de una palabra; puedes tener varios. El texto escrito permanece en el chat.",
                                    color = Secondary, fontSize = 11.sp, lineHeight = 16.sp)
                                HorizontalDivider(color = Stroke)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Sugerencias por palabras y emojis", color = Ink,
                                            fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                        Text("Coincidencia con nombres y etiquetas, incluidos emojis",
                                            color = Secondary, fontSize = 11.sp)
                                    }
                                    Switch(checked = emojiSuggestions, onCheckedChange = onToggleSuggestions)
                                }
                                HorizontalDivider(color = Stroke)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Inserción rápida", color = Ink,
                                            fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                        Text("Enviar la primera sugerencia al escribir su código y un carácter",
                                            color = Secondary, fontSize = 11.sp)
                                    }
                                    Switch(checked = quickInsertEnabled,
                                        onCheckedChange = onToggleQuickInsert)
                                }
                                Text("Ejemplo: fade/ o fade@. Si hay varias sugerencias, se envía la primera del listado; si no hay ninguna, no se envía nada. Se borra el código antes del envío.",
                                    color = Secondary, fontSize = 11.sp, lineHeight = 16.sp)
                                Text("Caracteres activadores", color = Ink,
                                    fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    quickInsertMarkers.forEach { marker ->
                                        InputChip(selected = false,
                                            onClick = { onRemoveQuickInsertMarker(marker) },
                                            label = { Text(marker, fontSize = 13.sp) },
                                            trailingIcon = {
                                                Icon(Icons.Outlined.Close,
                                                    contentDescription = "Quitar carácter $marker",
                                                    modifier = Modifier.size(14.dp))
                                            },
                                            shape = RoundedCornerShape(50))
                                    }
                                }
                                var newQuickMarker by remember { mutableStateOf("") }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedTextField(
                                        value = newQuickMarker,
                                        onValueChange = { newQuickMarker = it.take(4) },
                                        label = { Text("Añadir carácter") },
                                        placeholder = { Text("@, /, //") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(13.dp)
                                    )
                                    FilledIconButton(
                                        enabled = newQuickMarker.isNotBlank() &&
                                            newQuickMarker.length in 1..4 &&
                                            newQuickMarker.all {
                                                !it.isLetterOrDigit() && !it.isWhitespace() &&
                                                    !Character.isISOControl(it)
                                            } && !quickInsertMarkers.contains(newQuickMarker) &&
                                            quickInsertMarkers.size < 12,
                                        onClick = {
                                            onAddQuickInsertMarker(newQuickMarker)
                                            newQuickMarker = ""
                                        }
                                    ) {
                                        Icon(Icons.Outlined.Add,
                                            contentDescription = "Añadir activador rápido")
                                    }
                                }
                                Text("Puedes activar varios caracteres a la vez. Si hay dos stickers coincidentes, Stickit mostrará las sugerencias normales en lugar de enviar.",
                                    color = Secondary, fontSize = 11.sp, lineHeight = 16.sp)
                                HorizontalDivider(color = Stroke)
                                Text("Altura del selector · $pickerHeight dp", color = Ink,
                                    fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Slider(value = pickerHeight.toFloat(),
                                    onValueChange = { onChangePickerHeight(it.toInt()) },
                                    valueRange = 230f..540f)
                                Text("También podrás cambiar su tamaño arrastrando el borde superior. Ocupa el ancho del teclado y desaparece después de copiar.",
                                    color = Secondary, fontSize = 11.sp, lineHeight = 16.sp)
                                OutlinedButton(onClick = onShowPicker,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(13.dp)) {
                                    Icon(Icons.Outlined.OpenInFull, null,
                                        modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Abrir selector de prueba")
                                }
                            }
                        }
                        item {
                            SettingsPanel("Mis colecciones", "Importa paquetes que hayas descargado o exportado") {
                                OutlinedButton(onClick = onZip,
                                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Icon(Icons.Outlined.Archive, null, modifier = Modifier.size(19.dp))
                                    Spacer(Modifier.width(8.dp)); Text("Importar paquete ZIP")
                                }
                                OutlinedButton(onClick = onFolder,
                                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(19.dp))
                                    Spacer(Modifier.width(8.dp)); Text("Importar carpeta de stickers")
                                }
                                Text("En WhatsApp: selecciona un sticker, pulsa Compartir y elige Stickit.",
                                    color = Secondary, fontSize = 12.sp, lineHeight = 17.sp)
                            }
                        }
                        item {
                            SettingsPanel("Copia de seguridad", "Respaldo local que incluye imágenes, GIF, etiquetas, favoritos y paquetes") {
                                Button(onClick = onExportBackup,
                                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Icon(Icons.Outlined.SaveAlt, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp)); Text("Guardar respaldo")
                                }
                                OutlinedButton(onClick = onImportBackup,
                                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                                    Icon(Icons.Outlined.Restore, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp)); Text("Restaurar respaldo")
                                }
                                Text("El respaldo se guarda donde tú elijas. Al restaurar, se añaden los que falten sin borrar tu biblioteca.",
                                    color = Secondary, fontSize = 12.sp, lineHeight = 17.sp)
                            }
                        }
                        item {
                            Text("Stickit · Biblioteca local, sin cuenta ni sincronización en la nube.",
                                color = Secondary, fontSize = 11.sp,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }

    if (newPack || packEditor != null) {
        val original = packEditor
        var value by remember(original) { mutableStateOf(original.orEmpty()) }
        AlertDialog(onDismissRequest = { newPack = false; packEditor = null },
            title = { Text(if (original == null) "Crear paquete" else "Renombrar paquete") },
            text = {
                OutlinedTextField(value = value, onValueChange = { value = it.take(120) },
                    label = { Text("Nombre del paquete") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp))
            },
            confirmButton = {
                Button(enabled = value.isNotBlank(), onClick = {
                    if (original == null) onCreatePack(value)
                    else onRenamePack(original, value)
                    newPack = false
                    packEditor = null
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { newPack = false; packEditor = null }) {
                    Text("Cancelar")
                }
            })
    }
    val pendingDelete = deletePack
    if (pendingDelete != null) {
        var deleteContents by remember(pendingDelete) { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { deletePack = null },
            title = { Text("Eliminar paquete") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("¿Qué hacemos con los stickers de «$pendingDelete»?")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteContents,
                            onCheckedChange = { deleteContents = it })
                        Text("Eliminar también los stickers", fontSize = 13.sp)
                    }
                    Text(if (deleteContents) "Esta acción eliminará los archivos de Stickit."
                        else "Se conservarán los stickers en el paquete General.",
                        color = Secondary, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeletePack(pendingDelete, deleteContents)
                    deletePack = null
                }) { Text("Eliminar") }
            },
            dismissButton = {
                TextButton(onClick = { deletePack = null }) { Text("Cancelar") }
            })
    }

    if (bulkDialog) {
        var tags by remember { mutableStateOf("") }
        var pack by remember { mutableStateOf("") }
        var markFavorite by remember { mutableStateOf(false) }
        var applyFavorite by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { bulkDialog = false },
            title = { Text("Editar ${selected.size} stickers") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = tags, onValueChange = { tags = it },
                        label = { Text("Añadir etiquetas") },
                        placeholder = { Text("feliz, sorpresa, amigo") })
                    PackSelector(value = pack, packages = packs,
                        onChange = { pack = it },
                        label = "Mover a paquete (opcional)", allowEmpty = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = applyFavorite, onCheckedChange = { applyFavorite = it })
                        Text("Cambiar favoritos", fontSize = 13.sp)
                        Spacer(Modifier.width(5.dp))
                        if (applyFavorite) Switch(checked = markFavorite,
                            onCheckedChange = { markFavorite = it })
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onBulkEdit(selected.toSet(), pack.takeIf { it.isNotBlank() },
                        tags.takeIf { it.isNotBlank() },
                        if (applyFavorite) markFavorite else null)
                    selected.clear(); bulkDialog = false
                }) { Text("Aplicar") }
            },
            dismissButton = { TextButton(onClick = { bulkDialog = false }) { Text("Cancelar") } })
    }

    if (deleteDialog) {
        AlertDialog(onDismissRequest = { deleteDialog = false },
            title = { Text("¿Eliminar ${selected.size} stickers?") },
            text = { Text("Se eliminarán de Stickit. Los paquetes originales en WhatsApp no se modificarán.") },
            confirmButton = {
                TextButton(onClick = {
                    onBulkDelete(selected.toSet()); selected.clear(); deleteDialog = false
                }) { Text("Eliminar") }
            },
            dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text("Cancelar") } })
    }
}

@Composable
private fun SettingsPanel(title: String, subtitle: String,
    children: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(21.dp),
        border = BorderStroke(1.dp, Stroke)) {
        Column(Modifier.fillMaxWidth().padding(17.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Ink, fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium)
            Text(subtitle, color = Secondary, fontSize = 12.sp, lineHeight = 17.sp)
            HorizontalDivider(color = Stroke)
            children()
        }
    }
}

/**
 * Compact removable capsules. The input is committed as one or more tokens
 * when the user taps +; editing never alters another sticker.
 */
private fun mergeCapsules(saved: String, draft: String): String =
    (saved.split(",") + draft.split(",")).map { it.trim() }
        .filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        .joinToString(", ")

/**
 * Consistent editable list of saved packages across import, item editor and
 * batch actions. New names remain possible; batch mode may leave it unset.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PackSelector(
    value: String,
    packages: List<String>,
    onChange: (String) -> Unit,
    label: String = "Paquete",
    allowEmpty: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    val choices = if (filtering && value.isNotBlank())
        packages.filter { it.contains(value.trim(), ignoreCase = true) }
    else packages
    ExposedDropdownMenuBox(
        expanded = expanded, onExpandedChange = {
            if (!expanded && it) filtering = false
            expanded = it
        }
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                onChange(it.take(120)); filtering = true; expanded = true
            },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
            singleLine = true,
            label = { Text(label) },
            placeholder = { Text(if (allowEmpty) "No cambiar" else "Elegir o escribir nuevo") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) }
        )
        ExposedDropdownMenu(
            expanded = expanded, onDismissRequest = { expanded = false }
        ) {
            if (allowEmpty) {
                DropdownMenuItem(text = { Text("No cambiar de paquete") },
                    onClick = { onChange(""); filtering = false; expanded = false })
            }
            choices.distinctBy { it.lowercase() }.forEach { name ->
                DropdownMenuItem(text = { Text(name) },
                    onClick = { onChange(name); filtering = false; expanded = false })
            }
            if (value.isNotBlank() && packages.none { it.equals(value.trim(), true) }) {
                DropdownMenuItem(text = { Text("Crear «${value.trim()}»") },
                    onClick = { onChange(value.trim()); filtering = false; expanded = false })
            }
        }
    }
}

@Composable
fun CapsuleEditor(title: String, tokens: String, onChange: (String) -> Unit,
    placeholder: String, draftState: MutableState<String>,
    library: List<Sticker> = emptyList()) {
    var draft by draftState
    var emojiPickerOpen by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val chips = tokens.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    var suggestionIndex by remember(library) {
        mutableStateOf<StickerTagSuggestions.Index?>(null)
    }
    var suggestions by remember(library) {
        mutableStateOf<List<SuggestedStickerTag>>(emptyList())
    }
    // Build the index outside the Compose/UI thread. It is reused for each key.
    LaunchedEffect(library) {
        suggestionIndex = withContext(Dispatchers.Default) {
            StickerTagSuggestions.buildIndex(library)
        }
    }
    LaunchedEffect(suggestionIndex, tokens, draft) {
        val index = suggestionIndex
        if (index == null) {
            suggestions = emptyList()
        } else {
            val selected = chips.toList()
            val typed = draft
            // Cancel superseded queries while Gboard remains fully responsive.
            delay(85L)
            suggestions = withContext(Dispatchers.Default) {
                index.find(selected, typed)
            }
        }
    }
    val related = StickerTagSuggestions.hasContext(chips, draft)

    // Gboard's soft Backspace often calls InputConnection.deleteSurroundingText
    // instead of dispatching a physical KEYCODE_DEL event. Keep an invisible
    // one-character input while the draft is empty so that deletion is observable.
    // The marker is never saved as part of a sticker's tags.
    val emptyMarker = "\u200B"
    fun editorFor(text: String) = TextFieldValue(
        text = text.ifEmpty { emptyMarker },
        selection = TextRange(if (text.isEmpty()) emptyMarker.length else text.length)
    )
    var editorValue by remember(draftState) { mutableStateOf(editorFor(draft)) }
    fun setDraft(text: String) {
        draft = text
        editorValue = editorFor(text)
    }
    fun restoreLastTag() {
        val last = chips.lastOrNull() ?: return
        onChange(chips.dropLast(1).joinToString(", "))
        setDraft(last)
    }
    fun commit() {
        val additions = draft.split(",").map { it.trim() }
            .filter { it.isNotEmpty() && it.length <= 32 }
        if (additions.isNotEmpty()) {
            onChange((chips + additions).distinctBy(String::lowercase).joinToString(", "))
            setDraft("")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        if (chips.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                chips.forEach { chip ->
                    InputChip(selected = false,
                        onClick = { onChange(chips.filterNot { it == chip }.joinToString(", ")) },
                        label = { Text(chip, fontSize = 12.sp) },
                        trailingIcon = {
                            Icon(Icons.Outlined.Close, contentDescription = "Quitar $chip",
                                modifier = Modifier.size(14.dp))
                        },
                        shape = RoundedCornerShape(50))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                OutlinedTextField(
                    value = editorValue,
                    onValueChange = { next ->
                        if (draft.isEmpty() && editorValue.text == emptyMarker &&
                            next.text.isEmpty()) {
                            // Delete the invisible marker: edit the most recent tag.
                            restoreLastTag()
                        } else {
                            val normalized = next.text.replace(emptyMarker, "").take(90)
                            draft = normalized
                            editorValue = when {
                                normalized.isEmpty() -> editorFor("")
                                normalized == next.text -> next
                                else -> {
                                    val removedBeforeCaret = next.text
                                        .take(next.selection.start)
                                        .count { it == emptyMarker[0] }
                                    TextFieldValue(
                                        text = normalized,
                                        selection = TextRange(
                                            (next.selection.start - removedBeforeCaret)
                                                .coerceIn(0, normalized.length)
                                        )
                                    )
                                }
                            }
                            if (draft.endsWith(",") || draft.endsWith("\n")) commit()
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (draft.isBlank()) {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        } else {
                            commit()
                        }
                    }),
                    modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                        // Also support Bluetooth and hardware keyboards.
                        if (event.key == Key.Backspace && event.type == KeyEventType.KeyDown &&
                            draft.isEmpty() && chips.isNotEmpty()) {
                            restoreLastTag()
                            true
                        } else false
                    },
                    shape = RoundedCornerShape(13.dp)
                )
                // The input holds a zero-width marker while empty; render the
                // normal placeholder ourselves so its appearance is unchanged.
                if (draft.isEmpty()) {
                    Text(placeholder, fontSize = 11.sp, color = Secondary,
                        modifier = Modifier.align(Alignment.CenterStart)
                            .padding(start = 16.dp))
                }
            }
            FilledTonalIconButton(onClick = { emojiPickerOpen = true }) {
                Text("☺", fontSize = 22.sp)
            }
            FilledIconButton(onClick = { commit() }, enabled = draft.isNotBlank()) {
                Icon(Icons.Outlined.Add, contentDescription = "Añadir $title")
            }
        }
        if (suggestions.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (related) "Relacionadas" else "Frecuentes",
                    color = Secondary, fontSize = 11.sp)
                if (related) {
                    AssistChip(
                        onClick = {
                            val typed = draft.split(",").map { it.trim() }
                                .filter { it.isNotEmpty() }
                            // Do not store a half-written prefix such as "llo"
                            // if its completed label is among suggestions.
                            val complete = typed.filter { fragment ->
                                fragment.length < 2 || suggestions.none { suggestion ->
                                    suggestion.label.startsWith(fragment, ignoreCase = true) &&
                                        !suggestion.label.equals(fragment, ignoreCase = true)
                                }
                            }
                            onChange(StickerTagSuggestions.merge(
                                chips, complete + suggestions.map { it.label }
                            ).joinToString(", "))
                            setDraft("")
                        },
                        label = { Text("Añadir todas (${suggestions.size})") }
                    )
                }
                suggestions.forEach { item ->
                    AssistChip(
                        onClick = {
                            onChange(StickerTagSuggestions.merge(
                                chips, listOf(item.label)
                            ).joinToString(", "))
                            val fragment = draft.trim()
                            if (fragment.length >= 2 &&
                                item.label.startsWith(fragment, ignoreCase = true)) {
                                setDraft("")
                            }
                        },
                        label = { Text("+ ${item.label}") }
                    )
                }
            }
        }
    }
    if (emojiPickerOpen) {
        val selections = remember { mutableStateListOf<String>() }
        AlertDialog(
            onDismissRequest = { emojiPickerOpen = false },
            title = { Text("Seleccionar emojis") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Selecciona emojis para añadirlos como etiquetas del sticker.",
                        fontSize = 12.sp, color = Secondary
                    )
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().height(350.dp),
                        factory = { context ->
                            EmojiPickerView(context).apply {
                                emojiGridColumns = 8
                                setOnEmojiPickedListener { picked ->
                                    if (picked.emoji !in selections) selections.add(picked.emoji)
                                }
                            }
                        }
                    )
                    if (selections.isNotEmpty()) {
                        Text("Seleccionados: " + selections.joinToString(" "),
                            fontSize = 14.sp, color = Ink, maxLines = 2)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onChange(mergeCapsules(tokens, selections.joinToString(",")))
                    selections.clear()
                    emojiPickerOpen = false
                }, enabled = selections.isNotEmpty()) { Text("Añadir ${selections.size}") }
            },
            dismissButton = {
                TextButton(onClick = {
                    selections.clear()
                    emojiPickerOpen = false
                }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
fun StickerMetadataDialog(sticker: Sticker, canReprocess: Boolean,
    reprocessLabel: String = "Reprocesar GIF para WhatsApp", canUndo: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
    packages: List<String>,
    onArtwork: () -> Unit, onReprocess: () -> Unit, onUndo: () -> Unit,
    onDelete: () -> Unit,
    playbackInfo: String? = null,
    onSendGif: (() -> Unit)? = null,
    tagLibrary: List<Sticker> = emptyList()
) {
    var name by remember(sticker.id) { mutableStateOf(sticker.name) }
    var tags by remember(sticker.id) { mutableStateOf(sticker.tags) }
    val tagDraft = remember(sticker.id) { mutableStateOf("") }
    var pack by remember(sticker.id) { mutableStateOf(sticker.pack) }
    var deletion by remember { mutableStateOf(false) }
    if (deletion) {
        AlertDialog(onDismissRequest = { deletion = false },
            title = { Text("Eliminar sticker") },
            text = { Text("Se eliminará de Stickit, incluidos sus archivos locales.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { deletion = false }) { Text("Cancelar") } })
    } else {
        AlertDialog(onDismissRequest = onDismiss,
            title = { Text("Editar sticker") },
            text = {
                Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it },
                        singleLine = true, label = { Text("Nombre") })
                    CapsuleEditor("Etiquetas", tags, { tags = it },
                        "Ej.: bravo, 😂, meme", tagDraft, tagLibrary)
                    PackSelector(value = pack, packages = packages,
                        onChange = { pack = it })
                    // Both actions share one compact row; accessible labels
                    // replace the two long captions on narrow phones.
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (onSendGif != null) {
                            OutlinedButton(onClick = onSendGif,
                                modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.Share, "Compartir GIF",
                                    Modifier.size(20.dp))
                            }
                        }
                        OutlinedButton(onClick = onArtwork,
                            modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.AutoFixHigh,
                                "Editar imagen y animación", Modifier.size(20.dp))
                        }
                    }
                    if (canUndo) {
                        TextButton(onClick = onUndo) { Text("Deshacer edición de imagen") }
                    }
                    if (playbackInfo != null) {
                        Text(playbackInfo, color = Secondary,
                            fontSize = 12.sp)
                    }
                    if (canReprocess) {
                        TextButton(onClick = onReprocess) { Text(reprocessLabel) }
                    }
                    TextButton(onClick = { deletion = true }) {
                        Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp)); Text("Eliminar sticker")
                    }
                }
            },
            confirmButton = { Button(onClick = {
                onSave(name, mergeCapsules(tags, tagDraft.value), pack)
            }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
    }
}

@Composable
fun ImportStickersDialog(count: Int, suggestedName: String,
    packages: List<String>, allowArtwork: Boolean = true,
    onDismiss: () -> Unit, onImport: (String, String, String, Boolean) -> Unit,
    tagLibrary: List<Sticker> = emptyList()) {
    var name by remember { mutableStateOf(suggestedName) }
    var tags by remember { mutableStateOf("") }
    val tagDraft = remember { mutableStateOf("") }
    var pack by remember { mutableStateOf("General") }
    var editAfterImport by remember(count) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (count == 1) "Guardar sticker" else "Importar $count stickers") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (count == 1) OutlinedTextField(name, { name = it },
                    label = { Text("Nombre") }, singleLine = true)
                CapsuleEditor("Etiquetas", tags, { tags = it },
                    "Ej.: risa, 😂, ❤️", tagDraft, tagLibrary)
                PackSelector(value = pack, packages = packages,
                    onChange = { pack = it })
                if (count == 1 && allowArtwork) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = editAfterImport,
                            onCheckedChange = { editAfterImport = it })
                        Column {
                            Text("Editar y recortar al guardar",
                                color = Ink, fontWeight = FontWeight.Medium,
                                fontSize = 13.sp)
                            Text("Abrir el editor con recorte de esquinas y bordes",
                                color = Secondary, fontSize = 11.sp)
                        }
                    }
                } else if (count > 1) Text("Se utilizará el nombre de cada archivo.",
                    color = Secondary, fontSize = 12.sp)
            }
        },
        confirmButton = { Button(onClick = {
            onImport(name, mergeCapsules(tags, tagDraft.value), pack, editAfterImport)
        }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

@Composable
private fun StickerTransparencyPattern(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val tile = 18.dp.toPx()
        drawRect(Color(0xFF242731))
        val columns = (size.width / tile).toInt() + 1
        val rows = (size.height / tile).toInt() + 1
        for (row in 0..rows) for (column in 0..columns) {
            if ((row + column) % 2 == 0) {
                drawRect(Color(0xFF353947),
                    topLeft = Offset(column * tile, row * tile),
                    size = Size(tile, tile))
            }
        }
    }
}

/**
 * Display only the real image rectangle. Import can add transparent margins
 * when fitting a photo into a square GIF; those margins must not be available
 * to crop handles and must not appear as extra editable image space.
 */
@Composable
private fun StickerSourcePreview(file: File, visible: StickerCropArea,
    modifier: Modifier = Modifier) {
    AndroidView(modifier = modifier, factory = { context ->
        object : ImageView(context) {
            fun updateVisibleMatrix() {
                val picture = drawable ?: return
                if (width <= 0 || height <= 0 ||
                    picture.intrinsicWidth <= 0 || picture.intrinsicHeight <= 0) return
                val originalW = picture.intrinsicWidth.toFloat()
                val originalH = picture.intrinsicHeight.toFloat()
                val matrix = android.graphics.Matrix()
                matrix.setRectToRect(
                    android.graphics.RectF(visible.left * originalW,
                        visible.top * originalH, visible.right * originalW,
                        visible.bottom * originalH),
                    android.graphics.RectF(0f, 0f,
                        width.toFloat(), height.toFloat()),
                    android.graphics.Matrix.ScaleToFit.FILL
                )
                imageMatrix = matrix
            }
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                updateVisibleMatrix()
            }
        }.apply {
            scaleType = ImageView.ScaleType.MATRIX
            try {
                val picture = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file))
                setImageDrawable(picture)
                (picture as? AnimatedImageDrawable)?.start()
                post { updateVisibleMatrix() }
            } catch (_: Exception) { setImageDrawable(null) }
        }
    })
}

/** Full-screen artwork workspace; crop selection follows visible photo bounds. */
@Composable
fun StickerArtworkDialog(file: File, hasUndo: Boolean,
    onDismiss: () -> Unit,
    onSave: (ArtworkEdits) -> Unit,
    onUndo: () -> Unit
) {
    var caption by remember(file.path) { mutableStateOf("") }
    var crop by remember(file.path) { mutableStateOf(StickerCropArea()) }
    var lockedSquare by remember(file.path) { mutableStateOf(false) }
    var rotation by remember(file.path) { mutableIntStateOf(0) }
    var mirror by remember(file.path) { mutableStateOf(false) }
    val geometry = remember(file.path, file.lastModified()) {
        StickerArtworkEditor.geometry(file)
    }

    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().imePadding()
                .windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.fillMaxWidth()
                    .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Cerrar editor")
                    }
                    Text("Editar sticker", modifier = Modifier.weight(1f),
                        fontSize = 20.sp, color = Ink, fontWeight = FontWeight.SemiBold)
                    Button(onClick = {
                        onSave(ArtworkEdits(caption = caption, rotate = rotation,
                            mirror = mirror, crop = crop, sourceBounds = geometry.bounds))
                    }, shape = RoundedCornerShape(14.dp)) {
                        Text("Guardar")
                    }
                }
                Text("Arrastra las esquinas para recortar o mueve la selección desde el centro.",
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 4.dp),
                    color = Secondary, fontSize = 12.sp, lineHeight = 17.sp)
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val photoWidth = minOf(maxWidth,
                        maxHeight * geometry.aspectRatio)
                    val photoHeight = photoWidth / geometry.aspectRatio
                    Box(Modifier.size(photoWidth, photoHeight)
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, Stroke, RoundedCornerShape(18.dp))) {
                        StickerTransparencyPattern(Modifier.fillMaxSize())
                        StickerSourcePreview(file, geometry.bounds,
                            Modifier.fillMaxSize().graphicsLayer {
                                scaleX = if (mirror) -1f else 1f
                                rotationZ = rotation.toFloat()
                            })
                        AndroidView(
                            factory = { context ->
                                StickerCropView(context).apply {
                                    onCropChange = { crop = it }
                                }
                            },
                            update = { view ->
                                view.lockSquare = lockedSquare
                                view.setCrop(crop)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column(Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Formato de recorte", color = Secondary, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = !lockedSquare,
                            onClick = { lockedSquare = false },
                            label = { Text("Libre") })
                        FilterChip(selected = lockedSquare,
                            onClick = {
                                if (!lockedSquare) {
                                    crop = if (crop == StickerCropArea())
                                        StickerArtworkEditor.suggestSquareCrop(file)
                                    else {
                                        // A 1:1 crop in a rectangular photo
                                        // has different normalized X/Y spans.
                                        val side = minOf(
                                            (crop.right - crop.left) * geometry.aspectRatio,
                                            crop.bottom - crop.top)
                                        val halfW = side / geometry.aspectRatio / 2f
                                        val halfH = side / 2f
                                        val cx = (crop.left + crop.right) / 2f
                                        val cy = (crop.top + crop.bottom) / 2f
                                        StickerCropArea(cx - halfW, cy - halfH,
                                            cx + halfW, cy + halfH)
                                    }
                                    lockedSquare = true
                                }
                            },
                            label = { Text("1:1") })
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            crop = StickerCropArea()
                            lockedSquare = false
                            rotation = 0
                            mirror = false
                        }) { Text("Restablecer", fontSize = 12.sp) }
                    }
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { rotation = (rotation + 90) % 360 },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(13.dp)) {
                            Icon(Icons.Outlined.RotateRight, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Girar")
                        }
                        OutlinedButton(onClick = { mirror = !mirror },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(13.dp)) {
                            Icon(Icons.Outlined.Flip, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Espejo")
                        }
                    }
                    OutlinedTextField(value = caption,
                        onValueChange = { caption = it.take(100) },
                        label = { Text("Añadir texto (opcional)") },
                        modifier = Modifier.fillMaxWidth(), maxLines = 2,
                        shape = RoundedCornerShape(14.dp))
                    if (hasUndo) {
                        TextButton(onClick = onUndo) {
                            Text("Restaurar versión anterior")
                        }
                    }
                    Text("El recorte se aplica a toda la animación sin modificar sus tiempos.",
                        modifier = Modifier.fillMaxWidth(), color = Secondary,
                        fontSize = 11.sp, lineHeight = 16.sp,
                        textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun PackNameDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf("Colección importada") }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text("Importar paquete ZIP") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Los stickers del archivo se agruparán en el mismo paquete.",
                    color = Secondary, fontSize = 13.sp)
                OutlinedTextField(name, onValueChange = { name = it },
                    label = { Text("Nombre del paquete") }, singleLine = true)
            }
        },
        confirmButton = { Button(onClick = { onConfirm(name) }) { Text("Importar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}
