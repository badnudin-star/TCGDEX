package com.pokemontcg.sammlung.util

import com.pokemontcg.sammlung.data.local.user.PriceHistoryEntity
import kotlin.math.abs

data class PriceChange(
    val cardId: String,
    val oldPrice: Double,
    val newPrice: Double,
    val changePercent: Double
)

val PRICE_ALERT_THRESHOLDS = listOf(5, 10, 20)
const val PRICE_ALERT_DEFAULT_THRESHOLD = 10
const val PRICE_ALERT_COOLDOWN_MS = 24L * 60L * 60L * 1000L

/**
 * Compares the latest point with the last point at or before the start of the
 * requested window. Cards without an older point are skipped because there is
 * no reliable reference price for the selected window.
 */
fun findPriceChanges(
    history: List<PriceHistoryEntity>,
    thresholdPercent: Double,
    windowDays: Int,
    now: Long = System.currentTimeMillis()
): List<PriceChange> {
    if (thresholdPercent <= 0.0 || !thresholdPercent.isFinite()) return emptyList()
    val days = if (windowDays == 7) 7 else 1
    val targetWindowTs = now - days * 24L * 60L * 60L * 1000L

    return history.groupBy { it.cardId }.mapNotNull { (cardId, points) ->
        val sorted = points.sortedBy { it.timestamp }
        val oldPoint = sorted.lastOrNull { it.timestamp <= targetWindowTs }
            ?: return@mapNotNull null
        val latestPoint = sorted.lastOrNull { it.timestamp > targetWindowTs }
            ?: return@mapNotNull null
        val oldPrice = oldPoint.marketPrice
        val newPrice = latestPoint.marketPrice
        if (!oldPrice.isFinite() || oldPrice <= 0.0 ||
            !newPrice.isFinite() || newPrice <= 0.0
        ) {
            return@mapNotNull null
        }
        val change = ((newPrice - oldPrice) / oldPrice) * 100.0
        if (!change.isFinite() || abs(change) < thresholdPercent) return@mapNotNull null
        PriceChange(cardId, oldPrice, newPrice, change)
    }.sortedByDescending { abs(it.changePercent) }
}

/** A wishlist card whose market price has fallen to (or below) its target price. */
data class TargetReached(
    val cardId: String,
    val targetPrice: Double,
    val currentPrice: Double
)

/** How long a price point may be stale and still count as "just reached" its target. */
const val TARGET_REACHED_FRESHNESS_MS = 36L * 60L * 60L * 1000L

/**
 * Wishlist wishes whose target price was *newly* reached by the newest recorded point:
 * the latest point is fresh (within [TARGET_REACHED_FRESHNESS_MS]) and at/below target,
 * while the point before it was still above target (or there is no point before it, e.g.
 * the wish was added when the card already was cheap). Requiring the crossing prevents
 * the nightly job from re-notifying about the same reached target every day.
 */
fun findNewlyReachedTargets(
    history: List<PriceHistoryEntity>,
    wishlist: List<com.pokemontcg.sammlung.data.local.user.WishlistEntity>,
    now: Long = System.currentTimeMillis()
): List<TargetReached> {
    if (wishlist.isEmpty() || history.isEmpty()) return emptyList()
    val historyByCard = history.groupBy { it.cardId }
    return wishlist.mapNotNull { wish ->
        val target = wish.targetPrice?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
        val points = historyByCard[wish.cardId]
            ?.filter { it.marketPrice.isFinite() && it.marketPrice > 0.0 }
            ?.sortedBy { it.timestamp }
            ?.takeIf { it.isNotEmpty() }
            ?: return@mapNotNull null
        val latest = points.last()
        if (latest.marketPrice > target) return@mapNotNull null
        if (now - latest.timestamp > TARGET_REACHED_FRESHNESS_MS) return@mapNotNull null
        val previous = points.getOrNull(points.lastIndex - 1)
        if (previous != null && previous.marketPrice <= target) return@mapNotNull null
        TargetReached(cardId = wish.cardId, targetPrice = target, currentPrice = latest.marketPrice)
    }
}

/** Pure 24-hour cooldown and permission gate for the notification side effect. */
fun canSendPriceAlert(
    settings: PriceAlertSettings,
    now: Long,
    notificationsAllowed: Boolean
): Boolean {
    if (!settings.enabled || !notificationsAllowed) return false
    if (settings.lastAlertTimestamp > 0L &&
        now - settings.lastAlertTimestamp < PRICE_ALERT_COOLDOWN_MS
    ) {
        return false
    }
    return true
}
