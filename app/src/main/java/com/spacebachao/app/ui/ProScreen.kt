package com.spacebachao.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spacebachao.app.AppViewModel
import com.spacebachao.app.Paywall
import com.spacebachao.app.UiState
import com.spacebachao.app.data.FREE_LIMIT_BYTES
import com.spacebachao.app.data.PRO_MONTH_LIMIT_BYTES
import com.spacebachao.app.billing.ProBilling
import com.spacebachao.app.data.PLAN_TIERS
import com.spacebachao.app.data.Tier
import com.spacebachao.app.ui.theme.LocalPalette
import com.spacebachao.app.wholeGb
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.roundToInt

const val PRIVACY_URL = "https://github.com/XyronVoid/DSA/blob/space-bachao/PRIVACY.md"

fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Plans screen: Free and Pro side by side. Pro is one yearly subscription. */
@Composable
fun ProScreen(state: UiState, paywall: Paywall, vm: AppViewModel) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val activity = context.findActivity()
    var picked by remember(paywall.highlight) { mutableStateOf((paywall.highlight ?: Tier.PRO).plan) }
    var couponOpen by remember { mutableStateOf(false) }
    var privacyOpen by remember { mutableStateOf(false) }
    if (privacyOpen) PrivacyPolicyDialog(onDismiss = { privacyOpen = false })

    Column(
        Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            AppLogo(34.dp)
            Spacer(Modifier.width(12.dp))
            Text("Plans", style = MaterialTheme.typography.headlineMedium, color = p.label, modifier = Modifier.weight(1f))
            GlassIconButton(Icons.Filled.Close, "Close", { vm.dismissPaywall() })
        }
        Spacer(Modifier.height(10.dp))
        Text(
            paywall.reason ?: "Free compresses up to ${FREE_LIMIT_BYTES.wholeGb()} with ads. Pro has no limit, no ads, and lets you choose the quality yourself.",
            style = MaterialTheme.typography.bodyLarge,
            color = if (paywall.reason != null) p.label else p.secondary,
        )
        Spacer(Modifier.height(16.dp))

        if (state.tampered) {
            Text(
                "This copy of Storage Compressor was changed by someone else, so paid plans and coupons are " +
                    "switched off. Install the original app from Google Play to use them.",
                style = MaterialTheme.typography.bodyMedium,
                color = p.red,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.red.copy(alpha = 0.10f))
                    .padding(14.dp),
            )
            Spacer(Modifier.height(12.dp))
        }

        PlanTable(state, picked) { picked = it }
        Spacer(Modifier.height(10.dp))
        Text(
            "Every plan: photos, videos and PDFs · Smart quality · date and place stay the same as the original · nothing leaves your phone",
            style = MaterialTheme.typography.bodySmall,
            color = p.secondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(18.dp))

        Cta(state, picked, onManage = { openUrl(context, ProBilling.manageUrl(context.packageName)) }) { plan ->
            activity?.let { vm.subscribe(it, plan) }
        }

        if (paywall.freeItems.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            GlassButton(
                "Compress ${paywall.freeItems.size} files that fit in your plan",
                { vm.continueFree() },
                Modifier.fillMaxWidth(),
            )
        }
        // Free plan out of space: a short ad gives more (a couple of times a day)
        if (state.tier == Tier.FREE && paywall.reason != null && !state.tampered) {
            Spacer(Modifier.height(10.dp))
            EarnSpaceButton(state, vm)
        }

        state.coupon?.let { c ->
            Spacer(Modifier.height(12.dp))
            Text(
                "Coupon active · ${c.tier.label} " +
                    if (c.until == Long.MAX_VALUE) "with no end date" else "until ${AppViewModel.dateText(c.until)}",
                style = MaterialTheme.typography.bodyMedium,
                color = p.green,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "Pro is billed once a year through Google Play and renews until you cancel; cancel any time in " +
                "Google Play › Payments & subscriptions. Your files never leave your phone.",
            style = MaterialTheme.typography.bodySmall,
            color = p.tertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LinkText("Restore purchases", Modifier.weight(1f)) { vm.restorePurchase() }
            LinkText("Have a coupon code?", Modifier.weight(1f)) { couponOpen = true }
            LinkText("Privacy policy", Modifier.weight(1f)) { privacyOpen = true }
        }
        if (state.paidTier == Tier.PRO) {
            LinkText("Manage or cancel Pro", Modifier.fillMaxWidth()) {
                openUrl(context, ProBilling.manageUrl(context.packageName))
            }
        }

        if (state.devBuild) {
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Preview as", style = MaterialTheme.typography.bodyMedium, color = p.secondary)
                Spacer(Modifier.width(12.dp))
                IOSSegmented(
                    options = PLAN_TIERS.map { it.label },
                    selected = PLAN_TIERS.indexOf(state.tier.plan).coerceAtLeast(0),
                    onSelect = { vm.setPreviewTier(PLAN_TIERS[it]) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (couponOpen) CouponDialog(vm) { couponOpen = false }
}

// ---------- Comparison table ----------

private sealed interface Cell {
    data object Yes : Cell
    data object No : Cell
    data class Txt(val text: String) : Cell
}

private class Feature(val label: String, val cells: List<Cell>)

private fun features(): List<Feature> {
    fun each(f: (Tier) -> Cell) = PLAN_TIERS.map(f)
    return listOf(
        Feature(
            "Space you can compress",
            each { if (it == Tier.FREE) Cell.Txt(FREE_LIMIT_BYTES.wholeGb()) else Cell.Txt("No limit") },
        ),
        Feature("Ads", each { if (it == Tier.FREE) Cell.Txt("With ads") else Cell.Txt("No ads") }),
        Feature("Choose the quality, also per file", each { if (it == Tier.FREE) Cell.No else Cell.Yes }),
        Feature("You pay", each { if (it == Tier.FREE) Cell.Txt("Never") else Cell.Txt("Once a year") }),
    )
}

private const val LABEL_WEIGHT = 1.35f

@Composable
private fun PlanTable(state: UiState, picked: Tier, onPick: (Tier) -> Unit) {
    val p = LocalPalette.current
    val rows = remember { features() }
    val highlight = p.gradB.copy(alpha = 0.16f)
    val top = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    val bottom = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)

    Column(
        Modifier
            .fillMaxWidth()
            .glass(p, RoundedCornerShape(24.dp))
            .padding(horizontal = 6.dp)
            .padding(top = 8.dp, bottom = 8.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Spacer(Modifier.weight(LABEL_WEIGHT))
            PLAN_TIERS.forEach { t ->
                val price = priceOf(state, t)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (t == picked) Modifier.clip(top).background(highlight) else Modifier)
                        .clickable { onPick(t) }
                        .padding(top = 6.dp, bottom = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val badge = when {
                        t == state.tier.plan -> "YOURS"
                        t == Tier.PRO -> "BEST"
                        else -> null
                    }
                    Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) {
                        if (badge != null) Badge(badge, mine = t == state.tier.plan)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        t.label,
                        style = if (t.label.length > 5) MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp)
                        else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = p.label,
                        maxLines = 1,
                    )
                    Text(
                        price.amount,
                        style = if (price.amount.length > 4) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = p.label,
                        maxLines = 1,
                    )
                    Text(price.per, style = MaterialTheme.typography.labelMedium, color = p.secondary)
                }
            }
        }
        rows.forEachIndexed { i, f ->
            Hairline()
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    f.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.label,
                    modifier = Modifier
                        .weight(LABEL_WEIGHT)
                        .padding(horizontal = 8.dp, vertical = 13.dp),
                )
                PLAN_TIERS.forEach { t ->
                    val shape = if (i == rows.lastIndex) bottom else RectangleShape
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(if (t == picked) Modifier.clip(shape).background(highlight) else Modifier)
                            .clickable { onPick(t) },
                        contentAlignment = Alignment.Center,
                    ) {
                        CellView(f.cells[PLAN_TIERS.indexOf(t)])
                    }
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, mine: Boolean) {
    val p = LocalPalette.current
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = if (mine) p.onGold else Color.White,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (mine) Brush.horizontalGradient(listOf(p.gold, p.goldDeep)) else p.accentFill)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun CellView(cell: Cell) {
    val p = LocalPalette.current
    when (cell) {
        Cell.Yes -> Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(p.green),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Check, contentDescription = "Included", tint = p.background, modifier = Modifier.size(16.dp))
        }
        Cell.No -> Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(p.red.copy(alpha = 0.10f))
                .border(1.dp, p.red.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Close, contentDescription = "Not included", tint = p.red, modifier = Modifier.size(14.dp))
        }
        is Cell.Txt -> Text(
            cell.text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = p.label,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 8.dp),
        )
    }
}

