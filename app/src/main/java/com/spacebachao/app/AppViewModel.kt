package com.spacebachao.app

import android.app.Activity
import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spacebachao.app.billing.Coupons
import com.spacebachao.app.billing.ProBilling
import com.spacebachao.app.billing.ProPlan
import com.spacebachao.app.data.UsageVault
import com.spacebachao.app.data.Stamps
import com.spacebachao.app.data.CouponGrant
import com.spacebachao.app.data.FREE_LIMIT_BYTES
import com.spacebachao.app.data.PRO_MONTH_LIMIT_BYTES
import com.spacebachao.app.data.BinEntry
import com.spacebachao.app.data.BinManager
import com.spacebachao.app.data.FileOps
import com.spacebachao.app.data.ItemStatus
import com.spacebachao.app.data.Kind
import com.spacebachao.app.data.MediaFile
import com.spacebachao.app.data.MediaScanner
import com.spacebachao.app.data.Mode
import com.spacebachao.app.data.Plan
import com.spacebachao.app.data.Prefs
import com.spacebachao.app.data.Quality
import com.spacebachao.app.data.ResultItem
import com.spacebachao.app.data.SkipException
import com.spacebachao.app.data.StorageBreakdown
import com.spacebachao.app.data.StorageInfo
import com.spacebachao.app.data.Tier
import com.spacebachao.app.data.MediaAccess
import com.spacebachao.app.engine.Estimate
import com.spacebachao.app.engine.Estimator
import com.spacebachao.app.engine.Potential
import com.spacebachao.app.engine.SavingsPotential
import com.spacebachao.app.engine.ImageCompressor
import com.spacebachao.app.engine.PdfCompressor
import com.spacebachao.app.engine.VideoCompressor
import com.spacebachao.app.security.Guard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class JobState(
    val running: Boolean = true,
    val total: Int = 0,
    val index: Int = 0,
    val currentName: String = "",
    val currentKind: Kind = Kind.IMAGE,
    /** 0..1, or -1 when unknown */
    val currentProgress: Float = -1f,
    val savedSoFar: Long = 0,
    val results: List<ResultItem> = emptyList(),
    val cancelled: Boolean = false,
    val mode: Mode = Mode.REPLACE,
    val binUsed: Boolean = false,
    val totals: Map<Kind, Int> = emptyMap(),
    /** Free plan: the internet was turned off, waiting before the next file. */
    val waitingForNet: Boolean = false,
    /** Stopped because the plan's limit ran out. */
    val limitReached: Boolean = false,
    /** The plan whose limit ran out. */
    val limitTier: Tier = Tier.FREE,
) {
    val doneCount: Int get() = results.size
    val leftCount: Int get() = (total - results.size).coerceAtLeast(0)
    fun doneOf(kind: Kind): Int = results.count { it.kind == kind }
}

/**
 * Plans screen. reason = null when the user opened it themselves.
 * freeItems = files that still fit in the current plan. highlight = plan column to preselect.
 */
data class Paywall(
    val reason: String?,
    val freeItems: List<MediaFile> = emptyList(),
    val highlight: Tier? = null,
)

