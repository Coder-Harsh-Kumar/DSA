package com.spacebachao.app.data

import android.net.Uri
import kotlin.math.pow
import kotlin.math.roundToInt

enum class Kind(val label: String, val plural: String) {
    IMAGE("Photo", "Photos"),
    VIDEO("Video", "Videos"),
    PDF("PDF", "PDFs"),
}

/** REPLACE = compressed file takes the original's place. KEEP_BOTH = a separate smaller copy. */
enum class Mode { REPLACE, KEEP_BOTH }

/** Sizes are shown the way Android shows them (1 GB = 1000 MB), so they match the phone's own settings. */
private const val GB = 1_000_000_000L

/** Free plan: files up to this total (original size, all types together) can be compressed. */
const val FREE_LIMIT_BYTES = 10 * GB

/** Pro plan: files up to this size (original size) every calendar month. */
const val PRO_MONTH_LIMIT_BYTES = 50 * GB

/** How long originals can stay in the Bin (every plan). */
const val MAX_BIN_DAYS = 30

/**
 * Plans differ only in space: Free (10 GB in total) and Pro (no limit, ₹249 a year). Every feature is in both.
 * PRO_PLUS is kept only so older purchases and coupons keep working; it is the same as Pro.
 */
enum class Tier(val label: String) {
    FREE("Free"),
    PRO("Pro"),
    PRO_PLUS("Pro");

    /** FREE: in total. null = no limit. */
    val limitBytes: Long?
        get() = when (this) {
            FREE -> FREE_LIMIT_BYTES
            PRO, PRO_PLUS -> null
        }

    /** The plan as shown to the user (PRO_PLUS counts as Pro). */
    val plan: Tier
        get() = if (this == PRO_PLUS) PRO else this

    val maxBinDays: Int
        get() = MAX_BIN_DAYS

    fun atLeast(other: Tier): Boolean = ordinal >= other.ordinal
}

/** Plans shown on the plans screen. */
val PLAN_TIERS = listOf(Tier.FREE, Tier.PRO)

/** A coupon this phone has redeemed. until = Long.MAX_VALUE means no end date. */
data class CouponGrant(val hash: String, val tier: Tier, val until: Long)

/**
 * How much quality to keep. [SMART] (the default, and the only choice on Free) finds, for each photo, the
 * smallest size that still looks the same (see SmartQuality); videos get a size made for how big they are.
 * Pro can instead pick a level from 10% to 95% (in steps of 5), also per file. Below 50%, photos also get a
 * smaller resolution.
 */
data class Quality(val level: Int) {
    val isSmart: Boolean get() = level == SMART_LEVEL

    /** Level the engine settings follow. Smart uses Balanced for anything it doesn't decide itself (PDFs). */
    private val l: Int get() = if (isSmart) SMART_FALLBACK else level.coerceIn(MIN, MAX)

    /** Level for quick guesses (Home's "You can free up"): Smart usually lands about here. */
    val nominal: Int get() = if (isSmart) SMART_NOMINAL else l

    val jpegQuality: Int get() = (l + 8).coerceIn(35, 95)
    val heicQuality: Int get() = l.coerceIn(20, 95)
    val hevcRatio: Double get() = 0.10 + 0.50 * (nominal / 100.0).pow(1.5)
    val avcRatio: Double get() = (hevcRatio + 0.22).coerceAtMost(0.85)
    val floorFactor: Double get() = 0.3 + l / 100.0
    val pdfDpi: Int get() = 60 + (l * 1.2).roundToInt()
    val pdfJpegQuality: Int get() = (l + 5).coerceIn(35, 92)

    /** Longest side of a photo in pixels after compression. null = same resolution. */
    val maxLongSide: Int? get() = if (l >= 50) null else 1600 + (l - 10) * 60

    val label: String
        get() = when {
            isSmart -> "Smart"
            l >= 88 -> "High quality"
            l >= 65 -> "Balanced"
            l >= 40 -> "Max saving"
            else -> "Smallest size"
        }

    val description: String
        get() = when {
            isSmart -> "Each file gets the smallest size that still looks exactly the same"
            l >= 88 -> "Looks identical, even when zoomed in"
            l >= 65 -> "No visible difference, great savings"
            l >= 50 -> "Big savings, slight softness when zoomed in"
            else -> "Smallest files. Photos also get a lower resolution"
        }

    companion object {
        const val MIN = 10
        const val MAX = 95
        const val STEP = 5
        const val SMART_LEVEL = 0
        private const val SMART_FALLBACK = 75
        private const val SMART_NOMINAL = 62

        fun of(level: Int): Quality =
            if (level == SMART_LEVEL) SMART else Quality(((level + STEP / 2) / STEP * STEP).coerceIn(MIN, MAX))

        val SMART = Quality(SMART_LEVEL)
        val HIGH = of(90)
        val BALANCED = of(75)
        val MAX_SAVING = of(50)
    }
}

data class MediaFile(
    val uri: Uri,
    val id: Long,
    val name: String,
    val size: Long,
    val mime: String,
    val kind: Kind,
    val dateTakenMs: Long = 0,
    val dateModifiedMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    /** Real file path (used only to put the original date back on the file). */
    val path: String? = null,
    /** Folder inside phone storage, e.g. "DCIM/Camera/". */
    val relativePath: String? = null,
) {
    val key: String
        get() = keyFor(kind, id, uri)

    companion object {
        fun keyFor(kind: Kind, id: Long, uri: Uri): String =
            if (kind == Kind.PDF) uri.toString() else "${kind.name}:$id"
    }
}

enum class ItemStatus { SAVED, SKIPPED, FAILED }

data class ResultItem(
    val name: String,
    val kind: Kind,
    val before: Long,
    val after: Long,
    val status: ItemStatus,
    val note: String = "",
    val key: String = "",
    /** Photos only, for "Compare": the original (Bin copy path or uri) and the compressed file (uri). */
    val beforeRef: String? = null,
    val afterRef: String? = null,
)

data class BinEntry(
    val id: String,
    val key: String,
    val name: String,
    val kind: Kind,
    val mime: String,
    val uri: String,
    val binPath: String,
    val originalSize: Long,
    val compressedSize: Long,
    val createdAt: Long,
    val dateTakenMs: Long,
    val dateModifiedMs: Long = 0,
    val path: String? = null,
    /** Folder of the original, so it can be put back in the same place. */
    val relativePath: String? = null,
    /** When the original was replaced by a new file (HEIC), the uri of that new file. */
    val replacementUri: String? = null,
)

/**
 * Thrown when a file is deliberately left alone (not an error).
 * permanent = true means the file won't be offered again.
 */
class SkipException(message: String, val permanent: Boolean = true) : Exception(message)
