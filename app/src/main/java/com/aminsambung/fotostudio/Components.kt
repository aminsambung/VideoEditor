package com.aminsambung.fotostudio

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: String,
    onChange: (Float) -> Unit,
    onFinish: () -> Unit,
    onReset: (() -> Unit)? = null
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 14.sp, color = Color.White)
            Box(Modifier.weight(1f))
            Text(display, fontSize = 14.sp, color = Color(0xFFFFD60A))
            if (onReset != null) TextButton(onClick = onReset) { Text("Reset") }
        }
        Slider(value = value, onValueChange = onChange, onValueChangeFinished = onFinish, valueRange = range)
    }
}

@Composable
fun AdjustPanel(
    state: EditState,
    defs: List<AdjustDef>,
    selKey: String,
    onSel: (String) -> Unit,
    onChange: (EditState) -> Unit,
    onFinish: () -> Unit
) {
    val def = defs.firstOrNull { it.key == selKey } ?: defs.first()
    Column {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(defs) { d ->
                val v = state.a(d.key).roundToInt()
                FilterChip(
                    selected = d.key == def.key,
                    onClick = { onSel(d.key) },
                    label = { Text(if (v != 0) "${d.label}  $v" else d.label) }
                )
            }
        }
        val v = state.a(def.key)
        SliderRow(
            label = def.label,
            value = v,
            range = def.min..100f,
            display = v.roundToInt().toString(),
            onChange = { onChange(state.setAdj(def.key, it.roundToInt().toFloat())) },
            onFinish = onFinish,
            onReset = {
                onChange(state.setAdj(def.key, 0f))
                onFinish()
            }
        )
    }
}

@Composable
fun FilterPicker(
    state: EditState,
    thumbs: Map<String, Bitmap>,
    onSelect: (String) -> Unit,
    onIntensity: (Float) -> Unit,
    onFinish: () -> Unit
) {
    Column {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(Filters.all) { f ->
                val sel = state.filterId == f.id
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable { onSelect(f.id) }
                ) {
                    val t = thumbs[f.id]
                    val shape = RoundedCornerShape(10.dp)
                    val mod = Modifier.size(76.dp).clip(shape)
                        .border(if (sel) 3.dp else 0.dp, Color(0xFFFFD60A), shape)
                    if (t != null) {
                        Image(
                            bitmap = t.asImageBitmap(), contentDescription = f.label,
                            modifier = mod, contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(mod.background(Color(0xFF2C2C2E)))
                    }
                    Text(
                        f.label, fontSize = 12.sp,
                        color = if (sel) Color(0xFFFFD60A) else Color.White,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
        if (state.filterId != "none") {
            SliderRow(
                label = "Intensitas", value = state.filterIntensity, range = 0f..100f,
                display = state.filterIntensity.roundToInt().toString(),
                onChange = onIntensity, onFinish = onFinish
            )
        }
    }
}

@Composable
fun GeometryPanel(state: EditState, apply: (EditState) -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = { apply(state.copy(rotation = (state.rotation + 1) % 4)) }) {
                Text("↻ Putar 90°")
            }
            OutlinedButton(onClick = { apply(state.copy(flipH = !state.flipH)) }) {
                Text("⇋ Balik")
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(Aspects.all) { a ->
                FilterChip(
                    selected = state.aspect == a.id,
                    onClick = { apply(state.copy(aspect = a.id)) },
                    label = { Text(a.label) }
                )
            }
        }
    }
}

val MarkColors = listOf(
    0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFD60A.toInt(), 0xFF34C759.toInt(),
    0xFF0A84FF.toInt(), 0xFFBF5AF2.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt()
)

@Composable
fun ColorRow(selected: Int, onPick: (Int) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(MarkColors) { c ->
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                    .border(
                        BorderStroke(if (c == selected) 3.dp else 1.dp, if (c == selected) Color(0xFFFFD60A) else Color.Gray),
                        CircleShape
                    )
                    .clickable { onPick(c) }
            )
        }
    }
}

val BandNames = listOf("Merah", "Oranye", "Kuning", "Hijau", "Aqua", "Biru", "Ungu", "Magenta")
val BandColors = listOf(
    0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFD60A.toInt(), 0xFF34C759.toInt(),
    0xFF5AC8FA.toInt(), 0xFF0A84FF.toInt(), 0xFFBF5AF2.toInt(), 0xFFFF2D92.toInt()
)

@Composable
fun HslPanel(
    state: EditState,
    band: Int,
    onBand: (Int) -> Unit,
    onChange: (EditState) -> Unit,
    onFinish: () -> Unit
) {
    Column {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items((0..7).toList()) { i ->
                FilterChip(
                    selected = band == i,
                    onClick = { onBand(i) },
                    label = { Text(BandNames[i]) },
                    leadingIcon = {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(BandColors[i])))
                    }
                )
            }
        }
        listOf("h" to "Rona (Hue)", "s" to "Saturasi", "l" to "Luminans").forEach { (k, label) ->
            val key = "hsl_${k}_$band"
            val v = state.a(key)
            SliderRow(
                label = label, value = v, range = -100f..100f, display = v.roundToInt().toString(),
                onChange = { onChange(state.setAdj(key, it.roundToInt().toFloat())) },
                onFinish = onFinish
            )
        }
    }
}

@Composable
fun FramePanel(
    state: EditState,
    apply: (EditState) -> Unit,
    onChange: (EditState) -> Unit,
    onFinish: () -> Unit
) {
    Column {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(
                listOf("none" to "Tanpa", "border" to "Garis Tepi", "polaroid" to "Polaroid", "round" to "Sudut Bulat")
            ) { (id, label) ->
                FilterChip(
                    selected = state.frame == id,
                    onClick = { apply(state.copy(frame = id)) },
                    label = { Text(label) }
                )
            }
        }
        if (state.frame != "none") {
            ColorRow(state.frameColor) { apply(state.copy(frameColor = it)) }
            SliderRow(
                "Ketebalan", state.frameSize, 1f..20f, "${state.frameSize.roundToInt()}%",
                { onChange(state.copy(frameSize = it)) }, onFinish
            )
        }
    }
}

@Composable
fun HistogramView(hist: IntArray, modifier: Modifier) {
    Canvas(modifier.background(Color(0x99000000))) {
        var mx = 1
        for (i in 0 until 768) if (hist[i] > mx) mx = hist[i]
        val cols = listOf(Color(0xAAFF3B30), Color(0xAA34C759), Color(0xAA0A84FF))
        for (ch in 0..2) {
            val path = androidx.compose.ui.graphics.Path()
            path.moveTo(0f, size.height)
            for (i in 0..255) {
                path.lineTo(i / 255f * size.width, size.height - hist[ch * 256 + i].toFloat() / mx * size.height)
            }
            path.lineTo(size.width, size.height)
            path.close()
            drawPath(path, cols[ch])
        }
    }
}
