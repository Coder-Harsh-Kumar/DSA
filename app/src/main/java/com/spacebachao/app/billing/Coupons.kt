package com.spacebachao.app.billing

import com.spacebachao.app.data.Tier
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Offline coupon codes (for testers and the owner).
 * Only a slow hash of each code is stored here, so the codes themselves are not in the app or the repo.
 * To add or revoke codes: generate new ones with the private script and ship an update.
 */
object Coupons {
    private const val SALT = "storage-compressor/coupon/v1"
    private const val ROUNDS = 20_000

    /**
     * days = how long a code lasts after it is entered (0 = no end date).
     * endsAtMs = a fixed date after which the code stops working AND its access ends everywhere (0 = none).
     */
    class Match(val hash: String, val tier: Tier, val days: Int, val endsAtMs: Long)

    private class Entry(val hash: String, val tier: Tier, val days: Int, val endsAtMs: Long = 0)

    // Only one code is active. Older codes are gone, so what they unlocked stops working too.
    private val ENTRIES = listOf(
        // Promo code: Pro+ until 31 January 2027, 11:59 pm India time
        Entry("5ddf4ac6e59553a6ed23578b03642ac7eb2572bba47c21b8832b1fba2e8e6466", Tier.PRO_PLUS, 0, 1801420199000L),
    )

    /**
     * Latest end time for a code this phone redeemed earlier: Long.MIN_VALUE if the code no longer exists
     * (removed in an update). A code with a fixed end date and no day count ends on that date, so moving the
     * date in an update moves it for everyone who used the code. Otherwise the saved end, but never past the
     * code's end date.
     */
    fun clampUntil(hash: String, until: Long): Long {
        val entry = ENTRIES.firstOrNull { it.hash == hash } ?: return Long.MIN_VALUE
        return when {
            entry.endsAtMs > 0 && entry.days <= 0 -> entry.endsAtMs
            entry.endsAtMs > 0 -> minOf(until, entry.endsAtMs)
            else -> until
        }
    }

    /** Upper case, no spaces or dashes, O→0 and I/L→1 so typing mistakes still work. */
    fun normalize(input: String): String = buildString {
        for (c in input.uppercase()) {
            when {
                c == 'O' -> append('0')
                c == 'I' || c == 'L' -> append('1')
                c.code < 128 && c.isLetterOrDigit() -> append(c)
            }
        }
    }

    private fun hashOf(normalized: String): String {
        val spec = PBEKeySpec(normalized.toCharArray(), SALT.toByteArray(), ROUNDS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** null = not a valid code. Slow on purpose (call off the main thread). */
    fun find(input: String): Match? {
        val code = normalize(input)
        if (code.length < 10) return null
        val hash = runCatching { hashOf(code) }.getOrNull() ?: return null
        val entry = ENTRIES.firstOrNull { it.hash == hash } ?: return null
        return Match(hash, entry.tier, entry.days, entry.endsAtMs)
    }
}
