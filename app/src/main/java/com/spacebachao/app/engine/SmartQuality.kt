package com.spacebachao.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import androidx.heifwriter.HeifWriter
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.exp

/**
 * "Smart" quality: every photo gets the strongest compression at which it still looks the same.
 *
 * A few full-resolution samples of the photo are taken from where compression shows first (the finest detail,
 * and a smooth area where banding would appear). They are encoded at different levels with the phone's own
 * encoder, decoded again and compared with the original. The lowest level whose result still matches is used
 * for the whole photo. Because the real encoder is measured, this works the same on every phone.
 *
 * The comparison is SSIM on brightness after a very light blur (sigma 1 px), so sensor noise that the encoder
 * smooths away doesn't count as a loss, while softened detail, blocks and banding do. The limits were tuned on
 * test photos: at them, the result can't be told apart from the original even when zoomed in 3 to 4 times.
 */
object SmartQuality {

    private const val TILE = 256
    private const val MOSAIC = TILE * 2

    /** 5% of the compared spots may be at most this far from the original (the weakest spots decide). */
    private const val MIN_P5 = 0.988

    /** And all spots together at least this close. */
    private const val MIN_MEAN = 0.993

    /** HEIC levels searched (HeifWriter 0–100). */
    private const val HEIC_LOW = 30
    private const val HEIC_HIGH = 92

    /** JPEG levels searched. */
    private const val JPEG_LOW = 55
    private const val JPEG_HIGH = 95

    /** Small photos (under about 0.3 MP) don't have room for samples: a safe fixed level is used. */
    const val SMALL_HEIC = 82
    const val SMALL_JPEG = 90

    /** HEIC level for a whole decoded photo. */
    fun heicLevel(context: Context, photo: Bitmap): Int {
        val mosaic = mosaic(photo) ?: return SMALL_HEIC
        return try {
            searchHeic(context, mosaic, TILE).first
        } finally {
            mosaic.recycle()
        }
    }

    /** JPEG level for a whole decoded photo. */
    fun jpegLevel(photo: Bitmap): Int {
        val mosaic = mosaic(photo) ?: return SMALL_JPEG
        return try {
            searchJpeg(mosaic, TILE).first
        } finally {
            mosaic.recycle()
        }
    }

    /**
     * For the size preview: the level for a ready-made 2 x 2 sample ([tile] px squares), and the encoded size
     * of the sample at that level.
     */
    fun heicForSample(context: Context, sample: Bitmap, tile: Int): Pair<Int, Long> = searchHeic(context, sample, tile)

    fun jpegForSample(sample: Bitmap, tile: Int): Pair<Int, Long> = searchJpeg(sample, tile)

    // ---------- Search ----------

    private fun searchHeic(context: Context, sample: Bitmap, tile: Int): Pair<Int, Long> {
        val ref = Luma.of(sample)
        val tmp = File(context.cacheDir, "work_smart_${System.nanoTime()}.heic")
        try {
            return search(HEIC_LOW, HEIC_HIGH) { q ->
                tmp.delete()
                val writer = HeifWriter.Builder(tmp.absolutePath, sample.width, sample.height, HeifWriter.INPUT_MODE_BITMAP)
                    .setQuality(q)
                    .setGridEnabled(true)
                    .setMaxImages(1)
                    .build()
                try {
                    writer.start()
                    writer.addBitmap(sample)
                    writer.stop(10_000L)
                } finally {
                    writer.close()
                }
                val size = tmp.length()
                val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(tmp)) { d, _, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val ok = try {
                    matches(ref, Luma.of(decoded), tile)
                } finally {
                    decoded.recycle()
                }
                ok to size
            }
        } finally {
            tmp.delete()
        }
    }

    private fun searchJpeg(sample: Bitmap, tile: Int): Pair<Int, Long> {
        val ref = Luma.of(sample)
        val out = ByteArrayOutputStream(256 * 1024)
        return search(JPEG_LOW, JPEG_HIGH) { q ->
            out.reset()
            sample.compress(Bitmap.CompressFormat.JPEG, q, out)
            val bytes = out.toByteArray()
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: return@search (false to bytes.size.toLong())
            val ok = try {
                matches(ref, Luma.of(decoded), tile)
            } finally {
                decoded.recycle()
            }
            ok to bytes.size.toLong()
        }
    }

    /**
     * Lowest level in [low]..[high] that passes (size goes up with the level, so a halving search is enough).
     * [high] is used when nothing lower passes. Returns the level and the sample's encoded size at it.
     */
    private inline fun search(low: Int, high: Int, probe: (Int) -> Pair<Boolean, Long>): Pair<Int, Long> {
        var lo = low
        var hi = high
        var hiSize = -1L
        while (hi - lo > 2) {
            val mid = (lo + hi) / 2
            val (ok, size) = probe(mid)
            if (ok) {
                hi = mid
                hiSize = size
            } else {
                lo = mid + 1
            }
        }
        if (hiSize < 0) hiSize = probe(hi).second
        return hi to hiSize
    }

    // ---------- Comparison ----------

