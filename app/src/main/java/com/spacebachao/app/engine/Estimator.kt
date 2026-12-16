package com.spacebachao.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import androidx.heifwriter.HeifWriter
import com.spacebachao.app.data.FileOps
import com.spacebachao.app.data.Kind
import com.spacebachao.app.data.MediaFile
import com.spacebachao.app.data.Mode
import com.spacebachao.app.data.Quality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Size of the selected files now, and the expected size after compressing them. */
data class Estimate(val before: Long, val after: Long) {
    val saved: Long get() = (before - after).coerceAtLeast(0)
    val percent: Int get() = if (before > 0) (saved * 100 / before).toInt() else 0
}

/**
 * Works out how big the files will be after compression, before anything is changed:
 * - photos: a few sample photos are really encoded (4 small crops each, at the final resolution)
 * - videos: new bitrate x length
 * - PDFs: one or two pages are really rendered and encoded
 * Files that would be left alone (saving too small) count at their full size.
 */
object Estimator {

    private const val CROP = 320
    private const val MAX_PHOTO_SAMPLES = 3
    private const val MAX_VIDEO_PROBES = 25
    private const val MAX_PDF_SAMPLES = 3

    /** Expected size / original size, per file + level + format, so moving back to a level is instant. */
    private val ratios = LruCache<String, Double>(600)

    suspend fun estimate(context: Context, files: List<MediaFile>, quality: Quality, heic: Boolean, mode: Mode): Estimate =
        withContext(Dispatchers.IO) {
            val before = files.sumOf { it.size }
            var after = 0L
            after += photos(context, files.filter { it.kind == Kind.IMAGE }, quality, heic, mode)
            coroutineContext.ensureActive()
            after += sampled(files.filter { it.kind == Kind.VIDEO }, MAX_VIDEO_PROBES, "v${quality.level}") {
                VideoCompressor.estimateSize(context, it, quality)
            }
            coroutineContext.ensureActive()
            after += sampled(files.filter { it.kind == Kind.PDF }, MAX_PDF_SAMPLES, "p${quality.level}") {
                PdfCompressor.estimateSize(context, it, quality)
            }
            Estimate(before, after.coerceAtMost(before))
        }

    /** Estimates up to [limit] files directly; the rest get the average ratio of those. */
    private suspend fun sampled(files: List<MediaFile>, limit: Int, tag: String, one: (MediaFile) -> Long): Long {
        if (files.isEmpty()) return 0L
        val picks = spread(files, limit)
        var sumSize = 0L
        var sumAfter = 0.0
        for (f in picks) {
            coroutineContext.ensureActive()
            val key = "$tag|${f.key}|${f.size}"
            val ratio = ratios.get(key) ?: (one(f).toDouble() / f.size.coerceAtLeast(1)).coerceIn(0.0, 1.0)
                .also { ratios.put(key, it) }
            sumSize += f.size
            sumAfter += f.size * ratio
        }
        val pickedKeys = picks.map { it.key }.toHashSet()
        val avg = if (sumSize > 0) sumAfter / sumSize else 1.0
        val rest = files.filter { it.key !in pickedKeys }.sumOf { it.size }
        return (sumAfter + rest * avg).toLong()
    }

    private suspend fun photos(context: Context, files: List<MediaFile>, q: Quality, heic: Boolean, mode: Mode): Long {
        if (files.isEmpty()) return 0L
        val heicOk = heic && ImageCompressor.heicSupported
        // Photos in WhatsApp-type folders stay JPEG in Replace mode, so they are estimated separately
        val (asHeic, asJpeg) = files.partition { heicOk && (mode == Mode.KEEP_BOTH || FileOps.heicAllowedIn(it.relativePath)) }
        return sampled(asHeic, MAX_PHOTO_SAMPLES, "h${q.level}") { photoSize(context, it, q, true) } +
            sampled(asJpeg, MAX_PHOTO_SAMPLES, "j${q.level}") { photoSize(context, it, q, false) }
    }

    /** First, middle and last (biggest to smallest), so the sample covers different sizes. */
    private fun spread(files: List<MediaFile>, limit: Int): List<MediaFile> {
        if (files.size <= limit) return files
        val sorted = files.sortedByDescending { it.size }
        return (0 until limit).map { i -> sorted[(i * (sorted.size - 1)) / (limit - 1).coerceAtLeast(1)] }.distinctBy { it.key }
    }

