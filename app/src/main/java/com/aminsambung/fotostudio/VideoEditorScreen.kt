package com.aminsambung.fotostudio

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private fun fmt(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun VideoEditorScreen(uri: Uri, onClose: () -> Unit) {
    val ctx = LocalContext.current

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
    LaunchedEffect(state) {
        delay(120)
        player.setVideoEffects(VideoFx.build(state))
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
        VideoExporter.export(ctx, uri, start, end, state, speed, mute,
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
                if (durationMs > 0) range = 0f..durationMs.toFloat()
            }) { Text("Reset", color = Color.White) }
            TextButton(onClick = { doExport() }, enabled = durationMs > 0 && progress < 0) {
                Text("Simpan", color = Color(0xFFFFD60A))
            }
        }

        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { c -> PlayerView(c).apply { this.player = player; useController = true } }
        )

        Column(Modifier.fillMaxWidth().background(Color(0xFF151517))) {
            Column(Modifier.padding(top = 8.dp)) {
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
                    3 -> Column {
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
                    4 -> GeometryPanel(state) { state = it }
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
                listOf("Potong", "Sesuaikan", "Filter", "Kecepatan", "Putar", "Audio").forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, fontSize = 13.sp) })
                }
            }
        }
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