    /** Brightness (0–255) after a light Gaussian blur, so pixel noise doesn't decide. */
    private class Luma(val w: Int, val h: Int, val v: FloatArray) {
        companion object {
            private val KERNEL: FloatArray = run {
                val k = FloatArray(7) { i -> exp(-((i - 3) * (i - 3)) / 2.0).toFloat() }
                val sum = k.sum()
                FloatArray(7) { k[it] / sum }
            }

            fun of(bmp: Bitmap): Luma {
                val w = bmp.width
                val h = bmp.height
                val px = IntArray(w * h)
                bmp.getPixels(px, 0, w, 0, 0, w, h)
                val y = FloatArray(w * h)
                for (i in px.indices) {
                    val c = px[i]
                    y[i] = 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
                }
                // Separable blur, edges clamped
                val t = FloatArray(w * h)
                for (r in 0 until h) {
                    val row = r * w
                    for (x in 0 until w) {
                        var s = 0f
                        for (k in -3..3) s += KERNEL[k + 3] * y[row + (x + k).coerceIn(0, w - 1)]
                        t[row + x] = s
                    }
                }
                for (r in 0 until h) {
                    for (x in 0 until w) {
                        var s = 0f
                        for (k in -3..3) s += KERNEL[k + 3] * t[(r + k).coerceIn(0, h - 1) * w + x]
                        y[r * w + x] = s
                    }
                }
                return Luma(w, h, y)
            }
        }
    }

    /**
     * SSIM over 8 x 8 windows (every 4 px), only inside each sample square (not across the joins).
     * Passes when both the average and the weakest 5% are close enough to the original.
     */
    private fun matches(a: Luma, b: Luma, tile: Int): Boolean {
        if (a.w != b.w || a.h != b.h) return false
        val w = a.w
        val h = a.h
        val win = 8
        val n = (win * win).toDouble()
        val c1 = (0.01 * 255) * (0.01 * 255)
        val c2 = (0.03 * 255) * (0.03 * 255)
        val av = a.v
        val bv = b.v
        val values = FloatArray((w / 4 + 1) * (h / 4 + 1))
        var count = 0
        var sum = 0.0
        var y = 0
        while (y + win <= h) {
            if ((y % tile) + win <= tile) {
                var x = 0
                while (x + win <= w) {
                    if ((x % tile) + win <= tile) {
                        var sa = 0.0
                        var sb = 0.0
                        var saa = 0.0
                        var sbb = 0.0
                        var sab = 0.0
                        for (dy in 0 until win) {
                            var i = (y + dy) * w + x
                            for (dx in 0 until win) {
                                val va = av[i].toDouble()
                                val vb = bv[i].toDouble()
                                sa += va
                                sb += vb
                                saa += va * va
                                sbb += vb * vb
                                sab += va * vb
                                i++
                            }
                        }
                        val ma = sa / n
                        val mb = sb / n
                        val va = saa / n - ma * ma
                        val vb = sbb / n - mb * mb
                        val cov = sab / n - ma * mb
                        val s = ((2 * ma * mb + c1) * (2 * cov + c2)) / ((ma * ma + mb * mb + c1) * (va + vb + c2))
                        values[count++] = s.toFloat()
                        sum += s
                    }
                    x += 4
                }
            }
            y += 4
        }
        if (count == 0) return true
        val mean = sum / count
        if (mean < MIN_MEAN) return false
        val sorted = values.copyOf(count)
        sorted.sort()
        return sorted[(count * 5) / 100] >= MIN_P5
    }

    // ---------- Samples ----------

    /**
     * 2 x 2 mosaic of 256 px squares at full resolution: the two most detailed spots, a typical one and a smooth
     * (but not empty) one. null when the photo is too small for samples.
     */
    private fun mosaic(src: Bitmap): Bitmap? {
        val w = src.width
        val h = src.height
        if (w < TILE * 2 || h < TILE * 2) return null
        val cols = (w / TILE).coerceIn(2, 8)
        val rows = (h / TILE).coerceIn(2, 8)
        val buf = IntArray(TILE * TILE)

        class Spot(val x: Int, val y: Int, val detail: Double, val bright: Double)

        val spots = ArrayList<Spot>(cols * rows)
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val x = ((w - TILE) * c / (cols - 1)) / 16 * 16
                val y = ((h - TILE) * r / (rows - 1)) / 16 * 16
                src.getPixels(buf, 0, TILE, x, y, TILE, TILE)
                var grad = 0.0
                var bright = 0.0
                var count = 0
                var yy = 0
                while (yy < TILE - 2) {
                    var xx = 0
                    while (xx < TILE - 2) {
                        val l0 = lum(buf[yy * TILE + xx])
                        grad += abs(l0 - lum(buf[yy * TILE + xx + 2])) + abs(l0 - lum(buf[(yy + 2) * TILE + xx]))
                        bright += l0
                        count++
                        xx += 3
                    }
                    yy += 3
                }
                spots += Spot(x, y, grad / count, bright / count / 255.0)
            }
        }
        val byDetail = spots.sortedByDescending { it.detail }
        val picks = LinkedHashSet<Spot>()
        picks += byDetail[0]
        picks += byDetail[1]
        picks += byDetail[byDetail.size / 2]
        // Smooth area where banding would show: least detail, but not black or blown out
        val smooth = byDetail.asReversed().firstOrNull { it.bright in 0.12..0.92 && it !in picks && it.detail > 0.5 }
            ?: byDetail[(byDetail.size * 3) / 4]
        picks += smooth
        for (s in byDetail) {
            if (picks.size >= 4) break
            picks += s
        }
        val out = Bitmap.createBitmap(MOSAIC, MOSAIC, Bitmap.Config.ARGB_8888)
        picks.take(4).forEachIndexed { i, s ->
            src.getPixels(buf, 0, TILE, s.x, s.y, TILE, TILE)
            out.setPixels(buf, 0, TILE, (i % 2) * TILE, (i / 2) * TILE, TILE, TILE)
        }
        return out
    }

    private fun lum(c: Int): Double =
        0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)
}
