package com.spacebachao.app.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * AI Enhance: any photo → 4K (3840 px on the long side) with the HDR look.
 * - Smaller photos are upscaled with the on-device AI ([SuperRes]): it rebuilds sharp edges and fine detail
 *   and removes compression blocks and noise.
 * - Photos that are already close to 4K skip the AI and get the HDR look and a crisp finish only.
 * - Android 14+: the result is an Ultra HDR photo (brighter highlights on HDR screens).
 * Everything runs on the phone; the result is saved as a new photo, the original is not changed.
 */
object Enhancer {

    const val TARGET_LONG = 3840

    /** From this size on, a photo is already near 4K: no AI upscaling. */
    private const val NO_AI_FROM = 3200

    /** Longest side given to the AI (4x → enough for 4K). Less on the CPU, which is slower. */
    private const val AI_INPUT_GPU = 1440
    private const val AI_INPUT_CPU = 1152

    enum class Stage { READING, UPSCALING, HDR, SAVING }

    data class Output(
        val file: File,
        val width: Int,
        val height: Int,
        val srcWidth: Int,
        val srcHeight: Int,
        val ai: Boolean,
        val hdr: Boolean,
        val name: String,
    )

    /** The AI runs on one thread of its own (the GPU needs the same thread throughout). */
    private val aiThread = Executors.newSingleThreadExecutor { r -> Thread(r, "ai-enhance") }.asCoroutineDispatcher()

    fun aiAvailable(context: Context): Boolean = SuperRes.available(context)

