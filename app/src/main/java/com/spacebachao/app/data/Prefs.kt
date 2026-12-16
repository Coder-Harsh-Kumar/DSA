package com.spacebachao.app.data

import android.content.Context
import com.spacebachao.app.security.Seal
import java.time.YearMonth

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var mode: Mode
        get() = runCatching { Mode.valueOf(sp.getString("mode", null) ?: Mode.REPLACE.name) }
            .getOrDefault(Mode.REPLACE)
        set(value) = sp.edit().putString("mode", value.name).apply()

    /** Quality level (10–95). Older versions saved a mode name, which is turned into a level. */
    var quality: Quality
        get() {
            if (sp.contains("qualityLevel")) return Quality.of(sp.getInt("qualityLevel", 75))
            return when (sp.getString("quality", null)) {
                "HIGH" -> Quality.HIGH
                "MAX_SAVING" -> Quality.MAX_SAVING
                else -> Quality.BALANCED
            }
        }
        set(value) = sp.edit().putInt("qualityLevel", value.level).apply()

    /** Smart quality (default). false = Pro's own level from the slider. */
    var smartQuality: Boolean
        get() = sp.getBoolean("smartQuality", true)
        set(value) = sp.edit().putBoolean("smartQuality", value).apply()

    /** The quick guide was shown (first launch). */
    var guideSeen: Boolean
        get() = sp.getBoolean("guideSeen", false)
        set(value) = sp.edit().putBoolean("guideSeen", value).apply()

    /** 0 = Bin off (replace directly). */
    var binDays: Int
        get() = sp.getInt("binDays", 7)
        set(value) = sp.edit().putInt("binDays", value).apply()

    /** Photos are saved as HEIC (same quality, smaller). false = keep JPEG. */
    var heic: Boolean
        get() = sp.getBoolean("heic", true)
        set(value) = sp.edit().putBoolean("heic", value).apply()

    /**
     * Last known paid plan, so it keeps working if Play is briefly unreachable. Sealed with a hardware key:
     * a hand-edited value is ignored (Google Play confirms the real plan again on every launch).
     */
    var paidTier: Tier
        get() {
            val name = sp.getString("paidTier", null) ?: return Tier.FREE
            val tier = runCatching { Tier.valueOf(name) }.getOrDefault(Tier.FREE)
            return if (Seal.matches("tier:$name", sp.getString("paidTierSeal", null))) tier else Tier.FREE
        }
        set(value) = sp.edit()
            .putString("paidTier", value.name)
            .putString("paidTierSeal", Seal.of("tier:${value.name}"))
            .apply()

    /** Developer build only: which plan the app behaves like. */
    var previewTier: Tier
        get() = runCatching { Tier.valueOf(sp.getString("previewTier", null) ?: Tier.FREE.name) }
            .getOrDefault(Tier.FREE)
        set(value) = sp.edit().putString("previewTier", value.name).apply()

    private fun couponSealText(set: Set<String>): String = "coupons:" + set.sorted().joinToString(",")

    /** Coupons redeemed on this phone (ignored if the saved list was edited by hand). */
    fun coupons(): List<CouponGrant> {
        val set = sp.getStringSet("coupons", emptySet()) ?: emptySet()
        if (set.isEmpty() || !Seal.matches(couponSealText(set), sp.getString("couponsSeal", null))) return emptyList()
        return parseCoupons(set)
    }

    private fun parseCoupons(set: Set<String>): List<CouponGrant> = set.mapNotNull { line ->
        val parts = line.split('|')
        // "hash|PLAN|until", or "hash|until" from version 1.8 (all codes were Pro+)
        val tier = if (parts.size == 2) Tier.PRO_PLUS
        else runCatching { Tier.valueOf(parts.getOrNull(1) ?: "") }.getOrNull() ?: return@mapNotNull null
        if (parts.size !in 2..3) return@mapNotNull null
        val until = parts.last().toLongOrNull() ?: return@mapNotNull null
        CouponGrant(parts[0], tier, until)
    }

    fun addCoupon(grant: CouponGrant) {
        // Start from the trusted list only, so an edited list can't be sealed by accident
        val set = HashSet(coupons().map { "${it.hash}|${it.tier.name}|${it.until}" })
        set.add("${grant.hash}|${grant.tier.name}|${grant.until}")
        sp.edit()
            .putStringSet("coupons", set)
            .putString("couponsSeal", Seal.of(couponSealText(set)))
            .apply()
    }

    /** Times the "Replace without popups" screen was shown (asked at most twice). */
    var mediaAccessAsked: Int
        get() = sp.getInt("mediaAccessAsked", 0)
        set(value) = sp.edit().putInt("mediaAccessAsked", value).apply()

    /** The welcome slides were seen (later visits go straight to the permission page). */
    var welcomeSeen: Boolean
        get() = sp.getBoolean("welcomeSeen", false)
        set(value) = sp.edit().putBoolean("welcomeSeen", value).apply()

    /** Extra free-plan space earned by watching rewarded ads (added to FREE_LIMIT_BYTES). */
    var freeBonus: Long
        get() = sp.getLong("freeBonus", 0L)
        set(value) = sp.edit().putLong("freeBonus", value.coerceAtLeast(0L)).apply()

    /** Rewarded ads watched today (the count resets every day). */
    val rewardsToday: Int
        get() = if (sp.getInt("rewardDay", 0) == today()) sp.getInt("rewardCount", 0) else 0

    fun addReward(bytes: Long) {
        sp.edit()
            .putInt("rewardDay", today())
            .putInt("rewardCount", rewardsToday + 1)
            .putLong("freeBonus", freeBonus + bytes)
            .apply()
    }

    /** Last time the Play rating popup was asked for (0 = never). */
    var reviewAskedAt: Long
        get() = sp.getLong("reviewAskedAt", 0L)
        set(value) = sp.edit().putLong("reviewAskedAt", value).apply()

    /** Batches that saved something (to ask for a rating only after the app proved useful). */
    var goodBatches: Int
        get() = sp.getInt("goodBatches", 0)
        set(value) = sp.edit().putInt("goodBatches", value).apply()

    private fun today(): Int = java.time.LocalDate.now().let { it.year * 10000 + it.monthValue * 100 + it.dayOfMonth }

    /** Looked inside the phone's files once for tags from an earlier install (fresh installs only). */
    var stampScanDone: Boolean
        get() = sp.getBoolean("stampScanDone", false)
        set(value) = sp.edit().putBoolean("stampScanDone", value).apply()

    /** Total bytes saved since install. */
    var totalSaved: Long
        get() = sp.getLong("totalSaved", 0L)
        set(value) = sp.edit().putLong("totalSaved", value).apply()

    // ---------- Files already handled ----------

    /** Every file that was compressed or checked (never offered again). */
    @Synchronized
    fun processed(): MutableSet<String> = HashSet(sp.getStringSet("processed", emptySet()) ?: emptySet())

    /** Only files that were actually compressed. */
    @Synchronized
    fun saved(): MutableSet<String> = HashSet(sp.getStringSet("saved", emptySet()) ?: emptySet())

    @Synchronized
    fun markProcessed(keys: Collection<String>) = addTo("processed", keys)

    @Synchronized
    fun markSaved(keys: Collection<String>) {
        addTo("processed", keys)
        addTo("saved", keys)
    }

    @Synchronized
    fun unmark(key: String) {
        for (name in arrayOf("processed", "saved")) {
            val set = HashSet(sp.getStringSet(name, emptySet()) ?: emptySet())
            if (set.remove(key)) sp.edit().putStringSet(name, set).apply()
        }
    }

    private fun addTo(name: String, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val set = HashSet(sp.getStringSet(name, emptySet()) ?: emptySet())
        set.addAll(keys)
        sp.edit().putStringSet(name, set).apply()
    }

    /** Original size of all files compressed on the free plan (limit: FREE_LIMIT_BYTES). */
    var freeUsed: Long
        get() = sp.getLong("freeUsed", 0L)
        set(value) = sp.edit().putLong("freeUsed", value).apply()

    /** Original size of files compressed on Pro in the current calendar month (limit: PRO_MONTH_LIMIT_BYTES). */
    var monthUsed: Long
        get() = if (sp.getString("monthKey", null) == thisMonth()) sp.getLong("monthUsed", 0L) else 0L
        set(value) = sp.edit().putString("monthKey", thisMonth()).putLong("monthUsed", value).apply()

    /** Usage counted against this plan's limit. */
    fun usedFor(tier: Tier): Long = when (tier) {
        Tier.FREE -> freeUsed
        Tier.PRO -> monthUsed
        Tier.PRO_PLUS -> 0L
    }

    fun addUsed(tier: Tier, bytes: Long) {
        when (tier) {
            Tier.FREE -> freeUsed = (freeUsed + bytes).coerceAtLeast(0)
            Tier.PRO -> monthUsed = (monthUsed + bytes).coerceAtLeast(0)
            Tier.PRO_PLUS -> Unit
        }
    }

    private fun thisMonth(): String = YearMonth.now().toString()
}
