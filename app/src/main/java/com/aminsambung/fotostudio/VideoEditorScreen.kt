package com.aminsambung.fotostudio

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private fun fmt(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun VideoEditorScreen(uri: Uri, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val player = remember {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    var durationMs by remember { mutableLongStateOf(0L) }
    var range by remember { mutableStateOf(0f..1f) }
    var state by remember { mutableStateOf(EditState()) }
    var selKey by remember { mutableStateOf("exposure") }
    var speed by remember { mutableFloatStateOf(1f) }
    var mute by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var progress by remember { mutableIntStateOf(-1) }
    val thumbs = remember { mutableStateMapOf<String, Bitmap>() }
    val rangeNow by rememberUpdatedState(range)

    var info by remember { mutableStateOf<VideoInfo?>(null) }
    var analysis by remember { mutableStateOf<VideoAnalysis?>(null) }
    var analyzing by remember { mutableIntStateOf(-1) }
    var analysisJob by remember { mutableStateOf<Job?>(null) }
    var stabLevel by remember { mutableIntStateOf(0) }
    var levelStrength by remember { mutableFloatStateOf(0f) }
    var blurAngle by remember { mutableFloatStateOf(0f) }
    var lut by remember { mutableStateOf<Effect?>(null) }
    var lutName by remember { mutableStateOf("") }
    var codec by remember { mutableStateOf("h264") }
    var quality by remember { mutableFloatStateOf(1.5f) }
    var tipsDialog by remember { mutableStateOf(false) }

    val lutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    try { LutParser.load(ctx, u) } catch (t: Throwable) { null }
                }
                if (res != null) {
                    lut = res
                    lutName = u.lastPathSegment ?: "LUT"
                } else {
                    Toast.makeText(ctx, "File LUT tidak valid (butuh .cube 3D)", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun effectsFor(offsetUs: Long): Pair<List<Effect>, List<Effect>> {
        val pre = ArrayList<Effect>()
        analysis?.let { a ->
            Stabilizer.create(a, stabLevel, offsetUs)?.let { pre.add(it) }
            Leveler.create(a, levelStrength.roundToInt(), offsetUs)?.let { pre.add(it) }
            MotionBlur.create(a, blurAngle.roundToInt(), info?.fps?.takeIf { it > 0f } ?: 30f, stabLevel, offsetUs)
                ?.let { pre.add(it) }
        }
        val post = ArrayList<Effect>()
        lut?.let { post.add(it) }
        return pre to post
    }

    fun startAnalysis() {
        if (analyzing >= 0 || durationMs <= 0) return
        player.pause()
        analyzing = 0
        val st = range.start.toLong()
        val en = range.endInclusive.toLong()
        analysisJob = scope.launch {
            val res = withContext(Dispatchers.IO) {
                try {
                    VideoTools.analyze(ctx, uri, st, en, { analyzing = it }, { !isActive })
                } catch (t: Throwable) {
                    null
                }
            }
            analyzing = -1
            if (res != null) {
                analysis = res
                if (stabLevel == 0) stabLevel = 2
                Toast.makeText(ctx, "Analisa selesai (${res.durationSec.roundToInt()} detik)", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(ctx, "Analisa dibatalkan atau gagal", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler { onClose() }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(st: Int) {
                if (st == Player.STATE_READY && durationMs == 0L && player.duration > 0) {
                    durationMs = player.duration
                    range = 0f..durationMs.toFloat()
                }
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    // ulang di rentang trim
    LaunchedEffect(Unit) {
        while (true) {
            delay(100)
            if (player.isPlaying && player.currentPosition >= rangeNow.endInclusive.toLong() && durationMs > 0) {
                player.seekTo(rangeNow.start.toLong())
            }
        }
    }
    LaunchedEffect(state, analysis, stabLevel, levelStrength, blurAngle, lut) {
        delay(150)
        val (pre, post) = effectsFor(0L)
        player.setVideoEffects(VideoFx.build(state, pre, post))
    }
    LaunchedEffect(uri) {
        val i = withContext(Dispatchers.IO) { VideoTools.info(ctx, uri) }
        info = i
        if (i.hdr) codec = "h265"
    }
    LaunchedEffect(speed) { player.setPlaybackSpeed(speed) }
    LaunchedEffect(mute) { player.volume = if (mute) 0f else 1f }

    LaunchedEffect(uri) {
        val made = withContext(Dispatchers.Default) {
            try {
                val r = MediaMetadataRetriever()
                r.setDataSource(ctx, uri)
                val frame = r.getFrameAtTime(0) ?: return@withContext emptyList()
                r.release()
                val k = 160f / maxOf(frame.width, frame.height)
                val small = Bitmap.createScaledBitmap(
                    frame, (frame.width * k).roundToInt().coerceAtLeast(1),
                    (frame.height * k).roundToInt().coerceAtLeast(1), true
                )
                Filters.all.map { it.id to PhotoProcessor.applyTone(small, EditState(filterId = it.id)) }
            } catch (e: Throwable) {
                emptyList()
            }
        }
        made.forEach { thumbs[it.first] = it.second }
    }

    fun doExport() {
        player.pause()
        progress = 0
        val start = range.start.toLong()
        val end = if (range.endInclusive >= durationMs - 100) C.TIME_END_OF_SOURCE else range.endInclusive.toLong()
        val (pre, post) = effectsFor(start * 1000L)
        val base = info?.bitrate?.takeIf { it > 0 } ?: 20_000_000
        val mult = quality * (if (codec == "h265") 0.75f else 1f)
        val bitrate = (base * mult).toInt().coerceIn(2_000_000, 120_000_000)
        VideoExporter.export(ctx, uri, start, end, state, speed, mute, pre, post, codec, bitrate,
            onProgress = { progress = it },
            onResult = { res ->
                progress = -1
                Toast.makeText(
                    ctx,
                    if (res.isSuccess) "Video tersimpan di Galeri (Movies/FotoStudio)"
                    else "Gagal mengekspor video: ${res.exceptionOrNull()?.message ?: ""}",
                    Toast.LENGTH_LONG
                ).show()
            })
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text("Batal", color = Color.White) }
            Box(Modifier.weight(1f))
            TextButton(onClick = {
                state = EditState(); speed = 1f; mute = false
                stabLevel = 0; levelStrength = 0f; blurAngle = 0f; lut = null; lutName = ""
                if (durationMs > 0) range = 0f..durationMs.toFloat()
            }) { Text("Reset", color = Color.White) }
            TextButton(onClick = {
                val pos = player.currentPosition
                val st = state
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        try {
                            val r = MediaMetadataRetriever()
                            r.setDataSource(ctx, uri)
                            val fr = r.getFrameAtTime(pos * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                            r.release()
                            if (fr == null) false
                            else Storage.savePhoto(ctx, PhotoProcessor.render(fr, st), "jpg", 95) != null
                        } catch (e: Throwable) {
                            false
                        }
                    }
                    Toast.makeText(
                        ctx, if (ok) "Frame tersimpan sebagai foto" else "Gagal mengambil frame",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }) { Text("📷 Frame", color = Color.White) }
            TextButton(onClick = { doExport() }, enabled = durationMs > 0 && progress < 0) {
                Text("Simpan", color = Color(0xFFFFD60A))
            }
        }

        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { c -> PlayerView(c).apply { this.player = player; useController = true } }
        )

        Column(Modifier.fillMaxWidth().background(Color(0xFF151517))) {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                when (tab) {
                    0 -> Column(Modifier.padding(horizontal = 16.dp)) {
                        if (durationMs > 0) {
                            Row {
                                Text("Awal ${fmt(range.start.toLong())}", color = Color.White, fontSize = 13.sp)
                                Box(Modifier.weight(1f))
                                Text(
                                    "Durasi ${fmt((range.endInclusive - range.start).toLong())}",
                                    color = Color(0xFFFFD60A), fontSize = 13.sp
                                )
                                Box(Modifier.weight(1f))
                                Text("Akhir ${fmt(range.endInclusive.toLong())}", color = Color.White, fontSize = 13.sp)
                            }
                            RangeSlider(
                                value = range,
                                onValueChange = { range = it },
                                valueRange = 0f..durationMs.toFloat(),
                                onValueChangeFinished = { player.seekTo(range.start.toLong()) }
                            )
                            Text(
                                "Geser ujung kiri/kanan untuk memangkas. Hasil disimpan sebagai klip baru.",
                                color = Color.Gray, fontSize = 11.sp
                            )
                        } else {
                            Text("Memuat video…", color = Color.White)
                        }
                    }
                    1 -> AdjustPanel(
                        state, Adjusts.video, selKey, { selKey = it }, { state = it }, {}
                    )
                    2 -> FilterPicker(
                        state, thumbs,
                        onSelect = { state = state.copy(filterId = it, filterIntensity = 100f) },
                        onIntensity = { state = state.copy(filterIntensity = it.roundToInt().toFloat()) },
                        onFinish = {}
                    )
                    5 -> Column {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(listOf(0.25f, 0.5f, 0.75f, 1f, 1.5f, 2f, 3f, 4f)) { v ->
                                FilterChip(
                                    selected = speed == v, onClick = { speed = v },
                                    label = { Text(if (v == 1f) "Normal" else "${v}x") }
                                )
                            }
                        }
                        SliderRow(
                            "Kecepatan", speed, 0.25f..4f, "%.2fx".format(speed),
                            { speed = (it * 20f).roundToInt() / 20f }, {}
                        )
                    }
                    6 -> GeometryPanel(state) { state = it }
                    3 -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Text("LUT warna 3D (.cube)", color = Color.White, fontSize = 14.sp)
                        Text(
                            "Impor LUT dari DaVinci Resolve, Premiere, atau paket LUT sinematik untuk color grading tingkat lanjut. " +
                                "Untuk video HDR gunakan LUT khusus HDR.",
                            color = Color.Gray, fontSize = 11.sp, modifier = Modifier.padding(vertical = 6.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = { lutPicker.launch(arrayOf("*/*")) }) { Text("Impor LUT") }
                            if (lut != null) {
                                OutlinedButton(onClick = { lut = null; lutName = "" }) { Text("Hapus LUT") }
                            }
                        }
                        if (lut != null) Text("Aktif: $lutName", color = Color(0xFFFFD60A), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    4 -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        if (analyzing >= 0) {
                            Text("Menganalisa gerak & eksposur… $analyzing%", color = Color.White, fontSize = 13.sp)
                            LinearProgressIndicator(
                                progress = { analyzing / 100f },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            )
                            OutlinedButton(onClick = { analysisJob?.cancel() }) { Text("Batalkan") }
                        } else {
                            Button(onClick = { startAnalysis() }, enabled = durationMs > 0) {
                                Text(if (analysis == null) "Analisa Video" else "Analisa Ulang (rentang trim)")
                            }
                            Text(
                                if (analysis == null) "Analisa membaca gerak kamera dan perubahan eksposur/warna pada rentang trim (maks 120 detik). Proses butuh beberapa saat."
                                else "Terganalisa: ${analysis!!.durationSec.roundToInt()} detik dari rentang trim.",
                                color = Color.Gray, fontSize = 11.sp, modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                        if (analysis != null) {
                            Text("Stabilisasi", color = Color.White, fontSize = 14.sp)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items((0..4).toList()) { i ->
                                    FilterChip(
                                        selected = stabLevel == i, onClick = { stabLevel = i },
                                        label = { Text(Stabilizer.labels[i]) }
                                    )
                                }
                            }
                            if (stabLevel > 0) {
                                Text(
                                    "Tepi gambar dipangkas hingga ±${Stabilizer.cropPercent[stabLevel]}% (zoom otomatis).",
                                    color = Color.Gray, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            SliderRow(
                                "Konsistensi Eksposur & Warna", levelStrength, 0f..100f,
                                "${levelStrength.roundToInt()}",
                                { levelStrength = it.roundToInt().toFloat() }, {}
                            )
                            Text(
                                "Meratakan eksposur yang naik-turun (auto-exposure goyah, kedipan) dan pergeseran warna. " +
                                    "Jangan terlalu tinggi bila adegan memang berubah terang.",
                                color = Color.Gray, fontSize = 11.sp
                            )
                            SliderRow(
                                "Motion Blur (sudut shutter)", blurAngle, 0f..360f,
                                if (blurAngle.roundToInt() == 0) "Mati" else "${blurAngle.roundToInt()}°",
                                { blurAngle = (it / 15f).roundToInt() * 15f }, {}
                            )
                            Text(
                                "Mensimulasikan blur dari gerak kamera (pan/goyang), bukan gerak objek. 180° = rasa film. " +
                                    "Terasa paling baik pada klip yang direkam dengan shutter cepat.",
                                color = Color.Gray, fontSize = 11.sp
                            )
                        }
                    }
                    8 -> Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Text("Sumber: ${info?.summary() ?: "membaca…"}", color = Color.White, fontSize = 13.sp)
                        Text("Codec", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = codec == "h264", onClick = { codec = "h264" }, label = { Text("H.264 (kompatibel)") })
                            FilterChip(selected = codec == "h265", onClick = { codec = "h265" }, label = { Text("H.265/HEVC") })
                        }
                        Text("Kualitas (bitrate relatif sumber)", color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1f to "Standar", 1.5f to "Tinggi", 2f to "Maksimum").forEach { (v, l) ->
                                FilterChip(selected = quality == v, onClick = { quality = v }, label = { Text(l) })
                            }
                        }
                        if (info?.hdr == true) {
                            Text(
                                "Sumber ini HDR. H.265 dipilih otomatis agar rentang dinamis terjaga. Efek warna pada HDR bersifat eksperimental; " +
                                    "jika ekspor gagal, coba H.264.",
                                color = Color(0xFFFFD60A), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        OutlinedButton(onClick = { tipsDialog = true }, modifier = Modifier.padding(top = 8.dp)) {
                            Text("Tips rekam: motion blur, HDR, stabilisasi")
                        }
                    }
                    else -> Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Bisukan audio", color = Color.White)
                        Box(Modifier.weight(1f))
                        Switch(checked = mute, onCheckedChange = { mute = it })
                    }
                }
            }
            ScrollableTabRow(selectedTabIndex = tab, containerColor = Color(0xFF151517), edgePadding = 0.dp) {
                listOf("Potong", "Sesuaikan", "Filter", "LUT", "Stabil", "Kecepatan", "Putar", "Audio", "Ekspor").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, fontSize = 13.sp) })
                }
            }
        }
    }

    if (tipsDialog) {
        AlertDialog(
            onDismissRequest = { tipsDialog = false },
            title = { Text("Tips rekam agar hasil terasa sinematik") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Motion blur ala film", fontSize = 14.sp)
                    Text(
                        "Blur gerak asli hanya terekam saat syuting. Slider Motion Blur di tab Stabil hanya mensimulasikan blur dari gerak kamera (bukan gerak objek). Untuk hasil terbaik rekam dengan aturan shutter 180°: " +
                            "shutter = 1/(2×fps), yaitu 1/48 untuk 24 fps, 1/60 untuk 30 fps, 1/120 untuk 60 fps. " +
                            "Pakai mode Pro/Manual (atau app seperti Blackmagic Camera / Open Camera), kunci ISO rendah, " +
                            "dan di cahaya terang pasang filter ND agar shutter tidak naik ke 1/1000.",
                        fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp)
                    )
                    Text("HDR / 10-bit", fontSize = 14.sp)
                    Text(
                        "Rekam dalam 10-bit HLG/HDR10 bila kamera mendukung, lalu ekspor dengan H.265 dan kualitas Tinggi. " +
                            "Rentang dinamis dan ruang color grading jauh lebih besar dibanding 8-bit.",
                        fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp)
                    )
                    Text("Stabilisasi", fontSize = 14.sp)
                    Text(
                        "Stabilisasi software memangkas tepi gambar dan tidak menggantikan stabilisasi sensor/OIS. " +
                            "Gabungkan: stabilisasi kamera aktif saat merekam, lalu Ringan–Sedang di tab Stabil.",
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = { TextButton(onClick = { tipsDialog = false }) { Text("Mengerti") } }
        )
    }

    if (progress >= 0) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Mengekspor video…") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("$progress%", modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {}
        )
    }
}
