package com.aminsambung.fotostudio

import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

class MarkupState {
    var tool by mutableStateOf("pen")
    var color by mutableIntStateOf(0xFFFF3B30.toInt())
    var width by mutableFloatStateOf(0.012f)
    var emoji by mutableStateOf("⭐")
    val items = mutableStateListOf<MarkItem>()
    val curPts = mutableStateListOf<PointF>()
    var curShape by mutableStateOf<ShapeItem?>(null)
    var pendingText by mutableStateOf<PointF?>(null)
}

@Composable
fun MarkupLayer(ms: MarkupState, modifier: Modifier) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    fun norm(o: Offset) = PointF(
        (o.x / boxSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
        (o.y / boxSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
    )

    Canvas(
        modifier
            .onSizeChanged { boxSize = it }
            .pointerInput(ms.tool) {
                when (ms.tool) {
                    "pen", "marker" -> detectDragGestures(
                        onDragStart = { ms.curPts.clear(); ms.curPts.add(norm(it)) },
                        onDrag = { ch, _ -> ch.consume(); ms.curPts.add(norm(ch.position)) },
                        onDragEnd = {
                            val marker = ms.tool == "marker"
                            if (ms.curPts.isNotEmpty()) {
                                ms.items.add(
                                    Stroke(
                                        ms.curPts.toList(), ms.color,
                                        if (marker) ms.width * 3f else ms.width,
                                        if (marker) 100 else 255
                                    )
                                )
                            }
                            ms.curPts.clear()
                        },
                        onDragCancel = { ms.curPts.clear() }
                    )
                    "line", "arrow", "rect", "oval" -> detectDragGestures(
                        onDragStart = {
                            val p = norm(it)
                            ms.curShape = ShapeItem(ms.tool, p.x, p.y, p.x, p.y, ms.color, ms.width)
                        },
                        onDrag = { ch, _ ->
                            ch.consume()
                            val p = norm(ch.position)
                            ms.curShape = ms.curShape?.copy(x2 = p.x, y2 = p.y)
                        },
                        onDragEnd = {
                            ms.curShape?.let { ms.items.add(it) }
                            ms.curShape = null
                        },
                        onDragCancel = { ms.curShape = null }
                    )
                    "text" -> detectTapGestures(onTap = { ms.pendingText = norm(it) })
                    else -> detectTapGestures(onTap = {
                        val p = norm(it)
                        ms.items.add(TextItem(ms.emoji, p.x, p.y, 0xFFFFFFFF.toInt(), ms.width * 10f))
                    })
                }
            }
    ) {
        val preview = ArrayList<MarkItem>(ms.items)
        if (ms.curPts.isNotEmpty()) {
            val marker = ms.tool == "marker"
            preview.add(
                Stroke(
                    ms.curPts.toList(), ms.color,
                    if (marker) ms.width * 3f else ms.width, if (marker) 100 else 255
                )
            )
        }
        ms.curShape?.let { preview.add(it) }
        drawIntoCanvas { c -> Markup.draw(c.nativeCanvas, size.width, size.height, preview) }
    }
}

private val tools = listOf(
    "pen" to "Pena", "marker" to "Stabilo", "line" to "Garis", "arrow" to "Panah",
    "rect" to "Kotak", "oval" to "Oval", "text" to "Teks", "sticker" to "Stiker"
)
private val emojis = listOf("⭐", "❤️", "😀", "😍", "🔥", "👍", "🎉", "✨", "🌈", "📍", "💯", "🌸")

@Composable
fun MarkupPanel(ms: MarkupState) {
    Column {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(tools) { (id, label) ->
                FilterChip(selected = ms.tool == id, onClick = { ms.tool = id }, label = { Text(label) })
            }
        }
        ColorRow(ms.color) { ms.color = it }
        if (ms.tool == "sticker") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(emojis) { e ->
                    FilterChip(selected = ms.emoji == e, onClick = { ms.emoji = e }, label = { Text(e) })
                }
            }
        }
        SliderRow(
            label = if (ms.tool == "text" || ms.tool == "sticker") "Ukuran" else "Ketebalan",
            value = ms.width, range = 0.004f..0.04f,
            display = "", onChange = { ms.width = it }, onFinish = {}
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            TextButton(onClick = { if (ms.items.isNotEmpty()) ms.items.removeAt(ms.items.lastIndex) }) {
                Text("↶ Hapus terakhir")
            }
            TextButton(onClick = { ms.items.clear() }) { Text("Bersihkan semua") }
        }
    }
}
