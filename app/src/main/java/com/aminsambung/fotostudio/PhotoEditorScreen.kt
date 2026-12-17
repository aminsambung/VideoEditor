package com.aminsambung.fotostudio

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun PhotoEditorScreen(uri: Uri, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var original by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf(EditState()) }
    var committed by remember { mutableStateOf(EditState()) }
    val undo = remember { mutableStateListOf<EditState>() }
    val redo = remember { mutableStateListOf<EditState>() }
    var processed by remember { mutableStateOf<Bitmap?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    var selKey by remember { mutableStateOf("exposure") }
    var saving by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    var textInput by remember { mutableStateOf("") }
    val thumbs = remember { mutableStateMapOf<String, Bitmap>() }
    val ms = remember { MarkupState() }
    var hslBand by remember { mutableIntStateOf(0) }
    var fxKey by remember { mutableStateOf("grain") }
    var showHist by remember { mutableStateOf(false) }
    var hist by remember { mutableStateOf<IntArray?>(null) }
    var saveDialog by remember { mutableStateOf(false) }
    var fmt by remember { mutableStateOf("jpg") }
    var quality by remember { mutableFloatStateOf(92f) }
    var maxDim by remember { mutableIntStateOf(3072) }

    fun applyNow(n: EditState) {
        undo.add(state); redo.clear(); state = n; committed = n
    }
    fun finish() {
        if (committed != state) { undo.add(committed); redo.clear(); committed = state }
    }
    fun doUndo() {
        if (undo.isNotEmpty()) { redo.add(state); state = undo.removeAt(undo.lastIndex); committed = state }
    }
    fun doRedo() {
        if (redo.isNotEmpty()) { undo.add(state); state = redo.removeAt(redo.lastIndex); committed = state }
    }

    BackHandler { onClose() }

    LaunchedEffect(uri) {
        try {
            original = withContext(Dispatchers.IO) { PhotoProcessor.load(ctx, uri, 1280) }
        } catch (e: Throwable) {
            failed = true
        }
    }
    LaunchedEffect(original) {
        val o = original ?: return@LaunchedEffect
        val made = withContext(Dispatchers.Default) {
            val k = 160f / maxOf(o.width, o.height)
            val small = Bitmap.createScaledBitmap(
                o, (o.width * k).roundToInt().coerceAtLeast(1), (o.height * k).roundToInt().coerceAtLeast(1), true
            )
            Filters.all.map { it.id to PhotoProcessor.applyTone(small, EditState(filterId = it.id)) }
        }
        made.forEach { thumbs[it.first] = it.second }
    }
    LaunchedEffect(original, state) {
        val o = original ?: return@LaunchedEffect
        delay(25)
        val res = withContext(Dispatchers.Default) {
            val b = PhotoProcessor.render(o, state)
            b to PhotoProcessor.histogram(b)
        }
        processed = res.first
        hist = res.second
    }

    fun save() {
        if (saving) return
        saving = true
        val snapshot = state
        val marks = ms.items.toList()
        val md = maxDim
        val ff = fmt
        val qq = quality.roundToInt()
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val full = PhotoProcessor.load(ctx, uri, md)
                    var out = PhotoProcessor.render(full, snapshot)
                    if (marks.isNotEmpty()) out = PhotoProcessor.withMarkup(out, marks)
                    Storage.savePhoto(ctx, out, ff, qq) != null
                } catch (e: Throwable) {
                    false
                }
            }
            saving = false
            Toast.makeText(
                ctx, if (ok) "Tersimpan di Galeri (Pictures/FotoStudio)" else "Gagal menyimpan foto",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        // ---- bar atas
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onClose) { Text("Batal", color = Color.White) }
            Box(Modifier.weight(1f))
            TextButton(onClick = { doUndo() }, enabled = undo.isNotEmpty()) { Text("↶", fontSize = 20.sp) }
            TextButton(onClick = { doRedo() }, enabled = redo.isNotEmpty()) { Text("↷", fontSize = 20.sp) }
            Box {
                TextButton(onClick = { menu = true }) { Text("⋯", fontSize = 22.sp, color = Color.White) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Salin Edit") }, onClick = {
                        menu = false
                        EditClipboard.adjust = state.adjust
                        EditClipboard.filterId = state.filterId
                        EditClipboard.filterIntensity = state.filterIntensity
                        Toast.makeText(ctx, "Edit disalin", Toast.LENGTH_SHORT).show()
                    })
                    DropdownMenuItem(text = { Text("Tempel Edit") }, onClick = {
                        menu = false
                        val a = EditClipboard.adjust
                        if (a == null) {
                            Toast.makeText(ctx, "Belum ada edit yang disalin", Toast.LENGTH_SHORT).show()
                        } else {
                            applyNow(
                                state.copy(
                                    adjust = a, filterId = EditClipboard.filterId,
                                    filterIntensity = EditClipboard.filterIntensity
                                )
                            )
                        }
                    })
                    DropdownMenuItem(text = { Text(if (showHist) "Sembunyikan Histogram" else "Tampilkan Histogram") }, onClick = {
                        menu = false
                        showHist = !showHist
                    })
                    DropdownMenuItem(text = { Text("Kembalikan ke Asli") }, onClick = {
                        menu = false
                        applyNow(EditState())
                        ms.items.clear()
                    })
                }
            }
            TextButton(onClick = { saveDialog = true }, enabled = !saving && original != null) {
                Text(if (saving) "Menyimpan…" else "Simpan", color = Color(0xFFFFD60A))
            }
        }

        // ---- area gambar
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            val shown = if (comparing) original else processed
            if (failed) {
                Text("Gagal membuka foto", color = Color.White)
            } else if (shown == null) {
                CircularProgressIndicator()
            } else {
                val img = remember(shown) { shown.asImageBitmap() }
                Box(
                    Modifier.aspectRatio(shown.width.toFloat() / shown.height)
                        .pointerInput(tab) {
                            if (tab != 6) {
                                detectTapGestures(onPress = {
                                    comparing = true
                                    tryAwaitRelease()
                                    comparing = false
                                })
                            }
                        }
                ) {
                    Image(bitmap = img, contentDescription = null, modifier = Modifier.fillMaxSize())
                    if (tab == 6 && !comparing) MarkupLayer(ms, Modifier.fillMaxSize())
                    if (showHist && !comparing) {
                        hist?.let {
                            HistogramView(it, Modifier.align(Alignment.BottomStart).padding(6.dp).size(120.dp, 56.dp))
                        }
                    }
                }
            }
        }
        if (tab != 6) {
            Text(
                "Tahan foto untuk membandingkan dengan asli",
                color = Color.Gray, fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }

        // ---- panel bawah
        Column(Modifier.fillMaxWidth().background(Color(0xFF151517))) {
            Column(Modifier.padding(top = 8.dp)) {
                when (tab) {
                    0 -> Column {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item {
                                AssistChip(onClick = {
                                    original?.let { applyNow(state.copy(adjust = state.adjust + PhotoProcessor.autoEnhance(it))) }
                                }, label = { Text("✨ Tingkatkan") })
                            }
                            item {
                                AssistChip(onClick = {
                                    original?.let { applyNow(state.copy(adjust = state.adjust + PhotoProcessor.autoWb(it))) }
                                }, label = { Text("🎨 Auto Warna") })
                            }
                            items(Recipes.all) { r ->
                                AssistChip(onClick = {
                                    applyNow(state.copy(adjust = r.values, filterId = r.filterId))
                                }, label = { Text(r.label) })
                            }
                            item {
                                AssistChip(onClick = { applyNow(state.copy(adjust = emptyMap())) },
                                    label = { Text("Reset") })
                            }
                        }
                        AdjustPanel(
                            state, Adjusts.all, selKey, { selKey = it },
                            { state = it }, { finish() }
                        )
                    }
                    1 -> FilterPicker(
                        state, thumbs,
                        onSelect = { applyNow(state.copy(filterId = it, filterIntensity = 100f)) },
                        onIntensity = { state = state.copy(filterIntensity = it.roundToInt().toFloat()) },
                        onFinish = { finish() }
                    )
                    2 -> HslPanel(state, hslBand, { hslBand = it }, { state = it }, { finish() })
                    3 -> AdjustPanel(state, FxDefs.all, fxKey, { fxKey = it }, { state = it }, { finish() })
                    4 -> Column {
                        GeometryPanel(state) { applyNow(it) }
                        SliderRow(
                            "Luruskan", state.straighten, -30f..30f,
                            "${state.straighten.roundToInt()}°",
                            { state = state.copy(straighten = it.roundToInt().toFloat()) }, { finish() }
                        )
                        SliderRow(
                            "Zoom", state.zoom, 1f..3f, "%.1fx".format(state.zoom),
                            { state = state.copy(zoom = it) }, { finish() }
                        )
                    }
                    5 -> FramePanel(state, { applyNow(it) }, { state = it }, { finish() })
                    else -> MarkupPanel(ms)
                }
            }
            ScrollableTabRow(selectedTabIndex = tab, containerColor = Color(0xFF151517), edgePadding = 0.dp) {
                listOf("Sesuaikan", "Filter", "Warna", "Efek", "Potong", "Bingkai", "Markah").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, fontSize = 13.sp) })
                }
            }
        }
    }

    if (saveDialog) {
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("Simpan foto") },
            text = {
                Column {
                    Text("Format")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("jpg" to "JPEG", "png" to "PNG", "webp" to "WebP").forEach { (k, l) ->
                            FilterChip(selected = fmt == k, onClick = { fmt = k }, label = { Text(l) })
                        }
                    }
                    if (fmt != "png") {
                        Text("Kualitas ${quality.roundToInt()}", modifier = Modifier.padding(top = 8.dp))
                        Slider(value = quality, onValueChange = { quality = it }, valueRange = 50f..100f)
                    }
                    Text("Ukuran", modifier = Modifier.padding(top = 8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(3072 to "Tinggi", 2048 to "Sedang", 1080 to "Kecil").forEach { (k, l) ->
                            FilterChip(selected = maxDim == k, onClick = { maxDim = k }, label = { Text(l) })
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { saveDialog = false; save() }) { Text("Simpan") } },
            dismissButton = { TextButton(onClick = { saveDialog = false }) { Text("Batal") } }
        )
    }

    if (ms.pendingText != null) {
        AlertDialog(
            onDismissRequest = { ms.pendingText = null; textInput = "" },
            title = { Text("Tambah teks") },
            text = { OutlinedTextField(value = textInput, onValueChange = { textInput = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    val p = ms.pendingText
                    if (p != null && textInput.isNotBlank()) {
                        ms.items.add(TextItem(textInput, p.x, p.y, ms.color, ms.width * 5f))
                    }
                    ms.pendingText = null; textInput = ""
                }) { Text("Tambah") }
            },
            dismissButton = {
                TextButton(onClick = { ms.pendingText = null; textInput = "" }) { Text("Batal") }
            }
        )
    }
}
