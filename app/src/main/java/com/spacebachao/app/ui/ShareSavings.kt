package com.spacebachao.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.google.android.play.core.review.ReviewManagerFactory
import com.spacebachao.app.readableSize
import java.io.File
import java.io.FileOutputStream

/** The Activity behind a Compose context (null if there is none). */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Google Play page of this app. */
fun playLink(context: Context) = "https://play.google.com/store/apps/details?id=${context.packageName}"

/**
 * "Share my savings": a picture card (1080 × 1350) with the space freed, plus a line of text and the
 * Play Store link, through Android's share sheet. Nothing about the user's files is in it.
 */
object ShareSavings {
    fun share(context: Context, savedBytes: Long, totalSaved: Long, files: Int) {
        runCatching {
            val bmp = render(savedBytes, totalSaved, files)
            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            val file = File(dir, "storage-compressor-savings.png")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val text = "I just freed ${savedBytes.readableSize()} on my phone with Storage Compressor. " +
                "Same photos and videos, much less space. ${playLink(context)}"
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, text)
                clipData = ClipData.newRawUri("", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share your savings"))
        }
    }

    /** Tells friends about the app (text and link only). */
    fun shareApp(context: Context) {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Phone full? Storage Compressor shrinks photos and videos right on the phone, " +
                        "same quality, much less space: ${playLink(context)}",
                )
            }
            context.startActivity(Intent.createChooser(send, "Share Storage Compressor"))
        }
    }

    private fun render(saved: Long, total: Long, files: Int): Bitmap {
        val w = 1080
        val h = 1350
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        // Flat dark slate (the app's theme) with a soft light at the top right
        c.drawColor(0xFF0A0F17.toInt())
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        glow.shader = RadialGradient(w * 0.85f, h * 0.05f, w * 0.9f, 0xFF18233A.toInt(), 0x0018233A, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glow)

        drawLogo(c, (w - 210) / 2f, 130f, 210f)

        val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE8EDF5.toInt()
            textSize = 66f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        c.drawText("I just freed", w / 2f, 520f, label)

        val number = saved.readableSize()
        val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 210f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        while (big.measureText(number) > w - 120 && big.textSize > 90f) big.textSize -= 6f
        val tw = big.measureText(number)
        big.shader = LinearGradient(
            w / 2f - tw / 2, 0f, w / 2f + tw / 2, 0f,
            intArrayOf(0xFF27CCEF.toInt(), 0xFF6A7DF4.toInt(), 0xFFA256F6.toInt()), null, Shader.TileMode.CLAMP,
        )
        c.drawText(number, w / 2f, 760f, big)

        val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8B98AD.toInt()
            textSize = 46f
            textAlign = Paint.Align.CENTER
        }
        c.drawText("on my phone, without deleting a single memory", w / 2f, 860f, sub)
        val line2 = when {
            total > saved -> "${total.readableSize()} saved in total"
            files > 0 -> "$files photos & videos, same quality"
            else -> "Same quality, much less space"
        }
        c.drawText(line2, w / 2f, 926f, sub)

        // "Storage Compressor" with "Compressor" in the brand gradient
        val brand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 62f
            typeface = bold
        }
        val first = "Storage "
        val second = "Compressor"
        val wFirst = brand.measureText(first)
        val wSecond = brand.measureText(second)
        val start = (w - wFirst - wSecond) / 2f
        brand.color = 0xFFE8EDF5.toInt()
        c.drawText(first, start, 1130f, brand)
        brand.shader = LinearGradient(
            start + wFirst, 0f, start + wFirst + wSecond, 0f,
            intArrayOf(0xFF27CCEF.toInt(), 0xFF6A7DF4.toInt(), 0xFFA256F6.toInt()), null, Shader.TileMode.CLAMP,
        )
        c.drawText(second, start + wFirst, 1130f, brand)

        // "Free on Google Play" pill
        val pill = RectF(w / 2f - 270f, 1180f, w / 2f + 270f, 1264f)
        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6366F1.toInt() }
        c.drawRoundRect(pill, 42f, 42f, pillBg)
        val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE8EDF5.toInt()
            textSize = 40f
            typeface = bold
            textAlign = Paint.Align.CENTER
        }
        c.drawText("Free on Google Play", w / 2f, 1236f, pillText)
        return bmp
    }

    /** Same shapes and colours as drawLogoMark() in Logo.kt: dark tile, cyan → violet arrows, white line. */
    private fun drawLogo(c: Canvas, x: Float, y: Float, s: Float) {
        val tile = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111824.toInt() }
        c.drawRoundRect(RectF(x, y, x + s, y + s), s * 0.26f, s * 0.26f, tile)
        val rimW = s * 0.012f
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF26344F.toInt()
            style = Paint.Style.STROKE
            strokeWidth = rimW
        }
        c.drawRoundRect(RectF(x + rimW / 2, y + rimW / 2, x + s - rimW / 2, y + s - rimW / 2), s * 0.26f, s * 0.26f, rim)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = s * 0.08f
            strokeCap = Paint.Cap.ROUND
        }
        val arrow = Paint(line).apply {
            shader = LinearGradient(
                0f, y + 0.17f * s, 0f, y + 0.83f * s,
                intArrayOf(0xFF5FD3F8.toInt(), 0xFF7B86F5.toInt(), 0xFFA25CF6.toInt()), null, Shader.TileMode.CLAMP,
            )
        }
        fun ln(x1: Float, y1: Float, x2: Float, y2: Float, pt: Paint) = c.drawLine(x + x1 * s, y + y1 * s, x + x2 * s, y + y2 * s, pt)
        // Middle line
        ln(0.27f, 0.5f, 0.73f, 0.5f, line)
        // Top arrow pointing down
        ln(0.5f, 0.17f, 0.5f, 0.40f, arrow)
        ln(0.38f, 0.29f, 0.5f, 0.41f, arrow)
        ln(0.62f, 0.29f, 0.5f, 0.41f, arrow)
        // Bottom arrow pointing up
        ln(0.5f, 0.83f, 0.5f, 0.60f, arrow)
        ln(0.38f, 0.71f, 0.5f, 0.59f, arrow)
        ln(0.62f, 0.71f, 0.5f, 0.59f, arrow)
    }
}

/** Play's in-app rating popup (Google decides whether it actually appears). */
object Rating {
    fun ask(activity: Activity) {
        runCatching {
            val manager = ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { task ->
                if (task.isSuccessful) runCatching { manager.launchReviewFlow(activity, task.result) }
            }
        }
    }
}