// ---------- Prices ----------

private class Price(val amount: String, val per: String)

/** Shown when Google Play prices aren't available (e.g. app not installed from Play). In rupees. */
private fun fallbackRupees(t: Tier): Long = when (t) {
    Tier.FREE -> 0
    Tier.PRO, Tier.PRO_PLUS -> 249 // a year
}

private fun money(micros: Long, currency: String): String {
    val f = NumberFormat.getCurrencyInstance(Locale.getDefault())
    runCatching { f.currency = Currency.getInstance(currency) }
    f.maximumFractionDigits = 0
    f.minimumFractionDigits = 0
    return f.format((micros / 1_000_000.0).roundToInt())
}

/** A yearly price shown per month, e.g. "₹21" (null if Pro isn't yearly). */
private fun monthlyOf(state: UiState): String? {
    val plan = state.planFor(Tier.PRO)
    if (plan != null && plan.periodLabel != "a year") return null
    val micros = plan?.priceMicros ?: (fallbackRupees(Tier.PRO) * 1_000_000)
    return money(micros / 12, plan?.currency ?: "INR")
}

private fun priceOf(state: UiState, t: Tier): Price {
    val currency = state.plans.firstOrNull()?.currency ?: "INR"
    if (t == Tier.FREE) return Price(money(0, currency), "forever")
    val plan = state.planFor(t)
    val micros = plan?.priceMicros ?: (fallbackRupees(t) * 1_000_000)
    return Price(amount = money(micros, plan?.currency ?: "INR"), per = plan?.periodLabel ?: "a year")
}

