package com.aminsambung.fotostudio

import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.Effect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.SingleColorLut
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

data class VideoInfo(
    val width: Int,
    val height: Int,
    val fps: Float,
    val bitrate: Int,
    val hdr: Boolean,
    val hdrLabel: String
) {
    fun summary(): String {
        val res = if (width > 0) "${width}×${height}" else "resolusi ?"
        val f = if (fps > 0) " · ${fps.roundToInt()} fps" else ""
        val b = if (bitrate > 0) " · %.1f Mbps".format(bitrate / 1_000_000f) else ""
        return "$res$f$b · $hdrLabel"
    }
}

/** Hasil analisa: jalur gerak kamera kumulatif (dalam fraksi frame) + rata-rata warna per sampel. */
class VideoAnalysis(
    val startUs: Long,
    val stepUs: Long,
    val n: Int,
    val px: FloatArray,
    val py: FloatArray,
    val r: FloatArray,
    val g: FloatArray,
    val b: FloatArray
) {
    val durationSec: Float get() = n * stepUs / 1_000_000f
}

object VideoTools {

    fun info(ctx: Context, uri: Uri): VideoInfo {
        var w = 0; var h = 0; var fps = 0f; var br = 0; var transfer = -1
        try {
            val ex = MediaExtractor()
            ex.setDataSource(ctx, uri, null)
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/")) continue
                if (f.containsKey(MediaFormat.KEY_WIDTH)) w = f.getInteger(MediaFormat.KEY_WIDTH)
                if (f.containsKey(MediaFormat.KEY_HEIGHT)) h = f.getInteger(MediaFormat.KEY_HEIGHT)
                if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    fps = try { f.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                    catch (e: Exception) { f.getFloat(MediaFormat.KEY_FRAME_RATE) }
                }
                if (f.containsKey(MediaFormat.KEY_BIT_RATE)) br = f.getInteger(MediaFormat.KEY_BIT_RATE)
                if (f.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) transfer = f.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                break
            }
            ex.release()
        } catch (e: Exception) {
        }
        if (br <= 0) {
            try {
                val r = MediaMetadataRetriever()
                r.setDataSource(ctx, uri)
                br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
                r.release()
            } catch (e: Exception) {
            }
        }
        val label = when (transfer) {
            MediaFormat.COLOR_TRANSFER_ST2084 -> "HDR10/PQ"
            MediaFormat.COLOR_TRANSFER_HLG -> "HDR HLG"
            else -> "SDR"
        }
        return VideoInfo(w, h, fps, br, transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG, label)
    }

    /** Analisa gerak kamera + eksposur/warna pada rentang [startMs, endMs] (maks 120 detik). */
    fun analyze(
        ctx: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        onProgress: (Int) -> Unit,
        cancelled: () -> Boolean
    ): VideoAnalysis? {
        val ret = MediaMetadataRetriever()
        try {
            ret.setDataSource(ctx, uri)
            val vw = ret.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            val vh = ret.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            val rot = ret.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val dur = ret.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val ow = if (rot == 90 || rot == 270) vh else vw
            val oh = if (rot == 90 || rot == 270) vw else vh
            val s = startMs.coerceAtLeast(0L)
            val e = (if (endMs <= 0L || endMs > dur) dur else endMs).coerceAtMost(s + 120_000L)
            val step = 66L
            val n = (((e - s) / step).toInt() + 1).coerceAtLeast(2)
            val aw = 192
            val ah = (aw * oh / ow.toFloat()).roundToInt().coerceAtLeast(32)

            val px = FloatArray(n); val py = FloatArray(n)
            val mr = FloatArray(n); val mg = FloatArray(n); val mb = FloatArray(n)
            var prev: IntArray? = null
            var pw = 0; var ph = 0
            var lr = 0.5f; var lg = 0.5f; var lb = 0.5f

            for (i in 0 until n) {
                if (cancelled()) return null
                val tUs = (s + i * step) * 1000L
                val bmp = ret.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST, aw, ah)
                var dx = 0f; var dy = 0f
                if (bmp != null) {
                    val w = bmp.width; val h = bmp.height
                    val pix = IntArray(w * h)
                    bmp.getPixels(pix, 0, w, 0, 0, w, h)
                    val gray = IntArray(w * h)
                    var sr = 0L; var sg = 0L; var sb = 0L; var cnt = 0
                    for (k in pix.indices) {
                        val c = pix[k]
                        val rr = (c shr 16) and 255; val gg = (c shr 8) and 255; val bb = c and 255
                        gray[k] = (299 * rr + 587 * gg + 114 * bb) / 1000
                        if (k % 3 == 0) { sr += rr; sg += gg; sb += bb; cnt++ }
                    }
                    if (cnt > 0) {
                        lr = sr / (cnt * 255f); lg = sg / (cnt * 255f); lb = sb / (cnt * 255f)
                    }
                    val p = prev
                    if (p != null && pw == w && ph == h) {
                        val d = estimate(p, gray, w, h, 12)
                        dx = d[0] / w; dy = d[1] / h
                    }
                    prev = gray; pw = w; ph = h
                    bmp.recycle()
                }
                mr[i] = lr; mg[i] = lg; mb[i] = lb
                px[i] = (if (i > 0) px[i - 1] else 0f) + dx
                py[i] = (if (i > 0) py[i - 1] else 0f) + dy
                onProgress(((i + 1) * 100f / n).toInt())
            }
            return VideoAnalysis(s * 1000L, step * 1000L, n, px, py, mr, mg, mb)
        } finally {
            ret.release()
        }
    }

    /** Pergeseran isi gambar (piksel) dari frame sebelumnya ke frame sekarang, via block matching + sub-piksel. */
    private fun estimate(prev: IntArray, cur: IntArray, w: Int, h: Int, range: Int): FloatArray {
        val m = range + 2
        if (h - 2 * m <= 4 || w - 2 * m <= 4) return floatArrayOf(0f, 0f)
        val side = 2 * range + 1
        val sad = IntArray(side * side)
        var best = Int.MAX_VALUE
        var bestIdx = 0
        var total = 0L
        for (sy in -range..range) {
            for (sx in -range..range) {
                var acc = 0
                var y = m
                while (y < h - m) {
                    val row = y * w
                    val prow = (y + sy) * w + sx
                    var x = m
                    while (x < w - m) {
                        acc += abs(cur[row + x] - prev[prow + x])
                        x += 2
                    }
                    y += 2
                }
                val idx = (sy + range) * side + (sx + range)
                sad[idx] = acc
                total += acc
                if (acc < best) { best = acc; bestIdx = idx }
            }
        }
        val mean = total.toFloat() / sad.size
        if (best > 0.92f * mean) return floatArrayOf(0f, 0f)
        val mx = bestIdx % side
        val my = bestIdx / side
        fun par(a: Float, b: Float, c: Float): Float {
            val d = a - 2f * b + c
            return if (d > 0f) (0.5f * (a - c) / d).coerceIn(-1f, 1f) else 0f
        }
        val ox = if (mx in 1 until side - 1)
            par(sad[bestIdx - 1].toFloat(), sad[bestIdx].toFloat(), sad[bestIdx + 1].toFloat()) else 0f
        val oy = if (my in 1 until side - 1)
            par(sad[bestIdx - side].toFloat(), sad[bestIdx].toFloat(), sad[bestIdx + side].toFloat()) else 0f
        val sx = mx - range + ox
        val sy = my - range + oy
        return floatArrayOf(-sx, -sy)
    }
}