    suspend fun enhance(context: Context, uri: Uri, onProgress: (Stage, Float) -> Unit): Output {
        onProgress(Stage.READING, 0f)
        val name = withContext(Dispatchers.IO) { displayName(context, uri) }
        val (src, srcW, srcH) = withContext(Dispatchers.IO) { decode(context, uri) }
        val long = max(src.width, src.height)
        var ai = false
        val big: Bitmap = if (long >= NO_AI_FROM || !SuperRes.available(context)) {
            if (long < TARGET_LONG) scaledTo(src, TARGET_LONG) else src
        } else {
            ai = true
            upscale(context, src, onProgress)
        }
        coroutineContext.ensureActive()
        onProgress(Stage.HDR, 0f)
        val toned = try {
            HdrTone.apply(big, sharpen = if (ai) 0.12f else 0.30f)
        } finally {
            if (big !== src) big.recycle()
            src.recycle()
        }
        var hdr = false
        if (Build.VERSION.SDK_INT >= 34) {
            hdr = runCatching { HdrTone.addGainmap(toned) }.isSuccess
        }
        coroutineContext.ensureActive()
        onProgress(Stage.SAVING, 0f)
        val dir = File(context.cacheDir, "enhance").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "enhanced_${System.currentTimeMillis()}.jpg")
        try {
            withContext(Dispatchers.IO) {
                FileOutputStream(out).use { os ->
                    if (!toned.compress(Bitmap.CompressFormat.JPEG, SAVE_QUALITY, os)) throw IOException("Could not save the photo")
                }
            }
            return Output(out, toned.width, toned.height, srcW, srcH, ai, hdr, name)
        } finally {
            toned.recycle()
        }
    }

    /**
     * JPEG quality of the saved 4K photo. 90 looks the same as 95 but is about a third smaller, which matters
     * because HDR photos are never compressed later (their HDR would be lost).
     */
    private const val SAVE_QUALITY = 90

    /** AI upscaling, square by square, drawn straight into the final 4K picture (no seams). */
    private suspend fun upscale(context: Context, src: Bitmap, onProgress: (Stage, Float) -> Unit): Bitmap =
        withContext(aiThread) {
            var sr = SuperRes.open(context)
            try {
                val maxIn = if (sr.onGpu) AI_INPUT_GPU else AI_INPUT_CPU
                val input = if (max(src.width, src.height) > maxIn) scaledTo(src, maxIn) else src
                val w = input.width
                val h = input.height
                val k = TARGET_LONG.toFloat() / max(w, h) // final pixels per input pixel
                val outW = (w * k).roundToInt()
                val outH = (h * k).roundToInt()
                val pixels = IntArray(w * h)
                input.getPixels(pixels, 0, w, 0, 0, w, h)
                if (input !== src) input.recycle()

                val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
                val matrix = Matrix()

                val t = sr.tile
                val s = sr.scale
                // Each square overlaps its neighbours; only its middle part is used, so edges never show
                val margin = (t / 10).coerceAtLeast(6)
                val core = t - 2 * margin
                val cols = ceil(w / core.toFloat()).toInt()
                val rows = ceil(h / core.toFloat()).toInt()
                val total = cols * rows
                val tileIn = IntArray(t * t)
                val tileOut = IntArray(t * s * t * s)
                val tileBmp = Bitmap.createBitmap(t * s, t * s, Bitmap.Config.ARGB_8888)
                var done = 0
                try {
                    for (ty in 0 until rows) {
                        for (tx in 0 until cols) {
                            coroutineContext.ensureActive()
                            val cx0 = tx * core
                            val cy0 = ty * core
                            val cw = min(core, w - cx0)
                            val ch = min(core, h - cy0)
                            val ix0 = cx0 - margin
                            val iy0 = cy0 - margin
                            for (y in 0 until t) {
                                val sy = (iy0 + y).coerceIn(0, h - 1)
                                for (x in 0 until t) {
                                    tileIn[y * t + x] = pixels[sy * w + (ix0 + x).coerceIn(0, w - 1)]
                                }
                            }
                            try {
                                sr.run(tileIn, tileOut)
                            } catch (e: Exception) {
                                // GPU trouble on the first square: carry on with the CPU
                                if (!sr.onGpu || done > 0) throw e
                                sr.close()
                                sr = SuperRes.open(context, allowGpu = false)
                                sr.run(tileIn, tileOut)
                            }
                            tileBmp.setPixels(tileOut, 0, t * s, 0, 0, t * s, t * s)
                            // Whole-pixel edges shared with the neighbours, so nothing overlaps or leaves a gap
                            val dl = (cx0 * k).roundToInt()
                            val dt = (cy0 * k).roundToInt()
                            val dr = if (cx0 + cw >= w) outW else ((cx0 + cw) * k).roundToInt()
                            val db = if (cy0 + ch >= h) outH else ((cy0 + ch) * k).roundToInt()
                            canvas.save()
                            canvas.clipRect(dl, dt, dr, db)
                            matrix.setScale(k / s, k / s)
                            matrix.postTranslate(ix0 * k, iy0 * k)
                            canvas.drawBitmap(tileBmp, matrix, paint)
                            canvas.restore()
                            done++
                            onProgress(Stage.UPSCALING, done.toFloat() / total)
                        }
                    }
                } finally {
                    tileBmp.recycle()
                }
                out
            } finally {
                sr.close()
            }
        }

    /** Saves the result as a new photo in Pictures/Storage Compressor. */
    suspend fun saveToGallery(context: Context, output: Output): Uri = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val base = output.name.substringBeforeLast('.').ifBlank { "Photo" }.take(60)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${base}_4K_HDR.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Storage Compressor")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("Could not create the photo")
        try {
            resolver.openOutputStream(uri)?.use { os -> output.file.inputStream().use { it.copyTo(os) } }
                ?: throw IOException("Could not write the photo")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        uri
    }

    /** Decoded photo (upright, sRGB, at most 4K-ish), plus the original width and height. */
    private fun decode(context: Context, uri: Uri): Triple<Bitmap, Int, Int> {
        var ow = 0
        var oh = 0
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            ow = info.size.width
            oh = info.size.height
            val long = max(ow, oh)
            if (long > 4096) {
                val f = TARGET_LONG.toFloat() / long
                d.setTargetSize((ow * f).roundToInt().coerceAtLeast(1), (oh * f).roundToInt().coerceAtLeast(1))
            }
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        val argb = if (bmp.config != Bitmap.Config.ARGB_8888) {
            bmp.copy(Bitmap.Config.ARGB_8888, false).also { bmp.recycle() }
        } else {
            bmp
        }
        return Triple(argb, ow, oh)
    }

    private fun scaledTo(src: Bitmap, longSide: Int): Bitmap {
        val f = longSide.toFloat() / max(src.width, src.height)
        return Bitmap.createScaledBitmap(
            src,
            (src.width * f).roundToInt().coerceAtLeast(1),
            (src.height * f).roundToInt().coerceAtLeast(1),
            true,
        )
    }

    private fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: "Photo"
}
