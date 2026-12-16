package com.spacebachao.app.engine

import android.graphics.Bitmap
import android.graphics.Gainmap
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The "HDR" look for AI Enhance: brighter shadows, held-back highlights, more local contrast (clarity),
 * richer colours and a crisp finish, done with an edge-aware brightness map so there are no halos around edges.
 * On Android 14+ the photo also gets an Ultra HDR gain map, so HDR screens show its highlights brighter, like
 * photos from new phone cameras. On other screens the normal (SDR) picture is shown.
 */
object HdrTone {

    /** Long side of the brightness map. */
    private const val MAP = 256

    /** How much local contrast is added (0 = none). */
    private const val CLARITY = 0.30f

    /** Extra colour for dull colours (bright colours are left almost as they are). */
    private const val VIBRANCE = 0.22f

    /** Highlights get up to this much brighter on HDR screens (4 = two stops). */
    private const val HDR_BOOST = 4f

    /**
     * New bitmap with the HDR look ([src] is not changed).
     * @param sharpen 0 = none; about 0.3 for normal photos, less after AI upscaling (already crisp)
     */
    suspend fun apply(src: Bitmap, sharpen: Float): Bitmap = withContext(Dispatchers.Default) {
        val w = src.width
        val h = src.height

        // 1. Small brightness map, smoothed but keeping edges (guided filter)
        val k = MAP.toFloat() / max(w, h)
        val sw = (w * k).roundToInt().coerceAtLeast(8)
        val sh = (h * k).roundToInt().coerceAtLeast(8)
        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
        val sp = IntArray(sw * sh)
        small.getPixels(sp, 0, sw, 0, 0, sw, sh)
        if (small !== src) small.recycle()
        val ys = FloatArray(sw * sh) { luma(sp[it]) }
        val base = guided(ys, sw, sh, radius = 8, eps = 0.012f)

        // 2. Gentle auto levels: only stretch when the photo doesn't use the full range
        val sorted = ys.copyOf().also { it.sort() }
        val black = min(sorted[(sorted.size * 0.005).toInt()], 0.06f).coerceAtLeast(0f)
        val white = max(sorted[(sorted.size * 0.995).toInt().coerceAtMost(sorted.size - 1)], 0.82f).coerceAtMost(1f)
        val range = (white - black).coerceAtLeast(0.3f)
        val mean = ys.average().toFloat()
        // Darker photos get their shadows lifted more
        val lift = (0.30f + (0.45f - mean).coerceIn(0f, 0.25f) * 1.2f).coerceIn(0.25f, 0.6f)

        // Look-up tables (pow is slow per pixel)
        val toneLut = FloatArray(1025) { i ->
            val b = i / 1024f
            var t = b.pow(1f - lift * (1f - b) * (1f - b))
            if (t > 0.86f) t = 0.86f + (t - 0.86f) * 0.8f
            t
        }
        val detailLut = FloatArray(1025) { i ->
            val d = 0.5f + 1.5f * i / 1024f // 0.5 .. 2.0
            d.pow(1f + CLARITY)
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val stripRows = 96
        coroutineScope {
            var y0 = 0
            while (y0 < h) {
                val start = y0
                val end = min(h, y0 + stripRows)
                launch(Dispatchers.Default) {
                    toneStrip(src, out, start, end, w, h, base, sw, sh, black, range, toneLut, detailLut, sharpen)
                }
                y0 = end
            }
        }
        out
    }

    private fun toneStrip(
        src: Bitmap, out: Bitmap, y0: Int, y1: Int, w: Int, h: Int,
        base: FloatArray, sw: Int, sh: Int, black: Float, range: Float,
        toneLut: FloatArray, detailLut: FloatArray, sharpen: Float,
    ) {
        // One extra row above and below for sharpening
        val ry0 = max(0, y0 - 1)
        val ry1 = min(h, y1 + 1)
        val rows = ry1 - ry0
        val px = IntArray(w * rows)
        synchronized(src) { src.getPixels(px, 0, w, 0, ry0, w, rows) }
        val r = FloatArray(w * rows)
        val g = FloatArray(w * rows)
        val b = FloatArray(w * rows)
        val lum = FloatArray(w * rows)
        val fx = (sw - 1).toFloat() / max(1, w - 1)
        val fy = (sh - 1).toFloat() / max(1, h - 1)
        for (row in 0 until rows) {
            val y = ry0 + row
            val by = y * fy
            val by0 = by.toInt().coerceIn(0, sh - 1)
            val by1 = min(by0 + 1, sh - 1)
            val ty = by - by0
            for (x in 0 until w) {
                val i = row * w + x
                val c = px[i]
                var rr = (((c shr 16) and 0xFF) / 255f - black) / range
                var gg = (((c shr 8) and 0xFF) / 255f - black) / range
                var bb = ((c and 0xFF) / 255f - black) / range
                rr = rr.coerceIn(0f, 1f)
                gg = gg.coerceIn(0f, 1f)
                bb = bb.coerceIn(0f, 1f)
                val yl = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb

                // Smoothed brightness here (bilinear from the small map), with the same levels
                val bx = x * fx
                val bx0 = bx.toInt().coerceIn(0, sw - 1)
                val bx1 = min(bx0 + 1, sw - 1)
                val tx = bx - bx0
                val top = base[by0 * sw + bx0] * (1 - tx) + base[by0 * sw + bx1] * tx
                val bot = base[by1 * sw + bx0] * (1 - tx) + base[by1 * sw + bx1] * tx
                val bm = (((top * (1 - ty) + bot * ty) - black) / range).coerceIn(0f, 1f)

                val bt = toneLut[(bm * 1024).toInt().coerceIn(0, 1024)]
                val d = ((yl + 0.01f) / (bm + 0.01f)).coerceIn(0.5f, 2f)
                val dt = detailLut[((d - 0.5f) / 1.5f * 1024).toInt().coerceIn(0, 1024)]
                val yt = (bt * dt).coerceIn(0f, 1f)
                val gain = ((yt + 0.004f) / (yl + 0.004f)).coerceIn(0.6f, 2.6f)
                rr *= gain
                gg *= gain
                bb *= gain
                // Keep colours in range without hard clipping: blend towards the brightness
                var mx = max(rr, max(gg, bb))
                if (mx > 1f) {
                    val yc = min(yt, 0.999f)
                    val f = (1f - yc) / (mx - yc)
                    rr = yc + (rr - yc) * f
                    gg = yc + (gg - yc) * f
                    bb = yc + (bb - yc) * f
                    mx = 1f
                }
                // Vibrance: dull colours get more colour, bright colours hardly any
                val mn = min(rr, min(gg, bb))
                val sat = if (mx > 1e-3f) (mx - mn) / mx else 0f
                val v = VIBRANCE * (1f - sat)
                val y2 = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
                rr = (y2 + (rr - y2) * (1f + v)).coerceIn(0f, 1f)
                gg = (y2 + (gg - y2) * (1f + v)).coerceIn(0f, 1f)
                bb = (y2 + (bb - y2) * (1f + v)).coerceIn(0f, 1f)
                r[i] = rr
                g[i] = gg
                b[i] = bb
                lum[i] = 0.2126f * rr + 0.7152f * gg + 0.0722f * bb
            }
        }
        // Sharpen (unsharp mask on brightness, 3 x 3) and pack
        val outRows = y1 - y0
        val res = IntArray(w * outRows)
        for (y in y0 until y1) {
            val row = y - ry0
            val up = if (row > 0) row - 1 else row
            val down = if (row < rows - 1) row + 1 else row
            for (x in 0 until w) {
                val i = row * w + x
                var add = 0f
                if (sharpen > 0f) {
                    val xl = if (x > 0) x - 1 else x
                    val xr = if (x < w - 1) x + 1 else x
                    val avg = (lum[up * w + xl] + lum[up * w + x] + lum[up * w + xr] +
                        lum[row * w + xl] + lum[i] + lum[row * w + xr] +
                        lum[down * w + xl] + lum[down * w + x] + lum[down * w + xr]) / 9f
                    add = sharpen * (lum[i] - avg)
                }
                val alpha = (px[i] ushr 24) and 0xFF
                val ro = ((r[i] + add) * 255f + 0.5f).toInt().coerceIn(0, 255)
                val go = ((g[i] + add) * 255f + 0.5f).toInt().coerceIn(0, 255)
                val bo = ((b[i] + add) * 255f + 0.5f).toInt().coerceIn(0, 255)
                res[(y - y0) * w + x] = (alpha shl 24) or (ro shl 16) or (go shl 8) or bo
            }
        }
        synchronized(out) { out.setPixels(res, 0, w, 0, y0, w, outRows) }
    }

    /**
     * Android 14+: Ultra HDR gain map (a small grey picture telling HDR screens how much brighter each part
     * may be shown). Bright areas get up to [HDR_BOOST] times brighter; shadows and mid-tones stay as they are.
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun addGainmap(photo: Bitmap) {
        val gw = (photo.width / 4).coerceAtLeast(1)
        val gh = (photo.height / 4).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(photo, gw, gh, true)
        val px = IntArray(gw * gh)
        small.getPixels(px, 0, gw, 0, 0, gw, gh)
        if (small !== photo) small.recycle()
        val map = Bitmap.createBitmap(gw, gh, Bitmap.Config.ALPHA_8)
        val rowBytes = map.rowBytes
        val bytes = ByteArray(rowBytes * gh)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                val c = px[y * gw + x]
                val l = luma(c)
                // Brightest of the three colours too, so bright colours (sunsets) also glow
                val m = max((c shr 16) and 0xFF, max((c shr 8) and 0xFF, c and 0xFF)) / 255f
                val t = smooth(0.55f, 0.98f, 0.6f * l + 0.4f * m)
                bytes[y * rowBytes + x] = (t * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
            }
        }
        map.copyPixelsFromBuffer(ByteBuffer.wrap(bytes))
        val gm = Gainmap(map)
        gm.setRatioMin(1f, 1f, 1f)
        gm.setRatioMax(HDR_BOOST, HDR_BOOST, HDR_BOOST)
        gm.setGamma(1f, 1f, 1f)
        gm.setEpsilonSdr(1f / 64f, 1f / 64f, 1f / 64f)
        gm.setEpsilonHdr(1f / 64f, 1f / 64f, 1f / 64f)
        gm.setMinDisplayRatioForHdrTransition(1f)
        gm.setDisplayRatioForFullHdr(HDR_BOOST)
        photo.gainmap = gm
    }

    private fun smooth(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun luma(c: Int): Float =
        (0.2126f * ((c shr 16) and 0xFF) + 0.7152f * ((c shr 8) and 0xFF) + 0.0722f * (c and 0xFF)) / 255f

    /** Edge-preserving smoothing (He et al., guided filter, the image guiding itself). */
    private fun guided(img: FloatArray, w: Int, h: Int, radius: Int, eps: Float): FloatArray {
        val sq = FloatArray(img.size) { img[it] * img[it] }
        val mean = boxMean(img, w, h, radius)
        val meanSq = boxMean(sq, w, h, radius)
        val a = FloatArray(img.size)
        val bb = FloatArray(img.size)
        for (i in img.indices) {
            val v = (meanSq[i] - mean[i] * mean[i]).coerceAtLeast(0f)
            a[i] = v / (v + eps)
            bb[i] = mean[i] * (1f - a[i])
        }
        val ma = boxMean(a, w, h, radius)
        val mb = boxMean(bb, w, h, radius)
        return FloatArray(img.size) { ma[it] * img[it] + mb[it] }
    }

    private fun boxMean(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val stride = w + 1
        val s = DoubleArray(stride * (h + 1))
        for (y in 0 until h) {
            var run = 0.0
            for (x in 0 until w) {
                run += src[y * w + x]
                s[(y + 1) * stride + x + 1] = s[y * stride + x + 1] + run
            }
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - r)
            val y1 = min(h, y + r + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - r)
                val x1 = min(w, x + r + 1)
                val sum = s[y1 * stride + x1] - s[y0 * stride + x1] - s[y1 * stride + x0] + s[y0 * stride + x0]
                out[y * w + x] = (sum / ((y1 - y0) * (x1 - x0))).toFloat()
            }
        }
        return out
    }
}
