package com.aminsambung.fotostudio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object PhotoProcessor {

    fun load(ctx: Context, uri: Uri, maxDim: Int): Bitmap {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val maxSide = max(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (maxSide / (sample * 2) >= maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IllegalStateException("Gagal membuka gambar")
        val side = max(bmp.width, bmp.height)
        if (side > maxDim) {
            val k = maxDim.toFloat() / side
            bmp = Bitmap.createScaledBitmap(
                bmp, (bmp.width * k).roundToInt().coerceAtLeast(1),
                (bmp.height * k).roundToInt().coerceAtLeast(1), true
            )
        }
        val orientation = try {
            cr.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    fun render(src: Bitmap, s: EditState): Bitmap = applyFrame(applyTone(applyGeometry(src, s), s), s)

    fun withMarkup(bmp: Bitmap, items: List<MarkItem>): Bitmap = Markup.render(bmp, items)

    // ---------------------------------------------------------------- geometri

    fun applyGeometry(src: Bitmap, s: EditState): Bitmap {
        var bmp = src
        if (s.rotation % 4 != 0 || s.flipH) {
            val m = Matrix()
            m.postRotate((s.rotation % 4) * 90f)
            if (s.flipH) m.postScale(-1f, 1f)
            bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        }
        val ratio = Aspects.ratio(s.aspect)
        if (ratio == null && s.straighten == 0f && s.zoom == 1f) return bmp

        val w = bmp.width
        val h = bmp.height
        var ow = w.toFloat()
        var oh = h.toFloat()
        if (ratio != null) {
            if (w.toFloat() / h > ratio) ow = h * ratio else oh = w / ratio
        }
        val th = Math.toRadians(abs(s.straighten).toDouble())
        val c = cos(th).toFloat()
        val sn = sin(th).toFloat()
        val fit = max((ow * c + oh * sn) / w, (ow * sn + oh * c) / h)
        val z = max(1f, fit) * s.zoom

        val out = Bitmap.createBitmap(
            ow.roundToInt().coerceAtLeast(1), oh.roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val m = Matrix()
        m.postTranslate(-w / 2f, -h / 2f)
        m.postRotate(s.straighten)
        m.postScale(z, z)
        m.postTranslate(out.width / 2f, out.height / 2f)
        Canvas(out).drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    // ------------------------------------------------------------------- warna

    private fun sstep(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun applyTone(src: Bitmap, s: EditState): Bitmap {
        val f = Filters.byId(s.filterId)
        val fi = if (f.id == "none") 0f else s.filterIntensity / 100f
        fun p(k: String) = s.a(k) / 100f

        val exposure = p("exposure")
        val brightness = p("brightness") + f.brightness * fi
        val brilliance = p("brilliance")
        val highlights = p("highlights")
        val shadows = p("shadows")
        val blackpoint = p("blackpoint")
        val contrast = p("contrast") + f.contrast * fi
        val saturation = p("saturation") + f.sat * fi
        val vibrance = p("vibrance")
        val warmth = p("warmth") + f.warmth * fi
        val tint = p("tint") + f.tint * fi
        val definition = p("definition")
        val vignette = p("vignette")
        val sharp = p("sharpness")
        val noise = p("noise")
        val gray = if (f.gray) fi else 0f
        val fade = f.fade * fi
        val split = f.split
        val hslNeeded = (0 until 8).any {
            s.a("hsl_h_$it") != 0f || s.a("hsl_s_$it") != 0f || s.a("hsl_l_$it") != 0f
        }
        val fxNeeded = FxDefs.all.any { s.a(it.key) != 0f }

        val toneNeeded = exposure != 0f || brightness != 0f || brilliance != 0f || highlights != 0f ||
            shadows != 0f || blackpoint != 0f || contrast != 0f || saturation != 0f || vibrance != 0f ||
            warmth != 0f || tint != 0f || definition != 0f || vignette != 0f || gray != 0f || fade != 0f ||
            (split != null && fi != 0f)
        if (!toneNeeded && sharp == 0f && noise == 0f && !hslNeeded && !fxNeeded) return src

        val w = src.width
        val h = src.height
        var px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        if (toneNeeded) {
            val expMul = 2f.pow(exposure * 1.2f)
            val lo = blackpoint * 0.12f
            val k = 1f + contrast * 0.8f
            val cx = w / 2f
            val cy = h / 2f
            for (i in px.indices) {
                val c = px[i]
                var r = ((c shr 16) and 255) / 255f * expMul
                var g = ((c shr 8) and 255) / 255f * expMul
                var b = (c and 255) / 255f * expMul

                val l = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
                var d = brightness * 0.25f
                d += brilliance * 0.3f * (0.5f - l)
                d += highlights * 0.3f * sstep((l - 0.5f) * 2f)
                d += shadows * 0.3f * (1f - sstep(l * 2f))
                r += d; g += d; b += d

                if (lo != 0f) {
                    r = (r - lo) / (1f - lo); g = (g - lo) / (1f - lo); b = (b - lo) / (1f - lo)
                }
                if (contrast != 0f) {
                    r = (r - 0.5f) * k + 0.5f; g = (g - 0.5f) * k + 0.5f; b = (b - 0.5f) * k + 0.5f
                }
                if (definition != 0f) {
                    val m = definition * 0.35f * 4f * l * (1f - l)
                    r += (r - 0.5f) * m; g += (g - 0.5f) * m; b += (b - 0.5f) * m
                }

                r = r.coerceIn(0f, 1f); g = g.coerceIn(0f, 1f); b = b.coerceIn(0f, 1f)
                val l2 = 0.299f * r + 0.587f * g + 0.114f * b
                if (saturation != 0f || vibrance != 0f) {
                    val chroma = max(r, max(g, b)) - min(r, min(g, b))
                    val ks = (1f + saturation).coerceAtLeast(0f) * (1f + vibrance * (1f - chroma))
                    r = l2 + (r - l2) * ks; g = l2 + (g - l2) * ks; b = l2 + (b - l2) * ks
                }
                if (gray != 0f) {
                    r += (l2 - r) * gray; g += (l2 - g) * gray; b += (l2 - b) * gray
                }
                if (warmth != 0f) {
                    r += warmth * 0.12f; g += warmth * 0.02f; b -= warmth * 0.12f
                }
                if (tint != 0f) {
                    g -= tint * 0.1f; r += tint * 0.05f; b += tint * 0.05f
                }
                if (split != null && fi != 0f) {
                    val wS = 1f - sstep(l2 * 2f)
                    val wH = sstep((l2 - 0.5f) * 2f)
                    r += (split[0] * wS + split[3] * wH) * fi
                    g += (split[1] * wS + split[4] * wH) * fi
                    b += (split[2] * wS + split[5] * wH) * fi
                }
                if (fade != 0f) {
                    val a = fade * 0.5f
                    r = r * (1f - a) + a * 0.3f; g = g * (1f - a) + a * 0.3f; b = b * (1f - a) + a * 0.3f
                }
                if (vignette != 0f) {
                    val dx = ((i % w) - cx) / cx
                    val dy = ((i / w) - cy) / cy
                    val fv = (1f - vignette * 0.35f * (dx * dx + dy * dy)).coerceAtLeast(0f)
                    r *= fv; g *= fv; b *= fv
                }
                val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                px[i] = (c and (255 shl 24)) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        if (hslNeeded) applyHsl(px, s)

        if (sharp != 0f || noise != 0f) {
            val bl = blur3(px, w, h)
            val out = IntArray(px.size)
            val n = noise.coerceIn(0f, 1f)
            val sh = sharp * 1.5f
            val shifts = intArrayOf(16, 8, 0)
            for (i in px.indices) {
                val o = px[i]
                val b2 = bl[i]
                var res = o and (255 shl 24)
                for (shift in shifts) {
                    val ov = ((o shr shift) and 255).toFloat()
                    val bv = ((b2 shr shift) and 255).toFloat()
                    val v = ov * (1f - n) + bv * n + (ov - bv) * sh
                    res = res or (v.roundToInt().coerceIn(0, 255) shl shift)
                }
                out[i] = res
            }
            px = out
        }

        if (fxNeeded) px = applyFx(px, w, h, s)

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(px, 0, w, 0, 0, w, h)
        return result
    }

    private fun blur3(px: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(px.size)
        for (y in 0 until h) {
            val y0 = max(y - 1, 0)
            val y1 = min(y + 1, h - 1)
            for (x in 0 until w) {
                val x0 = max(x - 1, 0)
                val x1 = min(x + 1, w - 1)
                var r = 0; var g = 0; var b = 0; var n = 0
                for (yy in y0..y1) {
                    for (xx in x0..x1) {
                        val c = px[yy * w + xx]
                        r += (c shr 16) and 255
                        g += (c shr 8) and 255
                        b += c and 255
                        n++
                    }
                }
                out[y * w + x] = (px[y * w + x] and (255 shl 24)) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
        return out
    }

    /** "Tingkatkan" otomatis: hitung penyesuaian dari histogram gambar. */
    fun autoEnhance(src: Bitmap): Map<String, Float> {
        val k = 96f / max(src.width, src.height)
        val small = if (k < 1f) Bitmap.createScaledBitmap(
            src, (src.width * k).roundToInt().coerceAtLeast(1),
            (src.height * k).roundToInt().coerceAtLeast(1), true
        ) else src
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        val hist = IntArray(256)
        var sum = 0.0
        for (c in px) {
            val l = (0.299 * ((c shr 16) and 255) + 0.587 * ((c shr 8) and 255) + 0.114 * (c and 255)).roundToInt()
            hist[l.coerceIn(0, 255)]++
            sum += l
        }
        val avg = (sum / px.size / 255.0).toFloat()
        fun pct(q: Float): Int {
            var acc = 0
            val target = (px.size * q).toInt()
            for (i in 0..255) { acc += hist[i]; if (acc >= target) return i }
            return 255
        }
        val range = (pct(0.95f) - pct(0.05f)) / 255f
        return mapOf(
            "exposure" to ((0.5f - avg) * 70f).coerceIn(-35f, 35f).roundToInt().toFloat(),
            "contrast" to ((0.8f - range) * 50f).coerceIn(0f, 30f).roundToInt().toFloat(),
            "shadows" to (if (avg < 0.4f) 20f else 8f),
            "highlights" to (if (avg > 0.6f) -20f else -5f),
            "vibrance" to 20f,
            "sharpness" to 10f
        )
    }

    // ----------------------------------------------------------- HSL per warna

    private val bandCenter = floatArrayOf(0f, 30f, 60f, 120f, 180f, 225f, 275f, 320f)

    private fun applyHsl(px: IntArray, s: EditState) {
        val dh = FloatArray(8) { s.a("hsl_h_$it") / 100f * 30f }
        val ds = FloatArray(8) { s.a("hsl_s_$it") / 100f }
        val dl = FloatArray(8) { s.a("hsl_l_$it") / 100f }
        val hsv = FloatArray(3)
        for (i in px.indices) {
            val c = px[i]
            Color.RGBToHSV((c shr 16) and 255, (c shr 8) and 255, c and 255, hsv)
            if (hsv[1] < 0.03f) continue
            var th = 0f; var ts = 0f; var tl = 0f
            for (b in 0 until 8) {
                var d = abs(hsv[0] - bandCenter[b])
                if (d > 180f) d = 360f - d
                val wgt = 1f - d / 50f
                if (wgt > 0f) { th += dh[b] * wgt; ts += ds[b] * wgt; tl += dl[b] * wgt }
            }
            if (th == 0f && ts == 0f && tl == 0f) continue
            var hh = (hsv[0] + th) % 360f
            if (hh < 0f) hh += 360f
            hsv[0] = hh
            hsv[1] = (hsv[1] * (1f + ts)).coerceIn(0f, 1f)
            hsv[2] = (hsv[2] * (1f + tl * 0.6f)).coerceIn(0f, 1f)
            px[i] = Color.HSVToColor(c ushr 24, hsv)
        }
    }

    // ------------------------------------------------------------ efek kreatif

    private fun boxBlur(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val tmp = IntArray(src.size)
        val out = IntArray(src.size)
        val div = 2 * r + 1
        val alpha = 255 shl 24
        for (y in 0 until h) {
            val row = y * w
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val c = src[row + i.coerceIn(0, w - 1)]
                sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255
            }
            for (x in 0 until w) {
                tmp[row + x] = alpha or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = src[row + (x + r + 1).coerceAtMost(w - 1)]
                val rem = src[row + (x - r).coerceAtLeast(0)]
                sr += ((add shr 16) and 255) - ((rem shr 16) and 255)
                sg += ((add shr 8) and 255) - ((rem shr 8) and 255)
                sb += (add and 255) - (rem and 255)
            }
        }
        for (x in 0 until w) {
            var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val c = tmp[i.coerceIn(0, h - 1) * w + x]
                sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255
            }
            for (y in 0 until h) {
                out[y * w + x] = alpha or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = tmp[(y + r + 1).coerceAtMost(h - 1) * w + x]
                val rem = tmp[(y - r).coerceAtLeast(0) * w + x]
                sr += ((add shr 16) and 255) - ((rem shr 16) and 255)
                sg += ((add shr 8) and 255) - ((rem shr 8) and 255)
                sb += (add and 255) - (rem and 255)
            }
        }
        return out
    }

    private fun mixPx(a: Int, b: Int, t: Float): Int {
        val ar = (a shr 16) and 255; val ag = (a shr 8) and 255; val ab = a and 255
        val br = (b shr 16) and 255; val bg = (b shr 8) and 255; val bb = b and 255
        val r = (ar + (br - ar) * t).roundToInt().coerceIn(0, 255)
        val g = (ag + (bg - ag) * t).roundToInt().coerceIn(0, 255)
        val bl = (ab + (bb - ab) * t).roundToInt().coerceIn(0, 255)
        return (a and (255 shl 24)) or (r shl 16) or (g shl 8) or bl
    }

    private fun applyFx(src: IntArray, w: Int, h: Int, s: EditState): IntArray {
        var px = src
        val m = min(w, h)
        val dehaze = s.a("dehaze") / 100f
        val clarity = s.a("clarity") / 100f
        val glow = s.a("glow") / 100f
        val tilt = s.a("tiltblur") / 100f
        val ab = s.a("aberration") / 100f
        val pix = s.a("pixelate") / 100f
        val fadeFx = s.a("fadefx") / 100f
        val grain = s.a("grain") / 100f

        if (dehaze != 0f || fadeFx != 0f) {
            val t = if (dehaze >= 0f) 1f - 0.4f * dehaze else 1f + 0.4f * dehaze
            val air = 0.85f
            val fa = fadeFx * 0.4f
            for (i in px.indices) {
                val c = px[i]
                var r = ((c shr 16) and 255) / 255f
                var g = ((c shr 8) and 255) / 255f
                var b = (c and 255) / 255f
                if (dehaze > 0f) {
                    r = (r - air * (1f - t)) / t; g = (g - air * (1f - t)) / t; b = (b - air * (1f - t)) / t
                } else if (dehaze < 0f) {
                    r = r * t + air * (1f - t); g = g * t + air * (1f - t); b = b * t + air * (1f - t)
                }
                if (fa != 0f) {
                    r = r * (1f - fa) + fa * 0.35f; g = g * (1f - fa) + fa * 0.35f; b = b * (1f - fa) + fa * 0.35f
                }
                val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                px[i] = (c and (255 shl 24)) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        if (clarity != 0f) {
            val bl = boxBlur(px, w, h, max(2, m / 60))
            val out = IntArray(px.size)
            val amt = clarity * 1.2f
            for (i in px.indices) {
                val o = px[i]; val q = bl[i]
                var res = o and (255 shl 24)
                for (sh in intArrayOf(16, 8, 0)) {
                    val ov = ((o shr sh) and 255).toFloat()
                    val bv = ((q shr sh) and 255).toFloat()
                    res = res or ((ov + (ov - bv) * amt).roundToInt().coerceIn(0, 255) shl sh)
                }
                out[i] = res
            }
            px = out
        }

        if (glow > 0f) {
            val bright = IntArray(px.size) { i ->
                val c = px[i]
                var res = 255 shl 24
                for (sh in intArrayOf(16, 8, 0)) {
                    val v = (((c shr sh) and 255) - 150).coerceAtLeast(0) * 255 / 105
                    res = res or (v.coerceAtMost(255) shl sh)
                }
                res
            }
            val rad = max(3, m / 30)
            val bl = boxBlur(boxBlur(bright, w, h, rad), w, h, rad)
            val out = IntArray(px.size)
            val amt = glow * 0.9f
            for (i in px.indices) {
                val o = px[i]; val q = bl[i]
                var res = o and (255 shl 24)
                for (sh in intArrayOf(16, 8, 0)) {
                    val v = ((o shr sh) and 255) + (((q shr sh) and 255) * amt).roundToInt()
                    res = res or (v.coerceAtMost(255) shl sh)
                }
                out[i] = res
            }
            px = out
        }

        if (tilt > 0f) {
            val rad = max(3, m / 40)
            val bl = boxBlur(boxBlur(px, w, h, rad), w, h, rad)
            val cx = w / 2f
            val cy = h / 2f
            val out = IntArray(px.size)
            for (y in 0 until h) {
                val dy = (y - cy) / cy
                for (x in 0 until w) {
                    val dx = (x - cx) / cx
                    val d = sqrt(dx * dx + dy * dy)
                    val wgt = sstep((d - 0.35f) / 0.5f) * tilt
                    val i = y * w + x
                    out[i] = mixPx(px[i], bl[i], wgt)
                }
            }
            px = out
        }

        if (ab > 0f) {
            val d = ab * w * 0.015f
            val cx = w / 2f
            val out = IntArray(px.size)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val off = (((x - cx) / cx) * d).roundToInt()
                    val xr = (x + off).coerceIn(0, w - 1)
                    val xb = (x - off).coerceIn(0, w - 1)
                    val i = y * w + x
                    val rC = (px[y * w + xr] shr 16) and 255
                    val bC = px[y * w + xb] and 255
                    out[i] = (px[i] and 0xFF00FF00.toInt()) or (rC shl 16) or bC
                }
            }
            px = out
        }

        if (pix > 0f) {
            val b = (1f + pix * m / 20f).roundToInt().coerceAtLeast(1)
            if (b > 1) {
                val out = IntArray(px.size)
                for (y in 0 until h) {
                    val sy = ((y / b) * b + b / 2).coerceAtMost(h - 1)
                    for (x in 0 until w) {
                        val sx = ((x / b) * b + b / 2).coerceAtMost(w - 1)
                        out[y * w + x] = px[sy * w + sx]
                    }
                }
                px = out
            }
        }

        if (grain > 0f) {
            var seed = 12345
            val amp = grain * 0.35f * 255f
            for (i in px.indices) {
                seed = seed * 1664525 + 1013904223
                val n = (((seed ushr 16) and 255) - 127.5f) / 127.5f
                val c = px[i]
                val l = ((c shr 8) and 255) / 255f
                val d = n * amp * (1f - abs(l - 0.5f) * 1.2f)
                val ri = (((c shr 16) and 255) + d).roundToInt().coerceIn(0, 255)
                val gi = (((c shr 8) and 255) + d).roundToInt().coerceIn(0, 255)
                val bi = ((c and 255) + d).roundToInt().coerceIn(0, 255)
                px[i] = (c and (255 shl 24)) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        return px
    }

    // ------------------------------------------------------------------ bingkai

    fun applyFrame(src: Bitmap, s: EditState): Bitmap {
        if (s.frame == "none") return src
        val m = min(src.width, src.height)
        val b = (m * s.frameSize / 100f).roundToInt().coerceAtLeast(1)
        val bottom = if (s.frame == "polaroid") b * 3 else b
        val out = Bitmap.createBitmap(src.width + 2 * b, src.height + b + bottom, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(s.frameColor)
        if (s.frame == "round") {
            val rect = RectF(b.toFloat(), b.toFloat(), (b + src.width).toFloat(), (b + src.height).toFloat())
            val radius = m * 0.06f
            val path = Path()
            path.addRoundRect(rect, radius, radius, Path.Direction.CW)
            c.save()
            c.clipPath(path)
            c.drawBitmap(src, b.toFloat(), b.toFloat(), null)
            c.restore()
        } else {
            c.drawBitmap(src, b.toFloat(), b.toFloat(), null)
        }
        return out
    }

    // ----------------------------------------------------------------- analisa

    /** Histogram RGB: 768 angka (R 0-255, G 256-511, B 512-767). */
    fun histogram(bmp: Bitmap): IntArray {
        val k = 128f / max(bmp.width, bmp.height)
        val small = if (k < 1f) Bitmap.createScaledBitmap(
            bmp, (bmp.width * k).roundToInt().coerceAtLeast(1),
            (bmp.height * k).roundToInt().coerceAtLeast(1), false
        ) else bmp
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        val hist = IntArray(768)
        for (c in px) {
            hist[(c shr 16) and 255]++
            hist[256 + ((c shr 8) and 255)]++
            hist[512 + (c and 255)]++
        }
        return hist
    }

    /** Auto white balance (gray-world): hasilkan kehangatan & rona. */
    fun autoWb(src: Bitmap): Map<String, Float> {
        val k = 96f / max(src.width, src.height)
        val small = if (k < 1f) Bitmap.createScaledBitmap(
            src, (src.width * k).roundToInt().coerceAtLeast(1),
            (src.height * k).roundToInt().coerceAtLeast(1), true
        ) else src
        val px = IntArray(small.width * small.height)
        small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
        var sr = 0.0; var sg = 0.0; var sb = 0.0
        for (c in px) { sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255 }
        val n = px.size * 255.0
        val ar = (sr / n).toFloat(); val ag = (sg / n).toFloat(); val ab = (sb / n).toFloat()
        return mapOf(
            "warmth" to ((ab - ar) * 160f).coerceIn(-40f, 40f).roundToInt().toFloat(),
            "tint" to ((ag - (ar + ab) / 2f) * 160f).coerceIn(-30f, 30f).roundToInt().toFloat()
        )
    }
}
