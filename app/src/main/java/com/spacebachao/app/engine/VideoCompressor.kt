package com.spacebachao.app.engine

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.Mp4LocationData
import androidx.media3.container.Mp4TimestampData
import androidx.media3.container.XmpData
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMuxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.spacebachao.app.data.MediaFile
import com.spacebachao.app.data.Quality
import com.spacebachao.app.data.SkipException
import com.spacebachao.app.data.Stamps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.pow

/**
 * Converts a video to H.265 (HEVC) with the phone's hardware encoder.
 * Resolution and FPS stay the same, only the bitrate goes down.
 * The original date and location are written back into the MP4 so the gallery order stays the same.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
object VideoCompressor {

    /** Seconds from 1904-01-01 to 1970-01-01 (MP4 time starts in 1904). */
    private const val MP4_EPOCH_OFFSET_S = 2_082_844_800L

    private data class Probe(
        val durationMs: Long,
        val bitrate: Long,
        val width: Int,
        val height: Int,
        val hasVideo: Boolean,
        val latitude: Float?,
        val longitude: Float?,
        /** Frames per second (0 = unknown). */
        val fps: Float = 0f,
        /** The video is already H.265 (HEVC). */
        val isHevc: Boolean = false,
    )

    private val hevcSupported: Boolean by lazy {
        runCatching { EncoderUtil.getSupportedEncoders(MimeTypes.VIDEO_H265).isNotEmpty() }
            .getOrDefault(false)
    }

    suspend fun compress(
        context: Context,
        file: MediaFile,
        readUri: Uri,
        quality: Quality,
        out: File,
        onProgress: (Float) -> Unit,
        stamp: String? = null,
        /** H.264 instead of H.265, for copies sent to other people (plays everywhere). */
        preferAvc: Boolean = false,
        /** false = the location is left out (copies sent to other people). */
        keepLocation: Boolean = true,
    ) {
        val probe = withContext(Dispatchers.IO) { probe(context, readUri) }
        if (!probe.hasVideo) throw SkipException("No video track in this file")

        val durationMs = if (probe.durationMs > 0) probe.durationMs else file.durationMs
        val originalBitrate = when {
            probe.bitrate > 0 -> probe.bitrate
            durationMs > 0 -> file.size * 8_000L / durationMs
            else -> 0L
        }
        if (originalBitrate <= 0) throw SkipException("Could not read video info")

        val useHevc = hevcSupported && !preferAvc
        val target = targetBitrate(originalBitrate, probe, useHevc, quality)
            ?: throw SkipException("Already compressed, nothing to gain")

        val createdMs = if (file.dateTakenMs > 0) file.dateTakenMs else file.dateModifiedMs
        val lat = if (keepLocation) probe.latitude else null
        val lon = if (keepLocation) probe.longitude else null

        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Unit> { cont ->
                val handler = Handler(Looper.getMainLooper())
                val holder = ProgressHolder()
                lateinit var transformer: Transformer

                val poll = object : Runnable {
                    override fun run() {
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(holder.progress / 100f)
                        }
                        handler.postDelayed(this, 400)
                    }
                }

                // Original date + location into the new MP4
                val muxerFactory = InAppMuxer.Factory.Builder()
                    .setMetadataProvider { entries ->
                        if (createdMs > 0) {
                            val mp4Time = createdMs / 1000L + MP4_EPOCH_OFFSET_S
                            entries.removeAll { it is Mp4TimestampData }
                            entries.add(Mp4TimestampData(mp4Time, mp4Time))
                        }
                        if (lat != null && lon != null) {
                            entries.removeAll { it is Mp4LocationData }
                            entries.add(Mp4LocationData(lat, lon))
                        } else if (!keepLocation) {
                            entries.removeAll { it is Mp4LocationData }
                        }
                        // Tag: "compressed by Storage Compressor" (see Stamps)
                        if (stamp != null) {
                            entries.removeAll { it is XmpData }
                            entries.add(XmpData(Stamps.xmp(stamp).toByteArray(Charsets.UTF_8)))
                        }
                    }
                    .build()

                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrate(target).build()
                    )
                    .setEnableFallback(true)
                    .build()

                transformer = Transformer.Builder(context)
                    .setVideoMimeType(if (useHevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
                    .setEncoderFactory(encoderFactory)
                    .setMuxerFactory(muxerFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            handler.removeCallbacks(poll)
                            if (cont.isActive) cont.resume(Unit)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            handler.removeCallbacks(poll)
                            if (cont.isActive) {
                                cont.resumeWithException(
                                    SkipException("This video could not be compressed (code ${exportException.errorCode})")
                                )
                            }
                        }
                    })
                    .build()

                cont.invokeOnCancellation {
                    handler.post {
                        handler.removeCallbacks(poll)
                        transformer.cancel()
                    }
                }

                if (cont.isActive) {
                    transformer.start(MediaItem.fromUri(readUri), out.absolutePath)
                    handler.post(poll)
                }
            }
        }
    }

    /**
     * Expected size after compression, without compressing: new video bitrate x length, plus the sound
     * (copied as it is, about 160 kbps). Returns the original size when the video would be left alone.
     */
    fun estimateSize(context: Context, file: MediaFile, quality: Quality): Long {
        val probe = runCatching { probe(context, file.uri) }.getOrNull() ?: return file.size
        if (!probe.hasVideo) return file.size
        val durationMs = if (probe.durationMs > 0) probe.durationMs else file.durationMs
        if (durationMs <= 0) return file.size
        val originalBitrate = if (probe.bitrate > 0) probe.bitrate else file.size * 8_000L / durationMs
        if (originalBitrate <= 0) return file.size
        val target = targetBitrate(originalBitrate, probe, hevcSupported, quality) ?: return file.size
        val estimate = (target + 160_000L) * durationMs / 8_000L + 64L * 1024
        return if (estimate > file.size * 0.90) file.size else estimate
    }

    /** null = not worth compressing (bitrate already low). */
    private fun targetBitrate(original: Long, probe: Probe, hevc: Boolean, q: Quality): Int? {
        if (q.isSmart) return smartBitrate(original, probe.width, probe.height, probe.fps, hevc, probe.isHevc)
        val pixels = probe.width.toLong() * probe.height
        val floor = when {
            pixels >= 7_500_000 -> 12_000_000L // 4K
            pixels >= 3_300_000 -> 7_000_000L  // 1440p
            pixels >= 1_900_000 -> 4_000_000L  // 1080p
            pixels >= 850_000 -> 2_200_000L    // 720p
            else -> 1_000_000L
        }
        val minBitrate = ((if (hevc) floor else floor * 3 / 2) * q.floorFactor).toLong()
        val ratio = if (hevc) q.hevcRatio else q.avcRatio
        val target = maxOf((original * ratio).toLong(), minBitrate)
        if (target > original * 0.8) return null
        return target.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /**
     * Smart: bits per pixel that keep a phone video looking the same with H.265 (half as much again for H.264
     * copies). Higher frame rates need a little less per frame. A video that is already H.264 still gets at
     * least a 40% saving from the better format; one that is already H.265 and lean is left alone.
     */
    private fun smartBitrate(original: Long, width: Int, height: Int, fps: Float, hevc: Boolean, sourceHevc: Boolean): Int? {
        val pixels = width.toLong() * height
        if (pixels <= 0L) return null
        val rate = if (fps in 5f..240f) fps.toDouble() else 30.0
        var target = pixels * 30.0 * smartBpp(pixels) * (rate / 30.0).pow(0.75)
        if (!hevc) target *= 1.5
        if (hevc && !sourceHevc) {
            // H.264 → H.265: the newer format needs about 40% less for the same look, so that much is always safe
            target = minOf(target, original * 0.60)
        } else if (target > original * 0.75) {
            // Same format and already lean: not worth it
            return null
        }
        return target.toLong().coerceIn(150_000L, Int.MAX_VALUE.toLong()).toInt()
    }

    /** Bits per pixel per frame (at 30 fps) for H.265 that still looks the same, by resolution. */
    private fun smartBpp(pixels: Long): Double = when {
        pixels >= 7_500_000 -> 0.050 // 4K
        pixels >= 3_300_000 -> 0.058 // 1440p
        pixels >= 1_900_000 -> 0.068 // 1080p
        pixels >= 850_000 -> 0.085   // 720p
        else -> 0.11
    }

    /** Quick guess of the Smart bitrate from what the media index knows (no file opened). */
    fun smartGuess(originalBitrate: Long, width: Int, height: Int): Double {
        val pixels = width.toLong() * height
        if (pixels <= 0L || originalBitrate <= 0L) return originalBitrate * 0.5
        val target = pixels * 30.0 * smartBpp(pixels)
        return minOf(target, originalBitrate * 0.6)
    }

    private fun probe(context: Context, uri: Uri): Probe {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val (lat, lon) = parseIso6709(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION))
            val durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frames = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0L
            val fps = if (frames > 0 && durationMs > 0) frames * 1000f / durationMs else 0f
            return Probe(
                durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                bitrate = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L,
                width = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0,
                height = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0,
                hasVideo = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes",
                latitude = lat,
                longitude = lon,
                fps = fps,
                isHevc = videoMime(context, uri) == MimeTypes.VIDEO_H265,
            )
        } catch (e: Exception) {
            throw SkipException("Could not read this video")
        } finally {
            runCatching { r.release() }
        }
    }

    /** The video track's format, e.g. "video/hevc" (null if it can't be read). */
    private fun videoMime(context: Context, uri: Uri): String? {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(context, uri, null)
            (0 until ex.trackCount)
                .mapNotNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
                .firstOrNull { it.startsWith("video/") }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { ex.release() }
        }
    }

    /** Parses a location string like "+28.6139+077.2090/" into lat/lon. */
    private fun parseIso6709(value: String?): Pair<Float?, Float?> {
        if (value.isNullOrBlank()) return null to null
        val m = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""").find(value) ?: return null to null
        val lat = m.groupValues[1].toFloatOrNull()
        val lon = m.groupValues[2].toFloatOrNull()
        if (lat == null || lon == null) return null to null
        if (lat == 0f && lon == 0f) return null to null
        return lat to lon
    }
}
