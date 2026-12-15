package com.aminsambung.fotostudio

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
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