data class UiState(
    val hasPermission: Boolean = false,
    val hasLocation: Boolean = false,
    val loading: Boolean = false,
    val images: List<MediaFile> = emptyList(),
    val videos: List<MediaFile> = emptyList(),
    val pdfs: List<MediaFile> = emptyList(),
    val selected: Set<String> = emptySet(),
    val tab: Kind = Kind.IMAGE,
    val mode: Mode = Mode.REPLACE,
    /** Pro's own level from the slider (used when [smart] is off). */
    val quality: Quality = Quality.BALANCED,
    /** Smart quality: each file gets the smallest size that still looks the same. Always on for Free. */
    val smart: Boolean = true,
    /** Files given their own quality (key → level) with the "Per file" button; the rest use [quality]. */
    val fileQuality: Map<String, Int> = emptyMap(),
    val binDays: Int = Tier.FREE.maxBinDays,
    val binEntries: List<BinEntry> = emptyList(),
    /** What fills the phone (storage ring). null until it has been read. */
    val storage: StorageBreakdown? = null,
    /** Expected size of the selected files after compression (null = nothing selected / not worked out yet). */
    val estimate: Estimate? = null,
    val estimating: Boolean = false,
    /** First launch: the quick guide is shown. */
    val showGuide: Boolean = false,
    /** Wi-Fi or mobile data is on. */
    val online: Boolean = true,
    /** "Please turn on the internet" is showing (free users, before compressing). */
    val netPrompt: Boolean = false,
    /** Free plan: a batch just finished, show the full-screen ad (natural break). */
    val adAfterJob: Boolean = false,
    /** This copy of the app was modified by someone else: paid plans are off. */
    val tampered: Boolean = false,
    val storageFree: Long = 0,
    val storageTotal: Long = 0,
    /** Space taken by all photos / all videos (for the "how full" bar). */
    val photosBytes: Long = 0,
    val videosBytes: Long = 0,
    /** Files compressed earlier, per type (shown as "done"). */
    val doneCount: Map<Kind, Int> = emptyMap(),
    val totalSaved: Long = 0,
    /** Plan in use right now (paid, coupon, or the developer preview). */
    val tier: Tier = Tier.FREE,
    /** Plan paid for through Google Play. */
    val paidTier: Tier = Tier.FREE,
    /** Best active coupon, if any. */
    val coupon: CouponGrant? = null,
    /** Test build: the developer can preview every plan. */
    val devBuild: Boolean = false,
    val plans: List<ProPlan> = emptyList(),
    /** Original size of files compressed on the free plan so far. */
    val freeUsed: Long = 0,
    /** Extra free-plan space earned by watching rewarded ads. */
    val freeBonus: Long = 0,
    /** Rewarded ads already watched today (a few are allowed per day). */
    val rewardsToday: Int = 0,
    /** The welcome slides were seen once. */
    val welcomeSeen: Boolean = false,
    /** Rough space the remaining photos and videos could give back (Home's "You can free up" card). */
    val potential: SavingsPotential = SavingsPotential.NONE,
    /** Original size of files compressed on Pro this month. */
    val monthUsed: Long = 0,
    val paywall: Paywall? = null,
    val job: JobState? = null,
    val writeRequest: List<Uri>? = null,
    /** Originals to delete after they were replaced by HEIC files (one system popup). */
    val deleteRequest: List<Uri>? = null,
    /** Android 12+: "Media management" is on, so replacing files needs no popup. */
    val mediaAccess: Boolean = false,
    val mediaAccessSupported: Boolean = false,
    /** Show the "Replace without popups" screen before the first batch. */
    val askMediaAccess: Boolean = false,
    /** Save photos as HEIC (same quality, smaller). */
    val heic: Boolean = true,
    val heicSupported: Boolean = true,
    val message: String? = null,
) {
    val selectedFiles: List<MediaFile>
        get() = (images + videos + pdfs).filter { it.key in selected }
    val selectedSize: Long
        get() = selectedFiles.sumOf { it.size }
    val binSize: Long
        get() = binEntries.sumOf { it.originalSize }

    val isPro: Boolean
        get() = tier != Tier.FREE

    /** Free always uses Smart; Pro uses Smart or its own level. */
    val effectiveQuality: Quality
        get() = if (!isPro || smart) FREE_QUALITY else quality

    /** The level a file will be compressed at: its own one (Pro), or the main setting. */
    fun qualityFor(file: MediaFile): Quality =
        if (!isPro) FREE_QUALITY else fileQuality[file.key]?.let { Quality.of(it) } ?: effectiveQuality
    val effectiveBinDays: Int
        get() = if (binDays > tier.maxBinDays) tier.maxBinDays else binDays

    /** Used against the current plan's limit (Free: in total, Pro: this month). */
    val quotaUsed: Long
        get() = when (tier) {
            Tier.FREE -> freeUsed
            Tier.PRO -> monthUsed
            Tier.PRO_PLUS -> 0L
        }

    /** Free plan's space: the base limit plus what was earned with rewarded ads. */
    val freeLimit: Long
        get() = FREE_LIMIT_BYTES + freeBonus

    /** Limit of a plan (null = unlimited). */
    fun limitFor(t: Tier): Long? = if (t == Tier.FREE) freeLimit else t.limitBytes

    /** null = unlimited. */
    val quotaLeft: Long?
        get() = limitFor(tier)?.let { (it - quotaUsed).coerceAtLeast(0) }

    /** A rewarded ad can still give more free space today. */
    val canEarnBonus: Boolean
        get() = tier == Tier.FREE && rewardsToday < AppViewModel.MAX_REWARDS_PER_DAY

    /** Product for a plan, from Google Play (null when Play hasn't loaded it). */
    fun planFor(tier: Tier): ProPlan? = plans.firstOrNull { it.tier == tier }

    fun listFor(kind: Kind): List<MediaFile> = when (kind) {
        Kind.IMAGE -> images
        Kind.VIDEO -> videos
        Kind.PDF -> pdfs
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private sealed interface PendingAction {
        data class Compress(val items: List<MediaFile>) : PendingAction
        data class Restore(val entry: BinEntry) : PendingAction
    }

    private val ctx: Context get() = getApplication<Application>()
    private val prefs = Prefs(app)
    private val bin = BinManager(app)

    private val _state = MutableStateFlow(
        UiState(
            mode = prefs.mode,
            quality = prefs.quality,
            smart = prefs.smartQuality,
            binDays = prefs.binDays,
            paidTier = prefs.paidTier,
            devBuild = BuildConfig.DEV_PRO,
            totalSaved = prefs.totalSaved,
            freeUsed = prefs.freeUsed,
            monthUsed = prefs.monthUsed,
            heic = prefs.heic,
            heicSupported = ImageCompressor.heicSupported,
            showGuide = !prefs.guideSeen,
            freeBonus = prefs.freeBonus,
            rewardsToday = prefs.rewardsToday,
            welcomeSeen = prefs.welcomeSeen,
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null
    private var estimateJob: Job? = null
    private var pendingAction: PendingAction? = null

    // Free limit after uninstall + reinstall (declared before init, which already starts a refresh)
    @Volatile
    private var stampsChecked = false

    @Volatile
    private var vaultSynced = false
    private val vaultReading = java.util.concurrent.atomic.AtomicBoolean(false)
    private val fileLookRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    /** A photo that now exists as a new HEIC file; its original is deleted after the user confirms. */
    private data class PendingReplace(
        val originalUri: Uri,
        val newUri: Uri,
        val key: String,
        val newKey: String,
        val binId: String?,
        val gained: Long,
        val originalSize: Long,
        /** Plan whose limit this file was counted against. */
        val countedTier: Tier,
    )

    private val pendingReplaces = mutableListOf<PendingReplace>()

    private val billing = ProBilling(app) { newOwned, plans ->
        val before = _state.value.paidTier
        if (newOwned != null) prefs.paidTier = newOwned.tier
        _state.update {
            it.copy(
                paidTier = newOwned?.tier ?: it.paidTier,
                plans = plans ?: it.plans,
            )
        }
        updateTier()
        val now = newOwned?.tier
        if (now != null && now > before && _state.value.paywall != null) {
            _state.update { it.copy(paywall = null, message = "Welcome to ${now.label}! Thank you for supporting.") }
        }
    }

    /** Works out the plan in use: paid plan or coupon, whichever is higher. */
    private fun updateTier() {
        _state.update { s ->
            val plan = Plan.resolve(ctx, prefs, s.paidTier)
            s.copy(
                tier = plan.tier,
                coupon = plan.coupon,
                tampered = !plan.trusted,
                freeUsed = prefs.freeUsed,
                monthUsed = prefs.monthUsed,
                freeBonus = prefs.freeBonus,
                rewardsToday = prefs.rewardsToday,
            )
        }
        // The plan decides the quality used, so the size estimate and "You can free up" may change
        if (_state.value.selected.isNotEmpty()) scheduleEstimate()
        if (_state.value.images.isNotEmpty() || _state.value.videos.isNotEmpty()) recomputePotential()
    }

    init {
        updateTier()
        viewModelScope.launch(Dispatchers.IO) {
            ctx.cacheDir.listFiles()?.forEach { if (it.name.startsWith("work_")) it.delete() }
            bin.purgeExpired(_state.value.effectiveBinDays.takeIf { it > 0 } ?: Tier.FREE.maxBinDays)
            refreshBinAndStorage()
        }
        billing.connect()
        checkPermissionAndLoad()
    }

    // ---------- Permission + loading ----------

    fun onResume() {
        refreshMediaAccess()
        if (waitingForMediaAccess) {
            // Back from Android's "Media management" page: carry on with the batch that was waiting
            waitingForMediaAccess = false
            continueAfterMediaAccess()
        }
        updateTier()
        billing.connect()
        syncVault()
        if (_state.value.job?.running == true) return
        checkPermissionAndLoad()
        viewModelScope.launch(Dispatchers.IO) { refreshBinAndStorage() }
    }

    fun onPermissionsResult() = checkPermissionAndLoad()

    private fun checkPermissionAndLoad() {
        val had = _state.value.hasPermission
        val has = Perms.hasMediaAccess(ctx)
        _state.update { it.copy(hasPermission = has, hasLocation = Perms.hasLocation(ctx)) }
        if (has && !had) refresh()
    }

    fun refresh() {
        if (_state.value.loading || !_state.value.hasPermission) return
        _state.update { it.copy(loading = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val freshInstall = prefs.processed().isEmpty()
            var indexFound = 0
            if (!stampsChecked) {
                stampsChecked = true
                val found = runCatching { Stamps.fromIndex(ctx) }.getOrDefault(emptyList())
                indexFound = found.size
                applyStamps(found)
            }
            val processed = prefs.processed()
            val saved = prefs.saved()
            val allImages = runCatching { MediaScanner.scan(ctx, Kind.IMAGE) }.getOrDefault(emptyList())
            val allVideos = runCatching { MediaScanner.scan(ctx, Kind.VIDEO) }.getOrDefault(emptyList())
            val images = allImages.filter { it.key !in processed }
            val videos = allVideos.filter { it.key !in processed }
            val photosBytes = runCatching { MediaScanner.totalBytes(ctx, Kind.IMAGE) }.getOrDefault(0L)
            val videosBytes = runCatching { MediaScanner.totalBytes(ctx, Kind.VIDEO) }.getOrDefault(0L)
            val done = mapOf(
                Kind.IMAGE to allImages.count { it.key in saved },
                Kind.VIDEO to allVideos.count { it.key in saved },
                Kind.PDF to saved.count { it.startsWith("content://") },
            )
            val potential = _state.value.let { s -> SavingsPotential.of(images + videos, s.effectiveQuality, s.heic && s.heicSupported) }
            _state.update { s ->
                val valid = (images + videos + s.pdfs).map { it.key }.toHashSet()
                s.copy(
                    loading = false,
                    images = images,
                    videos = videos,
                    potential = potential,
                    doneCount = done,
                    photosBytes = photosBytes,
                    videosBytes = videosBytes,
                    selected = s.selected.filter { it in valid }.toSet(),
                    storage = rawStorage?.let { r -> StorageInfo.compose(r, photosBytes, videosBytes) } ?: s.storage,
                )
            }
            refreshBinAndStorage()
            scheduleEstimate()
            if (freshInstall && indexFound == 0 && !prefs.stampScanDone) lookInsideFiles()
        }
    }

    // ---------- Free limit after uninstall + reinstall ----------

    /** Usage kept by Google Play services: take the higher of it and this install's own count. */
    private fun syncVault() {
        if (vaultSynced || !vaultReading.compareAndSet(false, true)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val kept = UsageVault.read(ctx) ?: return@launch // Play services not reachable, try again later
                vaultSynced = true
                val used = maxOf(kept.used, prefs.freeUsed)
                val bonus = maxOf(kept.bonus, prefs.freeBonus)
                if (used != prefs.freeUsed) prefs.freeUsed = used
                if (bonus != prefs.freeBonus) prefs.freeBonus = bonus
                _state.update { it.copy(freeUsed = used, freeBonus = bonus) }
                if (kept.used != used || kept.bonus != bonus) UsageVault.save(ctx, used, bonus)
            } finally {
                vaultReading.set(false)
            }
        }
    }

    private fun saveVault() {
        if (vaultSynced) UsageVault.save(ctx, prefs.freeUsed, prefs.freeBonus)
    }

    /** Compressed files found on the phone: never offered again, and free usage can't be lower than them. */
    private fun applyStamps(found: List<Stamps.Found>) {
        if (found.isEmpty()) return
        prefs.markProcessed(found.map { it.key })
        val counted = found.filter { it.counted }.sumOf { it.originalBytes }
        if (counted > prefs.freeUsed) {
            prefs.freeUsed = counted
            saveVault()
            _state.update { it.copy(freeUsed = counted) }
        }
    }

    /** Fresh install on a phone whose media index doesn't read the tag: look inside the files once. */
    private fun lookInsideFiles() {
        if (!fileLookRunning.compareAndSet(false, true)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val found = runCatching { Stamps.fromFiles(ctx, System.currentTimeMillis() + 120_000L) }.getOrNull()
                    ?: return@launch
                prefs.stampScanDone = true
                if (found.isNotEmpty()) {
                    applyStamps(found)
                    refresh()
                }
            } finally {
                fileLookRunning.set(false)
            }
        }
    }

    /** Last phone-wide storage numbers; photos and videos are added from the state when they change. */
    @Volatile
    private var rawStorage: StorageInfo.Raw? = null

    private fun refreshBinAndStorage() {
        val raw = runCatching { StorageInfo.readRaw(ctx) }.getOrNull()
        if (raw != null) rawStorage = raw
        val stat = StatFs(Environment.getDataDirectory().path)
        val entries = bin.list()
        _state.update {
            // Photo/video totals are read from the state at this moment, so a slower, older read can't
            // overwrite them with zeros
            val storage = rawStorage?.let { r -> StorageInfo.compose(r, it.photosBytes, it.videosBytes) }
            it.copy(
                binEntries = entries,
                storage = storage ?: it.storage,
                storageFree = storage?.free ?: stat.availableBytes,
                storageTotal = storage?.total ?: stat.totalBytes,
            )
        }
    }

    /** Re-reads the storage ring (e.g. after Usage access was turned on). */
    fun refreshStorage() {
        viewModelScope.launch(Dispatchers.IO) { refreshBinAndStorage() }
    }

    // ---------- Size estimate ----------

    /** Works out the size after compression for the current selection and quality (waits for the user to settle). */
    private fun scheduleEstimate() {
        estimateJob?.cancel()
        // Own levels only matter for files that are still selected
        _state.update { st ->
            if (st.fileQuality.keys.all { it in st.selected }) st
            else st.copy(fileQuality = st.fileQuality.filterKeys { it in st.selected })
        }
        val s = _state.value
        if (s.selected.isEmpty() || s.job != null) {
            _state.update { it.copy(estimate = null, estimating = false) }
            return
        }
        _state.update { it.copy(estimating = true) }
        estimateJob = viewModelScope.launch(Dispatchers.IO) {
            delay(350)
            val st = _state.value
            val files = st.selectedFiles.take(MAX_BATCH)
            val result = runCatching {
                // Files are estimated in groups that share a quality level
                var before = 0L
                var after = 0L
                for ((q, group) in files.groupBy { st.qualityFor(it) }) {
                    val e = Estimator.estimate(ctx, group, q, st.heic && st.heicSupported, st.mode)
                    before += e.before
                    after += e.after
                }
                Estimate(before, after)
            }.getOrNull()
            if (!isActive) return@launch
            _state.update { it.copy(estimate = result ?: it.estimate, estimating = false) }
        }
    }

    // ---------- Quick guide ----------

    fun openGuide() = _state.update { it.copy(showGuide = true) }

    fun closeGuide() {
        prefs.guideSeen = true
        _state.update { it.copy(showGuide = false) }
    }

    // ---------- Selection + settings ----------

    fun setTab(kind: Kind) = _state.update { it.copy(tab = kind) }

    fun toggle(file: MediaFile) {
        _state.update { s ->
            s.copy(selected = if (file.key in s.selected) s.selected - file.key else s.selected + file.key)
        }
        scheduleEstimate()
    }

    /** Drag-to-select sets the whole selection at once. */
    fun setSelected(keys: Set<String>) {
        _state.update { it.copy(selected = keys) }
        scheduleEstimate()
    }

    /** Smart picks: select a ready-made group (biggest first, up to the batch limit) and show its tab. */
    fun selectPick(title: String, files: List<MediaFile>, tab: Kind) {
        val keys = files.sortedByDescending { it.size }.take(MAX_BATCH).map { it.key }.toSet()
        _state.update {
            it.copy(tab = tab, selected = keys, message = "$title: ${keys.size} files selected")
        }
        scheduleEstimate()
    }

    fun selectAllInTab() {
        _state.update { s -> s.copy(selected = s.selected + s.listFor(s.tab).map { it.key }) }
        scheduleEstimate()
    }

    fun clearTab() {
        _state.update { s ->
            val keys = s.listFor(s.tab).map { it.key }.toSet()
            s.copy(selected = s.selected - keys)
        }
        scheduleEstimate()
    }

    fun setMode(mode: Mode) {
        prefs.mode = mode
        _state.update { it.copy(mode = mode) }
        scheduleEstimate()
    }

    /** Main quality slider: used by every selected file that has no level of its own. */
    fun setQuality(level: Int) {
        if (!_state.value.isPro) {
            openQualityPro()
            return
        }
        val q = Quality.of(level)
        if (q.isSmart) {
            setSmart(true)
            return
        }
        if (q == _state.value.quality && !_state.value.smart) return
        prefs.quality = q
        prefs.smartQuality = false
        _state.update { it.copy(quality = q, smart = false) }
        scheduleEstimate()
        recomputePotential()
    }

    /** Pro: Smart quality on, or the slider's own level. */
    fun setSmart(on: Boolean) {
        if (!_state.value.isPro) {
            openQualityPro()
            return
        }
        if (on == _state.value.smart) return
        prefs.smartQuality = on
        _state.update { it.copy(smart = on) }
        scheduleEstimate()
        recomputePotential()
    }

    /** The "You can free up" number follows the quality and HEIC settings. */
    private var potentialJob: Job? = null

    private fun recomputePotential() {
        potentialJob?.cancel()
        potentialJob = viewModelScope.launch(Dispatchers.Default) {
            delay(200)
            val s = _state.value
            val potential = SavingsPotential.of(s.images + s.videos, s.effectiveQuality, s.heic && s.heicSupported)
            _state.update { it.copy(potential = potential) }
        }
    }

    /** Home's "Select the biggest wins": the photos and videos that give back the most space. */
    fun selectBiggestWins() {
        val s = _state.value
        val heic = s.heic && s.heicSupported
        val ranked = (s.images + s.videos)
            .map { it to Potential.saving(it, s.effectiveQuality, heic) }
            .filter { it.second > 0L }
            .sortedByDescending { it.second }
            .take(BIGGEST_WINS)
        if (ranked.isEmpty()) {
            toast("Nothing big is left to compress")
            return
        }
        val videoBytes = ranked.filter { it.first.kind == Kind.VIDEO }.sumOf { it.second }
        val photoBytes = ranked.filter { it.first.kind == Kind.IMAGE }.sumOf { it.second }
        val keys = ranked.map { it.first.key }.toSet()
        _state.update {
            it.copy(
                selected = keys,
                tab = if (videoBytes > photoBytes) Kind.VIDEO else Kind.IMAGE,
                message = "${keys.size} files that free the most space are selected",
            )
        }
        scheduleEstimate()
    }

    /** "Per file": give one file its own level, or null to make it follow the main slider again. */
    fun setFileQuality(key: String, level: Int?) {
        if (!_state.value.isPro) {
            openQualityPro()
            return
        }
        _state.update { s ->
            val map = if (level == null) s.fileQuality - key else s.fileQuality + (key to Quality.of(level).level)
            s.copy(fileQuality = map)
        }
        scheduleEstimate()
    }

    /** "Apply to all": every selected file uses this level (0 = Smart). */
    fun applyQualityToAll(level: Int) {
        if (!_state.value.isPro) {
            openQualityPro()
            return
        }
        val q = Quality.of(level)
        if (q.isSmart) {
            prefs.smartQuality = true
            _state.update { it.copy(smart = true, fileQuality = emptyMap()) }
        } else {
            prefs.quality = q
            prefs.smartQuality = false
            _state.update { it.copy(quality = q, smart = false, fileQuality = emptyMap()) }
        }
        scheduleEstimate()
        recomputePotential()
    }

    fun setBinDays(days: Int) {
        prefs.binDays = days.coerceIn(0, MAX_BIN_DAYS_ALL)
        _state.update { it.copy(binDays = prefs.binDays) }
    }

    fun setHeic(on: Boolean) {
        prefs.heic = on
        _state.update { it.copy(heic = on) }
        scheduleEstimate()
        recomputePotential()
    }

    // ---------- Welcome, rewards, rating ----------

    fun markWelcomeSeen() {
        if (prefs.welcomeSeen) return
        prefs.welcomeSeen = true
        _state.update { it.copy(welcomeSeen = true) }
    }

    /** A rewarded ad was watched to the end: more free space (a few times a day). */
    fun onRewardEarned() {
        if (!_state.value.canEarnBonus) return
        prefs.addReward(REWARD_BYTES)
        saveVault()
        _state.update {
            it.copy(
                freeBonus = prefs.freeBonus,
                rewardsToday = prefs.rewardsToday,
                message = "+${REWARD_BYTES.wholeGb()} added to your free space",
            )
        }
    }

    fun onRewardUnavailable() = toast("No ad is available right now. Please try again in a minute.")

    /**
     * Ask for a Play rating? Only after the app has clearly helped (a few good batches, a real saving),
     * and at most once every 90 days. Records the ask.
     */
    fun shouldAskForRating(savedNow: Long): Boolean {
        if (savedNow < 50_000_000L || prefs.goodBatches < 2) return false
        val now = System.currentTimeMillis()
        if (now - prefs.reviewAskedAt < 90L * 24 * 60 * 60 * 1000) return false
        prefs.reviewAskedAt = now
        return true
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun toast(msg: String) = _state.update { it.copy(message = msg) }

    // ---------- Pro ----------

    fun openPro(reason: String? = null, highlight: Tier? = null) =
        _state.update { it.copy(paywall = Paywall(reason = reason, highlight = highlight)) }

    fun dismissPaywall() = _state.update { it.copy(paywall = null) }

    /** Free uses Smart quality; choosing the level yourself is part of Pro. */
    fun openQualityPro() = openPro(
        "Free uses Smart quality: every file gets the smallest size that still looks the same. " +
            "With Pro you can also choose the quality yourself, even per file, for example to make a file as small as possible.",
        Tier.PRO,
    )

    fun subscribe(activity: Activity, plan: ProPlan?) {
        if (plan == null || !billing.buy(activity, plan)) {
            billing.connect()
            toast("Buying works when the app is installed from Google Play.")
        }
    }

    fun restorePurchase() {
        billing.connect()
        billing.refresh()
        updateTier()
        toast("Checking your purchases…")
    }

    /** Developer build only: see the app as a Free or Pro user. */
    fun setPreviewTier(tier: Tier) {
        if (!BuildConfig.DEV_PRO) return
        prefs.previewTier = tier
        updateTier()
    }

    /** onDone(null) = applied, otherwise the error to show. */
    fun redeemCoupon(input: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            if (!Guard.trusted(ctx)) {
                onDone("Coupons work only in the original app from Google Play.")
                return@launch
            }
            val match = withContext(Dispatchers.Default) { Coupons.find(input) }
            if (match == null) {
                onDone("This code isn't valid. Check it and try again.")
                return@launch
            }
            val nowMs = System.currentTimeMillis()
            if (match.endsAtMs in 1..nowMs) {
                onDone("This code has expired.")
                return@launch
            }
            val existing = prefs.coupons().firstOrNull { it.hash == match.hash }
            val grant = existing ?: CouponGrant(
                hash = match.hash,
                tier = match.tier,
                until = when {
                    match.endsAtMs > 0 && match.days <= 0 -> match.endsAtMs
                    match.days <= 0 -> Long.MAX_VALUE
                    else -> nowMs + match.days * 24L * 60 * 60 * 1000
                },
            ).also { prefs.addCoupon(it) }
            // The code's current end date counts (an update can move it)
            val until = Coupons.clampUntil(grant.hash, grant.until)
            if (until <= nowMs) {
                onDone("This code has already been used up on this phone.")
                return@launch
            }
            if (BuildConfig.DEV_PRO) prefs.previewTier = grant.tier
            updateTier()
            onDone(null)
            val end = if (until == Long.MAX_VALUE) "with no end date" else "until ${dateText(until)}"
            _state.update { it.copy(paywall = null, message = "Coupon applied: ${grant.tier.label} $end") }
        }
    }

    /** From the paywall: compress only the files that still fit in the plan's limit. */
    fun continueFree() {
        val s = _state.value
        val items = s.paywall?.freeItems.orEmpty()
        _state.update { it.copy(paywall = null) }
        if (items.isEmpty()) return
        // The free plan needs the internet while compressing (ads)
        if (s.tier == Tier.FREE && !s.online) {
            netPendingItems = items
            _state.update { it.copy(netPrompt = true) }
            return
        }
        launchCompress(items)
    }

    /** Files waiting for the internet dialog (from "Compress the files that fit"). */
    private var netPendingItems: List<MediaFile>? = null

    // ---------- PDF ----------

    fun addPdfs(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val processed = prefs.processed()
            var already = 0
            val added = ArrayList<MediaFile>()
            for (uri in uris) {
                if (uri.toString() in processed) {
                    already++
                    continue
                }
                takePersistable(uri)
                MediaScanner.describePdf(ctx, uri)?.let { added += it }
            }
            _state.update { s ->
                val existing = s.pdfs.map { it.key }.toHashSet()
                val fresh = added.filter { it.key !in existing }
                s.copy(pdfs = s.pdfs + fresh, selected = s.selected + fresh.map { it.key }, tab = Kind.PDF)
            }
            scheduleEstimate()
            if (already > 0) toast("$already PDF(s) were already compressed")
        }
    }

    private fun takePersistable(uri: Uri) {
        val rw = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, rw)
        } catch (e: Exception) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    fun removePdf(file: MediaFile) {
        _state.update { s -> s.copy(pdfs = s.pdfs.filter { it.key != file.key }, selected = s.selected - file.key) }
        scheduleEstimate()
    }

    // ---------- Compress ----------

    fun startCompress(skipNetCheck: Boolean = false) {
        val s = _state.value
        if (s.job != null) return
        var items = s.selectedFiles
        if (items.isEmpty()) return
        if (items.size > MAX_BATCH) {
            items = items.take(MAX_BATCH)
            toast("Up to $MAX_BATCH files at a time. The rest next time.")
        }

        val left = s.quotaLeft
        val total = items.sumOf { it.size }
        if (left != null && total > left) {
            // Keep the files that still fit in the plan's limit
            var budget = left
            val fit = ArrayList<MediaFile>()
            for (f in items) {
                if (f.size <= budget) {
                    fit += f
                    budget -= f.size
                }
            }
            val reason = when {
                s.tier == Tier.FREE && left == 0L ->
                    "You've used your free ${s.freeLimit.readableSize()}. Pro has no limit."
                s.tier == Tier.FREE ->
                    "The free plan compresses up to ${s.freeLimit.readableSize()}. You have " +
                        "${left.readableSize()} left and selected ${total.readableSize()}."
                else ->
                    "You have ${left.readableSize()} left and selected ${total.readableSize()}. Pro has no limit."
            }
            _state.update { it.copy(paywall = Paywall(reason, fit, highlight = Tier.PRO)) }
            return
        }
        // Free plan: it is paid for by ads, so the internet must be on while compressing
        if (!skipNetCheck && s.tier == Tier.FREE && !s.online) {
            _state.update { it.copy(netPrompt = true) }
            return
        }
        launchCompress(items)
    }

    /** The internet dialog saw a connection: start (checks again, in case it dropped). */
    fun continueAfterNetPrompt() {
        _state.update { it.copy(netPrompt = false) }
        val pending = netPendingItems
        netPendingItems = null
        if (pending != null && _state.value.online) launchCompress(pending) else startCompress()
    }

    fun dismissNetPrompt() {
        netPendingItems = null
        _state.update { it.copy(netPrompt = false) }
    }

    fun netPromptGetPro() {
        netPendingItems = null
        _state.update { it.copy(netPrompt = false) }
        openPro("Pro has no ads and works without internet.", highlight = Tier.PRO)
    }

    /** The full-screen ad after a batch was shown (or there was none to show). */
    fun adShown() = _state.update { it.copy(adAfterJob = false) }

    /** HEIC copies: the ad waits until Android's "delete originals?" popup is answered. */
    @Volatile
    private var adAfterDeletePopup = false

    // ---------- Internet on/off (free plan: needed for ads) ----------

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

    // ---------- Replacing files without Android's popups ----------

    private var waitingForMediaAccess = false

    private fun refreshMediaAccess() =
        _state.update { it.copy(mediaAccess = MediaAccess.granted(ctx), mediaAccessSupported = MediaAccess.supported) }

    /** "Turn on" on the Replace-without-popups screen: Android's Settings page with the switch. */
    fun openMediaAccess() {
        _state.update { it.copy(askMediaAccess = false) }
        if (MediaAccess.open(ctx)) {
            waitingForMediaAccess = pendingAction != null
        } else {
            continueAfterMediaAccess()
        }
    }

    /** From Settings: open the page any time. */
    fun openMediaAccessSettings() {
        if (!MediaAccess.open(ctx)) toast("This phone doesn't have that setting")
    }

    /** "Not now": the batch goes ahead, with Android's popup this time. */
    fun skipMediaAccess() {
        _state.update { it.copy(askMediaAccess = false) }
        continueAfterMediaAccess()
    }

    private fun continueAfterMediaAccess() {
        val action = pendingAction as? PendingAction.Compress ?: return
        pendingAction = null
        launchCompress(action.items, askedAccess = true)
    }

    private fun launchCompress(items: List<MediaFile>, askedAccess: Boolean = false) {
        val s = _state.value
        // Every photo and video that will be replaced (also those that become HEIC: their originals are removed
        // at the end with this same permission, so there's no second popup)
        val mediaUris = items.filter { it.kind != Kind.PDF }.map { it.uri }
        val needsAccess = s.mode == Mode.REPLACE && Build.VERSION.SDK_INT >= 30 && mediaUris.isNotEmpty()
        // Before the first batches, offer "Media management" once or twice, so Android stops asking every time
        if (needsAccess && !askedAccess && MediaAccess.supported && !MediaAccess.granted(ctx) && prefs.mediaAccessAsked < 2) {
            prefs.mediaAccessAsked = prefs.mediaAccessAsked + 1
            pendingAction = PendingAction.Compress(items)
            _state.update { it.copy(askMediaAccess = true) }
            return
        }
        if (needsAccess) {
            // Android shows one system popup: "Allow Storage Compressor to modify these files?"
            pendingAction = PendingAction.Compress(items)
            _state.update { it.copy(writeRequest = mediaUris) }
        } else {
            runCompress(items)
        }
    }

    /** The popup is on screen; don't show it again (e.g. on rotation). */
    fun onWriteRequestLaunched() = _state.update { it.copy(writeRequest = null) }

    fun onWriteRequestResult(granted: Boolean) {
        _state.update { it.copy(writeRequest = null) }
        val action = pendingAction
        pendingAction = null
        if (action == null) return
        if (!granted) {
            toast("Permission not given. Nothing was changed.")
            return
        }
        when (action) {
            is PendingAction.Compress -> runCompress(action.items)
            is PendingAction.Restore -> doRestore(action.entry)
        }
    }

    fun onDeleteRequestLaunched() = _state.update { it.copy(deleteRequest = null) }

    /** User answered "Allow Storage Compressor to delete these originals?" */
    fun onDeleteRequestResult(granted: Boolean, quiet: Boolean = false) {
        val ad = adAfterDeletePopup
        adAfterDeletePopup = false
        _state.update { it.copy(deleteRequest = null, adAfterJob = it.adAfterJob || ad) }
        val list = synchronized(pendingReplaces) { pendingReplaces.toList().also { pendingReplaces.clear() } }
        if (list.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            // Any original that is still there keeps its place (the new copy is removed again)
            val undo = list.filter { FileOps.exists(ctx.contentResolver, it.originalUri) }
            undo.forEach { undoReplace(it) }
            if (undo.isNotEmpty()) {
                val undoneKeys = undo.map { it.key }.toSet()
                val lost = undo.sumOf { it.gained }
                _state.update { st ->
                    st.copy(
                        job = st.job?.let { j ->
                            j.copy(
                                savedSoFar = (j.savedSoFar - lost).coerceAtLeast(0),
                                results = j.results.map { r ->
                                    if (r.key in undoneKeys) {
                                        r.copy(status = ItemStatus.SKIPPED, after = r.before, note = "Original kept (delete not allowed)")
                                    } else {
                                        r
                                    }
                                },
                            )
                        },
                        totalSaved = prefs.totalSaved,
                        freeUsed = prefs.freeUsed,
                        monthUsed = prefs.monthUsed,
                    )
                }
            }
            if (undo.isNotEmpty()) toast("Originals kept for ${undo.size} photos. Nothing changed for them.")
            else if (!quiet) toast("Done. ${list.size} photos are now HEIC.")
            refreshBinAndStorage()
            refresh()
        }
    }

    /** Puts things back as they were before a HEIC replace (removes the new file and its Bin copy). */
    private fun undoReplace(pr: PendingReplace) {
        runCatching { ctx.contentResolver.delete(pr.newUri, null, null) }
        pr.binId?.let { bin.delete(it) }
        prefs.unmark(pr.key)
        prefs.unmark(pr.newKey)
        prefs.totalSaved = (prefs.totalSaved - pr.gained).coerceAtLeast(0)
        prefs.addUsed(pr.countedTier, -pr.originalSize)
        saveVault()
    }

    private fun runCompress(items: List<MediaFile>) {
        val s = _state.value
        val mode = s.mode
        val useBin = mode == Mode.REPLACE && s.effectiveBinDays > 0
        val hasLocation = s.hasLocation
        // Second, separate check: a modified copy only gets the free plan's limit
        val tier = if (Guard.trusted(ctx)) s.tier else Tier.FREE
        // Free uses Balanced for every file; Pro uses the slider and Per file levels
        val quality = if (tier == Tier.FREE) FREE_QUALITY else s.effectiveQuality
        val ownLevels = if (tier == Tier.FREE) emptyMap() else s.fileQuality
        val limit = if (tier == Tier.FREE) FREE_LIMIT_BYTES + prefs.freeBonus else tier.limitBytes
        val useHeic = s.heic && s.heicSupported
        val totals = items.groupingBy { it.kind }.eachCount()

        estimateJob?.cancel()
        _state.update {
            it.copy(
                job = JobState(total = items.size, mode = mode, binUsed = useBin, totals = totals),
                estimate = null,
                estimating = false,
            )
        }

        val batchKeys = items.map { it.key }.toSet()
        job = viewModelScope.launch(Dispatchers.IO) {
            val results = ArrayList<ResultItem>()
            var saved = 0L
            var limitHit = false
            try {
                for ((i, item) in items.withIndex()) {
                    ensureActive()
                    // Free plan: internet turned off mid-batch. Pause before the next file, go on when it's back.
                    if (tier == Tier.FREE && !_state.value.online) {
                        _state.update { st -> st.copy(job = st.job?.copy(waitingForNet = true)) }
                        _state.first { it.online }
                        _state.update { st -> st.copy(job = st.job?.copy(waitingForNet = false)) }
                    }
                    if (limit != null && prefs.usedFor(tier) + item.size > limit) {
                        limitHit = true
                        break
                    }
                    _state.update { st ->
                        st.copy(
                            job = st.job?.copy(
                                index = i,
                                currentName = item.name,
                                currentKind = item.kind,
                                currentProgress = -1f,
                            )
                        )
                    }
                    val r = try {
                        val itemQuality = ownLevels[item.key]?.let { Quality.of(it) } ?: quality
                        processOne(item, mode, itemQuality, useBin, hasLocation, useHeic, tier) { p ->
                            _state.update { st -> st.copy(job = st.job?.copy(currentProgress = p.coerceIn(0f, 1f))) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: SkipException) {
                        ResultItem(item.name, item.kind, item.size, item.size, ItemStatus.SKIPPED, e.message ?: "")
                    } catch (e: Throwable) {
                        ResultItem(
                            item.name, item.kind, item.size, item.size, ItemStatus.FAILED,
                            e.message ?: e.javaClass.simpleName,
                        )
                    }
                    results += r
                    if (r.status == ItemStatus.SAVED) {
                        val gained = r.before - r.after
                        saved += gained
                        prefs.totalSaved = prefs.totalSaved + gained
                        prefs.addUsed(tier, item.size)
                        if (tier == Tier.FREE && results.size % 10 == 0) saveVault()
                    }
                    val snapshot = results.toList()
                    val savedNow = saved
                    val lifetime = prefs.totalSaved
                    val used = prefs.freeUsed
                    val usedMonth = prefs.monthUsed
                    _state.update { st ->
                        st.copy(
                            job = st.job?.copy(savedSoFar = savedNow, results = snapshot),
                            totalSaved = lifetime,
                            freeUsed = used,
                            monthUsed = usedMonth,
                        )
                    }
                }
            } finally {
                if (tier == Tier.FREE) saveVault()
                val cancelled = !isActive
                val snapshot = results.toList()
                val savedNow = saved
                _state.update { st ->
                    st.copy(
                        job = st.job?.copy(
                            running = false,
                            waitingForNet = false,
                            cancelled = cancelled,
                            savedSoFar = savedNow,
                            results = snapshot,
                            limitReached = limitHit,
                            limitTier = tier,
                        ),
                        selected = emptySet(),
                        pdfs = st.pdfs.filter { it.key !in batchKeys },
                    )
                }
                if (!cancelled && savedNow > 0L) prefs.goodBatches = prefs.goodBatches + 1
                val toDelete = synchronized(pendingReplaces) { pendingReplaces.map { it.originalUri } }
                // Free plan: one full-screen ad once the batch is done (after Android's delete popup, if any)
                val showAd = tier == Tier.FREE && !cancelled && snapshot.any { it.status == ItemStatus.SAVED }
                if (toDelete.isNotEmpty()) {
                    adAfterDeletePopup = showAd
                    // The originals were already allowed to be changed when the batch started (or Media management
                    // is on), so remove them here without a second popup. Android is asked only about any it refuses.
                    val refused = toDelete.filterNot { FileOps.deleteQuietly(ctx.contentResolver, it) }
                    if (refused.isEmpty()) onDeleteRequestResult(true, quiet = true)
                    else _state.update { it.copy(deleteRequest = refused) }
                } else if (showAd) {
                    _state.update { it.copy(adAfterJob = true) }
                }
                refresh()
            }
        }
    }

    private suspend fun processOne(
        item: MediaFile,
        mode: Mode,
        quality: Quality,
        useBin: Boolean,
        hasLocation: Boolean,
        useHeic: Boolean,
        tier: Tier,
        onProgress: (Float) -> Unit,
    ): ResultItem {
        val resolver = ctx.contentResolver
        // Read the original WITH location (otherwise Android hides GPS info)
        val readUri = if (item.kind != Kind.PDF && hasLocation) MediaStore.setRequireOriginal(item.uri) else item.uri
        val ext = when (item.kind) {
            Kind.IMAGE -> "jpg"
            Kind.VIDEO -> "mp4"
            Kind.PDF -> "pdf"
        }
        val tmp = File(ctx.cacheDir, "work_${System.nanoTime()}.$ext")
        val heicTmp = File(ctx.cacheDir, "work_${System.nanoTime()}.heic")
        // HEIC: new file next to the original (camera/Pictures folders), or the copy in Keep-both mode
        val heicEligible = item.kind == Kind.IMAGE && useHeic &&
            (mode == Mode.KEEP_BOTH || FileOps.heicAllowedIn(item.relativePath))
        try {
            val need = item.size * (if (useBin) 2 else 1) + 50L * 1024 * 1024
            if (ctx.filesDir.usableSpace < need) {
                throw SkipException("Not enough free space (${need.readableSize()} needed)", permanent = false)
            }

            // Tag inside the new file, so it is recognised after a reinstall (see Stamps)
            val stamp = if (item.kind == Kind.PDF) null else Stamps.newId(item.size, counted = tier.limitBytes != null)
            var madeHeic = false
            when (item.kind) {
                Kind.IMAGE -> {
                    if (heicEligible) {
                        madeHeic = try {
                            ImageCompressor.compressHeic(ctx, item, readUri, quality, heicTmp, stamp)
                        } catch (e: SkipException) {
                            throw e
                        } catch (e: Exception) {
                            false
                        }
                    }
                    if (!madeHeic) {
                        if (heicEligible && mode == Mode.REPLACE) {
                            // We didn't ask to modify this original, so leave it untouched
                            throw SkipException("Couldn't convert this photo, original kept", permanent = false)
                        }
                        ImageCompressor.compress(ctx, item, readUri, quality, tmp, stamp)
                    }
                }
                Kind.VIDEO -> VideoCompressor.compress(ctx, item, readUri, quality, tmp, onProgress, stamp)
                Kind.PDF -> PdfCompressor.compress(ctx, item, quality, tmp, onProgress)
            }
            val out = if (madeHeic) heicTmp else tmp

            val newSize = out.length()
            val maxRatio = when (item.kind) {
                Kind.IMAGE -> 0.85
                Kind.VIDEO -> 0.90
                Kind.PDF -> 0.75
            }
            if (newSize <= 0L || newSize > item.size * maxRatio) {
                throw SkipException("Saving would be too small, original kept")
            }

            // For "Compare" (photos): where the original and the compressed version can be read afterwards
            var beforeRef: String? = null
            var afterRef: String? = null
            withContext(NonCancellable) {
                when {
                    mode == Mode.REPLACE && madeHeic -> {
                        val (binPath, newUri) = replaceWithHeic(item, readUri, heicTmp, useBin, tier)
                        beforeRef = binPath
                        afterRef = newUri.toString()
                    }
                    mode == Mode.REPLACE -> {
                        beforeRef = replaceOriginal(item, readUri, tmp, useBin)
                        afterRef = item.uri.toString()
                        prefs.markSaved(listOf(item.key))
                    }
                    else -> {
                        val mime = when {
                            madeHeic -> "image/heic"
                            item.kind == Kind.IMAGE -> "image/jpeg"
                            item.kind == Kind.VIDEO -> "video/mp4"
                            else -> "application/pdf"
                        }
                        val newUri = FileOps.insertNew(
                            resolver, item.kind, FileOps.compressedName(item.name, if (madeHeic) "heic" else ext),
                            mime, out, item.dateTakenMs
                        )
                        if (item.kind != Kind.PDF) {
                            FileOps.restoreDates(ctx, newUri, null, item.dateModifiedMs, item.dateTakenMs)
                            prefs.markProcessed(listOf(MediaFile.keyFor(item.kind, ContentUris.parseId(newUri), newUri)))
                        }
                        prefs.markSaved(listOf(item.key))
                        beforeRef = item.uri.toString()
                        afterRef = newUri.toString()
                    }
                }
            }
            val photo = item.kind == Kind.IMAGE
            return ResultItem(
                item.name, item.kind, item.size, newSize, ItemStatus.SAVED, key = item.key,
                beforeRef = if (photo) beforeRef else null,
                afterRef = if (photo && beforeRef != null) afterRef else null,
            )
        } catch (e: SkipException) {
            if (e.permanent) prefs.markProcessed(listOf(item.key))
            throw e
        } finally {
            tmp.delete()
            heicTmp.delete()
        }
    }

    /**
     * HEIC replace (the format changes, so the original can't be overwritten):
     * 1. copy of the original into the Bin
     * 2. new .heic file in the same folder, with the original dates
     * 3. original is deleted after the job, with one system confirmation (Android 11+)
     */
    /** Returns the Bin copy's path (null without the Bin) and the new HEIC file. */
    private fun replaceWithHeic(item: MediaFile, readUri: Uri, heic: File, useBin: Boolean, tier: Tier): Pair<String?, Uri> {
        val resolver = ctx.contentResolver
        val backup = if (useBin) bin.backup(item, readUri) else null
        val newUri = try {
            FileOps.insertNew(
                resolver, Kind.IMAGE, FileOps.withExtension(item.name, "heic"), "image/heic", heic,
                item.dateTakenMs, relativePathOverride = item.relativePath,
            )
        } catch (e: Exception) {
            backup?.let { bin.discardBackup(it) }
            throw e
        }
        FileOps.restoreDates(ctx, newUri, null, item.dateModifiedMs, item.dateTakenMs)
        val newKey = MediaFile.keyFor(Kind.IMAGE, ContentUris.parseId(newUri), newUri)
        backup?.let {
            bin.add(
                it.copy(
                    compressedSize = heic.length(),
                    relativePath = item.relativePath,
                    replacementUri = newUri.toString(),
                )
            )
        }
        prefs.markSaved(listOf(item.key))
        prefs.markProcessed(listOf(newKey))

        if (Build.VERSION.SDK_INT < 30) {
            // Android 10: the original can be deleted directly
            val deleted = runCatching { resolver.delete(item.uri, null, null) > 0 }.getOrDefault(false)
            if (!deleted) {
                runCatching { resolver.delete(newUri, null, null) }
                backup?.let { bin.delete(it.id) }
                prefs.unmark(item.key)
                prefs.unmark(newKey)
                throw IOException("Could not remove the original")
            }
            return backup?.binPath to newUri
        }
        synchronized(pendingReplaces) {
            pendingReplaces += PendingReplace(
                originalUri = item.uri,
                newUri = newUri,
                key = item.key,
                newKey = newKey,
                binId = backup?.id,
                gained = item.size - heic.length(),
                originalSize = item.size,
                countedTier = tier,
            )
        }
        return backup?.binPath to newUri
    }

    /**
     * Safe replace:
     * 1. copy of the original into the Bin
     * 2. compressed data written into the original file
     * 3. check it was fully written, otherwise put the original back
     * 4. put the original dates back
     */
    /** Returns the Bin copy's path (null without the Bin). */
    private fun replaceOriginal(item: MediaFile, readUri: Uri, tmp: File, useBin: Boolean): String? {
        val resolver = ctx.contentResolver
        val backup = if (useBin) bin.backup(item, readUri) else null
        try {
            FileOps.overwrite(resolver, item.uri, tmp)
            val written = FileOps.sizeOf(resolver, item.uri)
            if (written >= 0 && written != tmp.length()) throw IOException("File was not fully written")
        } catch (e: Exception) {
            if (backup != null) {
                runCatching { FileOps.overwrite(resolver, item.uri, File(backup.binPath)) }
                bin.discardBackup(backup)
            }
            throw e
        }
        backup?.let { bin.add(it.copy(compressedSize = tmp.length())) }
        if (item.kind != Kind.PDF) {
            FileOps.restoreDates(ctx, item.uri, item.path, item.dateModifiedMs, item.dateTakenMs)
        }
        return backup?.binPath
    }

    fun cancelJob() {
        job?.cancel()
    }

    fun dismissJob() {
        if (_state.value.job?.running == true) return
        _state.update { it.copy(job = null) }
    }

    // ---------- Bin ----------

    fun restore(entry: BinEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            val uri = Uri.parse(entry.uri)
            val needsPermission = entry.kind != Kind.PDF &&
                Build.VERSION.SDK_INT >= 30 &&
                FileOps.exists(ctx.contentResolver, uri)
            if (needsPermission) {
                pendingAction = PendingAction.Restore(entry)
                _state.update { it.copy(writeRequest = listOf(uri)) }
            } else {
                doRestore(entry)
            }
        }
    }

    private fun doRestore(entry: BinEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                bin.restore(entry)
                prefs.unmark(entry.key)
                val gained = (entry.originalSize - entry.compressedSize).coerceAtLeast(0)
                prefs.totalSaved = (prefs.totalSaved - gained).coerceAtLeast(0)
                _state.update { it.copy(totalSaved = prefs.totalSaved) }
                toast("${entry.name} is back to the original")
            } catch (e: Exception) {
                toast("Could not restore: ${e.message ?: "error"}")
            }
            refreshBinAndStorage()
            refresh()
        }
    }

    fun deleteFromBin(entry: BinEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            bin.delete(entry.id)
            refreshBinAndStorage()
            toast("${entry.originalSize.readableSize()} freed")
        }
    }

    fun emptyBin() {
        viewModelScope.launch(Dispatchers.IO) {
            val freed = bin.clear()
            refreshBinAndStorage()
            toast("${freed.readableSize()} freed 🎉")
        }
    }

    companion object {
        const val MAX_BATCH = 500
        /** "Select the biggest wins" picks this many files at most. */
        const val BIGGEST_WINS = 100
        /** Free space added by one rewarded ad, and how many can be watched a day. */
        const val REWARD_BYTES = 1_000_000_000L
        const val MAX_REWARDS_PER_DAY = 2
        private const val MAX_BIN_DAYS_ALL = com.spacebachao.app.data.MAX_BIN_DAYS

        fun dateText(ms: Long): String =
            java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))
    }
}

/** Quality used on the free plan: Smart (choosing a level yourself is part of Pro). */
val FREE_QUALITY: Quality = Quality.SMART