object Smooth {
    fun gauss(src: FloatArray, radius: Int): FloatArray {
        val n = src.size
        if (radius < 1 || n == 0) return src.copyOf()
        val sigma = radius / 2.5f
        val k = FloatArray(2 * radius + 1) {
            val d = (it - radius).toFloat()
            exp(-(d * d) / (2f * sigma * sigma))
        }
        val sum = k.sum()
        for (i in k.indices) k[i] /= sum
        val out = FloatArray(n)
        for (i in 0 until n) {
            var acc = 0f
            for (j in k.indices) acc += k[j] * src[(i + j - radius).coerceIn(0, n - 1)]
            out[i] = acc
        }
        return out
    }
}

internal fun sampleAt(arr: FloatArray, pos: Float): Float {
    val i0 = floor(pos).toInt().coerceIn(0, arr.size - 1)
    val i1 = (i0 + 1).coerceAtMost(arr.size - 1)
    val f = (pos - i0).coerceIn(0f, 1f)
    return arr[i0] * (1f - f) + arr[i1] * f
}

class StabilizeTransform(
    private val a: VideoAnalysis,
    private val cx: FloatArray,
    private val cy: FloatArray,
    private val zoom: Float,
    private val offsetUs: Long
) : MatrixTransformation {
    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val pos = (presentationTimeUs + offsetUs - a.startUs).toFloat() / a.stepUs
        val x = sampleAt(cx, pos)
        val y = sampleAt(cy, pos)
        val m = Matrix()
        m.setScale(zoom, zoom)
        m.postTranslate(x * 2f, -y * 2f)
        return m
    }
}

class LevelTransform(
    private val a: VideoAnalysis,
    private val gr: FloatArray,
    private val gg: FloatArray,
    private val gb: FloatArray,
    private val offsetUs: Long
) : RgbMatrix {
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val pos = (presentationTimeUs + offsetUs - a.startUs).toFloat() / a.stepUs
        return floatArrayOf(
            sampleAt(gr, pos), 0f, 0f, 0f,
            0f, sampleAt(gg, pos), 0f, 0f,
            0f, 0f, sampleAt(gb, pos), 0f,
            0f, 0f, 0f, 1f
        )
    }
}