// ---------- Button ----------

@Composable
private fun Cta(
    state: UiState,
    picked: Tier,
    @Suppress("UNUSED_PARAMETER") onManage: () -> Unit,
    onBuy: (com.spacebachao.app.billing.ProPlan?) -> Unit,
) {
    val p = LocalPalette.current
    val current = state.tier.plan
    when {
        state.tampered -> DimButton("Get the app from Google Play")
        picked == current -> DimButton("${current.label} is your plan")
        picked <= state.paidTier.plan -> DimButton("Included in your ${state.paidTier.plan.label}")
        picked == Tier.FREE -> DimButton("Free is always included")
        else -> {
            val plan = state.planFor(Tier.PRO)
            val price = priceOf(state, Tier.PRO)
            val monthly = monthlyOf(state)
            val trialDays = plan?.trialDays ?: 0
            if (trialDays > 0) {
                GlossyButton("Try Pro free for $trialDays days", { onBuy(plan) }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text(
                    "Then ${price.amount} ${price.per}${monthly?.let { " (about $it a month)" } ?: ""}. " +
                        "Cancel before the trial ends and you pay nothing.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                GlossyButton("Get Pro · ${price.amount} ${price.per}", { onBuy(plan) }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text(
                    (monthly?.let { "That's about $it a month. " } ?: "") +
                        "Renews once a year until you cancel. Cancel any time in Google Play.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DimButton(text: String) {
    val p = LocalPalette.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(CircleShape)
            .background(p.card)
            .border(1.dp, p.border, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = p.secondary)
    }
}

@Composable
private fun LinkText(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline),
        color = p.label,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    )
}

// ---------- Coupon ----------

@Composable
fun CouponDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val apply = {
        if (!checking && code.isNotBlank()) {
            checking = true
            vm.redeemCoupon(code) { err ->
                checking = false
                if (err == null) onDismiss() else error = err
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.card2,
        title = { Text("Have a coupon code?", color = p.label) },
        text = {
            Column {
                Text("Enter the code you received.", style = MaterialTheme.typography.bodyMedium, color = p.secondary)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = {
                        code = it.uppercase().take(24)
                        error = null
                    },
                    singleLine = true,
                    placeholder = { Text("SC-XXXX-XXXX-XXXX", color = p.tertiary) },
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = p.label,
                        unfocusedTextColor = p.label,
                        focusedBorderColor = p.gradB,
                        unfocusedBorderColor = p.border,
                        cursorColor = p.accent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = p.red)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { apply() }, enabled = !checking && code.isNotBlank()) {
                Text(if (checking) "Checking…" else "Apply", color = p.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = p.secondary) }
        },
    )
}
