package com.spacebachao.app

import android.app.Application
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spacebachao.app.data.FREE_LIMIT_BYTES
import com.spacebachao.app.data.Kind
import com.spacebachao.app.data.MediaFile
import com.spacebachao.app.data.Mode
import com.spacebachao.app.data.Plan
import com.spacebachao.app.data.Prefs
import com.spacebachao.app.data.Quality
import com.spacebachao.app.data.SkipException
import com.spacebachao.app.data.Tier
import com.spacebachao.app.data.UsageVault
import com.spacebachao.app.engine.Estimate
import com.spacebachao.app.engine.Estimator
import com.spacebachao.app.engine.ImageCompressor
import com.spacebachao.app.engine.PdfCompressor
import com.spacebachao.app.engine.VideoCompressor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

/** One file ready to be shared (compressed, or the original when it was already small). */
data class SharedOut(val file: File, val mime: String, val name: String, val before: Long, val after: Long, val note: String? = null)

data class ShareState(
    val loading: Boolean = true,
    /** Files received from the other app that can be compressed. */
    val items: List<MediaFile> = emptyList(),
    /** Files that are passed on unchanged (e.g. GIFs). */
    val passThrough: List<Uri> = emptyList(),
    val quality: Quality = Quality.BALANCED,
    /** Smart quality (Pro can turn it off and use its own level). */
    val smart: Boolean = true,
    /** Leave the location out of the shared copies (on by default: they go to other people). */
    val stripLocation: Boolean = true,
    val estimate: Estimate? = null,
    val estimating: Boolean = false,
    val running: Boolean = false,
    val index: Int = 0,
    val progress: Float = -1f,
    val outputs: List<SharedOut> = emptyList(),
    val done: Boolean = false,
    val tier: Tier = Tier.FREE,
    /** Free plan: space left (null = no limit). */
    val left: Long? = null,
    val online: Boolean = true,
    val netPrompt: Boolean = false,
    val error: String? = null,
) {
    val totalSize: Long get() = items.sumOf { it.size }
    /** Free always uses Smart; Pro uses Smart or its own level. */
    val effectiveQuality: Quality get() = if (tier == Tier.FREE || smart) FREE_QUALITY else quality
    val savedBytes: Long get() = outputs.sumOf { (it.before - it.after).coerceAtLeast(0) }
}

/**
 * "Compress & share": files shared to the app from WhatsApp, the gallery or a file manager are compressed into
 * small copies (the originals are never changed) and passed on through Android's share sheet.
 * Photos become JPEG and videos H.264, so they open everywhere. The free plan's limit and internet rule apply.
 */
class ShareViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Context get() = getApplication<Application>()
    private val prefs = Prefs(app)
    private val _state = MutableStateFlow(ShareState(quality = prefs.quality, smart = prefs.smartQuality))
    val state: StateFlow<ShareState> = _state.asStateFlow()
    private var job: Job? = null
    private var estimateJob: Job? = null
    private var loaded = false

    /** The kept usage was read, so saving it back can't lower it. */
    @Volatile
    private var vaultOk = false

    private val outDir: File get() = File(ctx.cacheDir, "share/out")

    fun load(uris: List<Uri>) {
        if (loaded) return
        loaded = true
        viewModelScope.launch(Dispatchers.IO) {
            outDir.deleteRecursively()
            outDir.mkdirs()
            // Usage kept by Google Play services (in parallel, so the screen opens at once): a reinstall
            // can't reset the free limit here either
            viewModelScope.launch(Dispatchers.IO) {
                UsageVault.read(ctx)?.let { kept ->
                    vaultOk = true
                    if (kept.used > prefs.freeUsed) prefs.freeUsed = kept.used
                    if (kept.bonus > prefs.freeBonus) prefs.freeBonus = kept.bonus
                    _state.update { it.copy(left = leftFor(it.tier)) }
                }
            }
            val plan = Plan.resolve(ctx, prefs)
            val items = ArrayList<MediaFile>()
            val pass = ArrayList<Uri>()
            for (uri in uris.distinct().take(MAX_FILES)) {
                val f = runCatching { describe(uri) }.getOrNull()
                if (f != null) items += f else pass += uri
            }
            _state.update {
                it.copy(
                    loading = false,
                    items = items,
                    passThrough = pass,
                    tier = plan.tier,
                    left = leftFor(plan.tier),
                    error = if (items.isEmpty() && pass.isEmpty()) "Nothing to compress was shared." else null,
                )
            }
            scheduleEstimate()
        }
    }

    private fun leftFor(tier: Tier): Long? =
        if (tier == Tier.FREE) (FREE_LIMIT_BYTES + prefs.freeBonus - prefs.freeUsed).coerceAtLeast(0) else null

    /** Name, size and media info of a shared file; null = not something the app compresses. */
    private fun describe(uri: Uri): MediaFile? {
        val cr = ctx.contentResolver
        var name = "file"
        var size = -1L
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
        if (size <= 0) size = runCatching { cr.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1L
        if (size <= 0) return null
        val mime = cr.getType(uri) ?: when (name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic", "heif" -> "image/heic"
            "mp4", "m4v", "3gp", "mov", "mkv", "webm" -> "video/mp4"
            "pdf" -> "application/pdf"
            else -> ""
        }
        val kind = when {
            mime in PHOTO_TYPES -> Kind.IMAGE
            mime.startsWith("video/") -> Kind.VIDEO
            mime == "application/pdf" -> Kind.PDF
            else -> return null
        }
        var width = 0
        var height = 0
        var duration = 0L
        when (kind) {
            Kind.IMAGE -> {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                width = o.outWidth
                height = o.outHeight
            }
            Kind.VIDEO -> {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(ctx, uri)
                    duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    width = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                } catch (e: Exception) {
                    // Size alone is enough to try
                } finally {
                    runCatching { r.release() }
                }
            }
            Kind.PDF -> Unit
        }
        return MediaFile(
            uri = uri,
            id = uri.hashCode().toLong(),
            name = name,
            size = size,
            mime = mime,
            kind = kind,
            width = width,
            height = height,
            durationMs = duration,
        )
    }

    fun setQuality(level: Int) {
        if (_state.value.tier == Tier.FREE) return
        val q = Quality.of(level)
        if (q.isSmart) {
            setSmart(true)
            return
        }
        if (q == _state.value.quality && !_state.value.smart) return
        _state.update { it.copy(quality = q, smart = false) }
        scheduleEstimate()
    }

    fun setSmart(on: Boolean) {
        if (_state.value.tier == Tier.FREE || on == _state.value.smart) return
        _state.update { it.copy(smart = on) }
        scheduleEstimate()
    }

    fun setStripLocation(on: Boolean) = _state.update { it.copy(stripLocation = on) }

    private fun scheduleEstimate() {
        estimateJob?.cancel()
        val s = _state.value
        if (s.items.isEmpty() || s.running || s.done) return
        _state.update { it.copy(estimating = true) }
        estimateJob = viewModelScope.launch(Dispatchers.IO) {
            delay(300)
            val st = _state.value
            val e = runCatching { Estimator.estimate(ctx, st.items, st.effectiveQuality, false, Mode.KEEP_BOTH) }.getOrNull()
            if (!isActive) return@launch
            _state.update { it.copy(estimate = e ?: it.estimate, estimating = false) }
        }
    }

    // ---------- Internet (free plan: ads) ----------

    private val connectivity: ConnectivityManager? = ctx.getSystemService(ConnectivityManager::class.java)
    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = updateOnline()
        override fun onLost(network: Network) = updateOnline()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = updateOnline()
    }

    private fun updateOnline() {
        val cm = connectivity ?: return
        val on = runCatching {
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }.getOrDefault(true)
        _state.update { it.copy(online = on) }
    }

    init {
        runCatching { connectivity?.registerDefaultNetworkCallback(netCallback) }
        updateOnline()
    }

    override fun onCleared() {
        runCatching { connectivity?.unregisterNetworkCallback(netCallback) }
        super.onCleared()
    }

    fun dismissNetPrompt() = _state.update { it.copy(netPrompt = false) }

    fun continueAfterNetPrompt() {
        _state.update { it.copy(netPrompt = false) }
        start()
    }

    // ---------- Compress ----------

    /** [onlyWhatFits]: free plan with too little space left, compress just the files that fit. */
    fun start(onlyWhatFits: Boolean = false) {
        val s = _state.value
        if (s.running || s.items.isEmpty()) return
        if (s.tier == Tier.FREE && !s.online) {
            _state.update { it.copy(netPrompt = true) }
            return
        }
        var items = s.items
        val left = s.left
        if (left != null && items.sumOf { it.size } > left) {
            if (!onlyWhatFits) return
            var budget: Long = left
            val fit = ArrayList<MediaFile>()
            for (f in items) {
                if (f.size <= budget) {
                    fit += f
                    budget -= f.size
                }
            }
            items = fit
            if (items.isEmpty()) return
        }
        val quality = s.effectiveQuality
        val strip = s.stripLocation
        val tier = s.tier
        if (tier != Tier.FREE) {
            prefs.smartQuality = s.smart
            if (!s.smart) prefs.quality = s.quality
        }
        estimateJob?.cancel()
        _state.update { it.copy(running = true, index = 0, progress = -1f, outputs = emptyList(), error = null) }
        job = viewModelScope.launch(Dispatchers.IO) {
            val outs = ArrayList<SharedOut>()
            try {
                for ((i, item) in items.withIndex()) {
                    _state.update { it.copy(index = i, progress = -1f) }
                    val out = runCatching { compressOne(item, quality, strip, i) { p -> _state.update { it.copy(progress = p) } } }
                        .getOrElse { e ->
                            if (e is CancellationException) throw e
                            passOriginal(item, i, "Shared as it is")
                        }
                    if (out != null) {
                        outs += out
                        if (tier == Tier.FREE && out.after < out.before) {
                            prefs.freeUsed = prefs.freeUsed + item.size
                        }
                    }
                    _state.update { it.copy(outputs = outs.toList()) }
                }
                // Files that aren't compressed (e.g. GIFs) go along unchanged
                for ((j, uri) in s.passThrough.withIndex()) {
                    copyUri(uri, j)?.let { outs += it }
                }
            } finally {
                if (tier == Tier.FREE && vaultOk) UsageVault.save(ctx, prefs.freeUsed, prefs.freeBonus)
                _state.update {
                    it.copy(running = false, done = true, outputs = outs.toList(), left = leftFor(tier), progress = -1f)
                }
            }
        }
    }

    private suspend fun compressOne(item: MediaFile, quality: Quality, strip: Boolean, index: Int, onProgress: (Float) -> Unit): SharedOut? {
        val base = item.name.substringBeforeLast('.').ifBlank { "file" }.take(60)
        val (ext, mime) = when (item.kind) {
            Kind.IMAGE -> "jpg" to "image/jpeg"
            Kind.VIDEO -> "mp4" to "video/mp4"
            Kind.PDF -> "pdf" to "application/pdf"
        }
        val out = File(outDir, uniqueName("${base}_small", ext, index))
        try {
            when (item.kind) {
                Kind.IMAGE -> {
                    ImageCompressor.compress(ctx, item, item.uri, quality, out)
                    if (strip) stripPhotoLocation(out)
                }
                Kind.VIDEO -> VideoCompressor.compress(
                    ctx, item, item.uri, quality, out, onProgress,
                    preferAvc = true,
                    keepLocation = !strip,
                )
                Kind.PDF -> PdfCompressor.compress(ctx, item, quality, out, onProgress)
            }
        } catch (e: SkipException) {
            out.delete()
            return passOriginal(item, index, e.message ?: "Already small, shared as it is")
        }
        if (out.length() <= 0L || out.length() >= item.size * 0.95) {
            out.delete()
            return passOriginal(item, index, "Already small, shared as it is")
        }
        return SharedOut(out, mime, out.name, item.size, out.length())
    }

    /** The original goes along unchanged (copied, so the share works after this screen closes). */
    private fun passOriginal(item: MediaFile, index: Int, note: String): SharedOut? {
        val file = File(outDir, uniqueName(item.name.substringBeforeLast('.').ifBlank { "file" }.take(60), item.name.substringAfterLast('.', "bin"), index))
        return runCatching {
            ctx.contentResolver.openInputStream(item.uri)?.use { input -> FileOutputStream(file).use { input.copyTo(it) } }
                ?: return null
            SharedOut(file, item.mime.ifBlank { "*/*" }, file.name, item.size, item.size, note)
        }.getOrNull()
    }

    private fun copyUri(uri: Uri, index: Int): SharedOut? = runCatching {
        val cr = ctx.contentResolver
        var name = "file"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        val file = File(outDir, uniqueName(name.substringBeforeLast('.'), name.substringAfterLast('.', "bin"), 1000 + index))
        cr.openInputStream(uri)?.use { input -> FileOutputStream(file).use { input.copyTo(it) } } ?: return null
        SharedOut(file, cr.getType(uri) ?: "*/*", file.name, file.length(), file.length(), "Shared as it is")
    }.getOrNull()

    private fun uniqueName(base: String, ext: String, index: Int): String {
        val clean = base.replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "file" }
        var name = "$clean.$ext"
        if (File(outDir, name).exists()) name = "${clean}_${index + 1}.$ext"
        return name
    }

    /** Removes GPS info from a compressed photo that is going to other people. */
    private fun stripPhotoLocation(file: File) {
        runCatching {
            val exif = ExifInterface(file)
            for (tag in GPS_TAGS) exif.setAttribute(tag, null)
            exif.saveAttributes()
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** Android's share sheet with every ready file. */
    fun shareIntent(context: Context): Intent? {
        val outs = _state.value.outputs
        if (outs.isEmpty()) return null
        val uris = ArrayList(outs.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it.file) })
        val types = outs.map { it.mime }.distinct()
        val type = when {
            types.size == 1 -> types[0]
            types.all { it.startsWith("image/") } -> "image/*"
            types.all { it.startsWith("video/") } -> "video/*"
            else -> "*/*"
        }
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.type = type
        send.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "Share compressed files")
    }

    companion object {
        const val MAX_FILES = 50
        private val PHOTO_TYPES = setOf("image/jpeg", "image/jpg", "image/png", "image/webp", "image/heic", "image/heif")
        private val GPS_TAGS = listOf(
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_SPEED_REF,
            ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        )
    }
}
