package com.spacebachao.app.engine

import com.spacebachao.app.data.Kind
import com.spacebachao.app.data.MediaFile
import com.spacebachao.app.data.Quality
import kotlin.math.pow

/** How much space the files on the phone could give back (Home's "You can free up" card). */
data class SavingsPotential(val bytes: Long = 0L, val photos: Int = 0, val videos: Int = 0) {
    val files: Int get() = photos + videos

    companion object {
        val NONE = SavingsPotential()

        fun of(files: List<MediaFile>, quality: Quality, heic: Boolean): SavingsPotential {
            var bytes = 0L
            var photos = 0
            var videos = 0
            for (f in files) {
                val s = Potential.saving(f, quality, heic)
                if (s <= 0L) continue
                bytes += s
                if (f.kind == Kind.VIDEO) videos++ else photos++
            }
            return SavingsPotential(bytes, photos, videos)
        }
    }
}

/**
 * Quick guess of the size after compression from what the media index already knows (resolution, length),
 * without opening any file. Used for the "You can free up" number and "Select the biggest wins";
 * the exact numbers come from [Estimator] once files are selected.
 */
object Potential {
    fun after(f: MediaFile, q: Quality, heic: Boolean): Long {
        val level = q.nominal / 100.0
        return when (f.kind) {
            Kind.IMAGE -> {
                val px = f.width.toLong() * f.height.toLong()
                if (px <= 0L) return (f.size * 0.6).toLong()
                val side = maxOf(f.width, f.height)
                val scale = q.maxLongSide?.let { if (side > it) (it.toDouble() / side).pow(2) else 1.0 } ?: 1.0
                // Bits per pixel after compression at this level (HEIC needs about half of JPEG)
                val bpp = (if (heic) 0.8 else 1.5) * (0.45 + level)
                minOf(f.size, (px * scale * bpp / 8).toLong())
            }
            Kind.VIDEO -> {
                val dur = f.durationMs
                if (dur <= 0L) return (f.size * 0.6).toLong()
                val bitrate = f.size * 8_000.0 / dur // bits per second
                // Same idea as the video engine: Smart = a size made for the resolution; a level = a share of the
                // original bitrate, never below a floor
                val target = if (q.isSmart) {
                    VideoCompressor.smartGuess(bitrate.toLong(), f.width, f.height)
                } else {
                    maxOf(bitrate * q.hevcRatio, 1_200_000.0 * (0.4 + level))
                }
                minOf(f.size, (target * dur / 8_000).toLong())
            }
            Kind.PDF -> (f.size * 0.5).toLong()
        }
    }

    /** Bytes compressing [f] would give back; 0 when the app would leave it alone (saving too small). */
    fun saving(f: MediaFile, q: Quality, heic: Boolean): Long {
        val a = after(f, q, heic)
        val maxRatio = if (f.kind == Kind.VIDEO) 0.90 else 0.85
        return if (a > f.size * maxRatio) 0L else f.size - a
    }
}