    /** One photo: 4 crops at the final resolution are encoded, then scaled up to the whole photo. */
    private fun photoSize(context: Context, file: MediaFile, q: Quality, heic: Boolean): Long {
        return try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(file.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return modelSize(file, q, heic)

            val long = max(w, h)
            val scale = q.maxLongSide?.let { if (long > it) it.toFloat() / long else 1f } ?: 1f
            val outPixels = (w * scale).toDouble() * (h * scale)
            val srcCrop = (CROP / scale).roundToInt()
            if (w < srcCrop * 2 || h < srcCrop * 2) return modelSize(file, q, heic)

            val decoder = resolver.openInputStream(file.uri)?.use { newRegionDecoder(it) } ?: return modelSize(file, q, heic)
            val tile = Bitmap.createBitmap(CROP * 2, CROP * 2, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(tile)
                var sample = 1
                while (srcCrop / (sample * 2) >= CROP) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val centers = listOf(0.3f to 0.3f, 0.7f to 0.3f, 0.3f to 0.7f, 0.7f to 0.7f)
                centers.forEachIndexed { i, (cx, cy) ->
                    val left = ((w * cx).roundToInt() - srcCrop / 2).coerceIn(0, w - srcCrop)
                    val top = ((h * cy).roundToInt() - srcCrop / 2).coerceIn(0, h - srcCrop)
                    val part = decoder.decodeRegion(Rect(left, top, left + srcCrop, top + srcCrop), opts) ?: return modelSize(file, q, heic)
                    val sized = if (part.width != CROP || part.height != CROP) {
                        Bitmap.createScaledBitmap(part, CROP, CROP, true).also { if (it !== part) part.recycle() }
                    } else {
                        part
                    }
                    canvas.drawBitmap(sized, ((i % 2) * CROP).toFloat(), ((i / 2) * CROP).toFloat(), null)
                    sized.recycle()
                }
            } finally {
                decoder.recycle()
            }
            val bytes = try {
                when {
                    // Smart: the same search the compressor does, on these samples
                    q.isSmart && heic -> runCatching { SmartQuality.heicForSample(context, tile, CROP).second }
                        .getOrElse { encodeHeic(context, tile, q) }
                    q.isSmart -> runCatching { SmartQuality.jpegForSample(tile, CROP).second }.getOrElse { encodeJpeg(tile, q) }
                    heic -> encodeHeic(context, tile, q)
                    else -> encodeJpeg(tile, q)
                }
            } finally {
                tile.recycle()
            }
            val estimate = (bytes * outPixels / (4.0 * CROP * CROP)).toLong() + 12L * 1024
            // The app keeps the original when the saving is under 15%
            if (estimate > file.size * 0.85) file.size else min(estimate, file.size)
        } catch (e: Throwable) {
            modelSize(file, q, heic)
        }
    }

    private fun encodeJpeg(bmp: Bitmap, q: Quality): Long {
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, q.jpegQuality, out)
        return out.size().toLong()
    }

    private fun encodeHeic(context: Context, bmp: Bitmap, q: Quality): Long {
        val tmp = File(context.cacheDir, "work_estimate_${System.nanoTime()}.heic")
        return try {
            val writer = HeifWriter.Builder(tmp.absolutePath, bmp.width, bmp.height, HeifWriter.INPUT_MODE_BITMAP)
                .setQuality(q.heicQuality)
                .setGridEnabled(true)
                .setMaxImages(1)
                .build()
            try {
                writer.start()
                writer.addBitmap(bmp)
                writer.stop(10_000L)
            } finally {
                writer.close()
            }
            tmp.length().takeIf { it > 0 } ?: encodeJpeg(bmp, q) / 2
        } catch (e: Exception) {
            encodeJpeg(bmp, q) / 2
        } finally {
            tmp.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun newRegionDecoder(stream: InputStream): BitmapRegionDecoder? =
        if (Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(stream)
        else BitmapRegionDecoder.newInstance(stream, false)

    /** Rough guess when a photo can't be sampled. */
    private fun modelSize(file: MediaFile, q: Quality, heic: Boolean): Long {
        val base = 0.12 + 0.55 * (q.nominal / 100.0).pow(1.6)
        val ratio = (if (heic) base * 0.6 else base) * (q.maxLongSide?.let { side ->
            val long = max(file.width, file.height)
            if (long > side) (side.toDouble() / long).pow(2) else 1.0
        } ?: 1.0)
        val estimate = (file.size * ratio).toLong()
        return if (estimate > file.size * 0.85) file.size else estimate
    }
}