object Stabilizer {
    val labels = listOf("Mati", "Ringan", "Sedang", "Kuat", "Maksimum")
    val cropPercent = listOf(0, 4, 7, 10, 14)
    private val seconds = floatArrayOf(0.4f, 0.8f, 1.4f, 2.2f)
    private val margins = floatArrayOf(0.04f, 0.07f, 0.10f, 0.14f)

    /** Jalur kamera yang sudah dihaluskan untuk tingkat stabilisasi tertentu (null bila mati). */
    fun smoothedPath(a: VideoAnalysis, level: Int): Pair<FloatArray, FloatArray>? {
        if (level !in 1..4) return null
        val rad = (seconds[level - 1] * 1_000_000f / a.stepUs).roundToInt().coerceAtLeast(1)
        return Pair(Smooth.gauss(a.px, rad), Smooth.gauss(a.py, rad))
    }

    fun create(a: VideoAnalysis, level: Int, offsetUs: Long): Effect? {
        if (level !in 1..4) return null
        val rad = (seconds[level - 1] * 1_000_000f / a.stepUs).roundToInt().coerceAtLeast(1)
        val margin = margins[level - 1]
        val sx = Smooth.gauss(a.px, rad)
        val sy = Smooth.gauss(a.py, rad)
        val cx = FloatArray(a.n) { (sx[it] - a.px[it]).coerceIn(-margin, margin) }
        val cy = FloatArray(a.n) { (sy[it] - a.py[it]).coerceIn(-margin, margin) }
        return StabilizeTransform(a, cx, cy, 1f + 2f * margin, offsetUs)
    }
}

object Leveler {
    fun create(a: VideoAnalysis, strength: Int, offsetUs: Long): Effect? {
        if (strength <= 0) return null
        val e = strength / 100f
        val rad = (2_000_000f / a.stepUs).roundToInt().coerceAtLeast(1)
        fun gains(arr: FloatArray): FloatArray {
            val m = Smooth.gauss(arr, rad)
            return FloatArray(arr.size) { (m[it] / arr[it].coerceAtLeast(0.02f)).pow(e).coerceIn(0.6f, 1.6f) }
        }
        return LevelTransform(a, gains(a.r), gains(a.g), gains(a.b), offsetUs)
    }
}

object LutParser {
    /** Muat LUT 3D berformat .cube, kembalikan efek warna siap pakai. */
    fun load(ctx: Context, uri: Uri): Effect? {
        var n = 0
        val vals = ArrayList<Float>()
        val ws = Regex("\\s+")
        ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                if (line.startsWith("LUT_3D_SIZE")) {
                    n = line.split(ws)[1].toInt()
                    continue
                }
                if (line[0].isLetter()) continue
                val p = line.split(ws)
                if (p.size >= 3) {
                    vals.add(p[0].toFloat()); vals.add(p[1].toFloat()); vals.add(p[2].toFloat())
                }
            }
        }
        if (n < 2 || vals.size < n * n * n * 3) return null
        val cube = Array(n) { Array(n) { IntArray(n) } }
        var i = 0
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            cube[r][g][b] = Color.argb(
                255,
                (vals[i] * 255f).roundToInt().coerceIn(0, 255),
                (vals[i + 1] * 255f).roundToInt().coerceIn(0, 255),
                (vals[i + 2] * 255f).roundToInt().coerceIn(0, 255)
            )
            i += 3
        }
        return SingleColorLut.createFromCube(cube)
    }
}

object MotionBlur {
    /** angleDeg = sudut shutter (180 = rasa film). Blur mengikuti gerak kamera efektif pada output. */
    fun create(a: VideoAnalysis, angleDeg: Int, fps: Float, stabLevel: Int, offsetUs: Long): Effect? {
        if (angleDeg <= 0) return null
        var ex = a.px
        var ey = a.py
        Stabilizer.smoothedPath(a, stabLevel)?.let { ex = it.first; ey = it.second }
        val stepSec = a.stepUs / 1_000_000f
        val shutter = (angleDeg / 360f) / fps.coerceIn(10f, 120f)
        val n = a.n
        val vx = FloatArray(n)
        val vy = FloatArray(n)
        for (i in 0 until n) {
            val i0 = (i - 1).coerceAtLeast(0)
            val i1 = (i + 1).coerceAtMost(n - 1)
            val dt = (i1 - i0) * stepSec
            if (dt > 0f) {
                vx[i] = (ex[i1] - ex[i0]) / dt * shutter
                vy[i] = -(ey[i1] - ey[i0]) / dt * shutter
            }
        }
        val sx = Smooth.gauss(vx, 1)
        val sy = Smooth.gauss(vy, 1)
        for (i in 0 until n) {
            sx[i] = sx[i].coerceIn(-0.05f, 0.05f)
            sy[i] = sy[i].coerceIn(-0.05f, 0.05f)
        }
        return MotionBlurEffect(a, sx, sy, offsetUs)
    }
}
