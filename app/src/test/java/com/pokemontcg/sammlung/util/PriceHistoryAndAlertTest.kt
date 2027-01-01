package com.pokemontcg.sammlung.util

import com.pokemontcg.sammlung.data.local.user.PriceHistoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PriceHistoryAndAlertTest {

    private val now = 1_700_000_000_000L
    private val oneDayMs = 24L * 60L * 60L * 1000L

    private fun point(id: Long, cardId: String, price: Double, daysAgo: Long): PriceHistoryEntity =
        PriceHistoryEntity(
            id = id,
            cardId = cardId,
            marketPrice = price,
            timestamp = now - daysAgo * oneDayMs
        )

    @Test
    fun testBuildValueSeriesMultipleCardsAndQuantities() {
        val history = listOf(
            point(1, "card1", 10.0, 3),
            point(2, "card1", 12.0, 1),
            point(3, "card2", 5.0, 2)
        )
        val quantities = mapOf("card1" to 2, "card2" to 3)

        val series7 = buildValueSeries(history, quantities, rangeDays = 7, now = now)

        // card2 is only measured from day 2 on, so days 6..3 hold no data at all and day 3
        // contains card1 alone: 10.0 * 2 = 20.0.
        assertEquals(4, series7.size)
        assertEquals(20.0, series7.first { it.timestamp == now - 3 * oneDayMs }.totalValue, 0.001)
        assertEquals(35.0, series7.first { it.timestamp == now - 2 * oneDayMs }.totalValue, 0.001)
        assertEquals(39.0, series7.first { it.timestamp == now - oneDayMs }.totalValue, 0.001)
    }

    @Test
    fun testBuildValueSeriesAllTimeIncludesFirstDay() {
        val history = listOf(point(1, "card1", 10.0, 3))

        val series = buildValueSeries(history, mapOf("card1" to 1), rangeDays = 0, now = now)

        assertEquals(4, series.size)
        assertEquals(now - 3 * oneDayMs, series.first().timestamp)
        assertEquals(10.0, series.first().totalValue, 0.001)
    }

    @Test
    fun testBuildValueSeriesUsesLastKnownPriceAcrossGaps() {
        val history = listOf(
            point(1, "card1", 10.0, 5),
            point(2, "card1", 20.0, 1)
        )

        val series = buildValueSeries(history, mapOf("card1" to 1), rangeDays = 7, now = now)

        assertEquals(10.0, series.first { it.timestamp == now - 4 * oneDayMs }.totalValue, 0.001)
        assertEquals(10.0, series.first { it.timestamp == now - 2 * oneDayMs }.totalValue, 0.001)
        assertEquals(20.0, series.first { it.timestamp == now - oneDayMs }.totalValue, 0.001)
        assertEquals(20.0, series.first { it.timestamp == now }.totalValue, 0.001)
    }

    @Test
    fun testBuildValueSeriesUsesFirstPointOfDuplicateTimestamps() {
        // Two points in the same millisecond: the first one wins, exactly like the
        // filter + maxByOrNull semantics the series was originally built with.
        val duplicateTs = now - oneDayMs
        val history = listOf(
            PriceHistoryEntity(id = 1, cardId = "card1", marketPrice = 10.0, timestamp = duplicateTs),
            PriceHistoryEntity(id = 2, cardId = "card1", marketPrice = 99.0, timestamp = duplicateTs)
        )

        val series = buildValueSeries(history, mapOf("card1" to 1), rangeDays = 3, now = now)

        assertTrue(series.all { it.totalValue == 10.0 })
    }

    @Test
    fun testBuildValueSeriesDoesNotProjectTheFirstPriceBackwards() {
        val history = listOf(point(1, "new-card", 7.0, 2))

        val series = buildValueSeries(history, mapOf("new-card" to 2), rangeDays = 7, now = now)

        // Three measured days (2, 1 and today) instead of seven invented ones.
        assertEquals(3, series.size)
        assertEquals(now - 2 * oneDayMs, series.first().timestamp)
        assertTrue(series.all { it.totalValue == 14.0 })
    }

    @Test
    fun testBuildValueSeriesDropsDaysBeforeTheFirstMeasurement() {
        val history = listOf(
            point(1, "card1", 10.0, 4),
            point(2, "card2", 5.0, 1)
        )

        val series = buildValueSeries(history, mapOf("card1" to 1, "card2" to 1), rangeDays = 30, now = now)

        assertEquals(now - 4 * oneDayMs, series.first().timestamp)
        assertEquals(5, series.size)
        // card1 carries forward, card2 joins from its own first measurement on.
        assertEquals(10.0, series.first { it.timestamp == now - 2 * oneDayMs }.totalValue, 0.001)
        assertEquals(15.0, series.first { it.timestamp == now - oneDayMs }.totalValue, 0.001)
    }

    @Test
    fun testBuildValueSeriesSingleMeasurementIsOnePointNotAFakeLine() {
        val history = listOf(point(1, "card1", 12.0, 0))

        val series = buildValueSeries(history, mapOf("card1" to 1), rangeDays = 90, now = now)

        // One point means the chart reports "not enough data" instead of drawing a flat line
        // across 90 days that were never measured.
        assertEquals(1, series.size)
        assertEquals(12.0, series.first().totalValue, 0.001)
    }

    @Test
    fun testBuildValueSeriesReturnsEmptyWithoutHistoryOrQuantities() {
        assertTrue(buildValueSeries(emptyList(), mapOf("card1" to 1), 7, now).isEmpty())
        assertTrue(buildValueSeries(listOf(point(1, "card1", 10.0, 1)), emptyMap(), 7, now).isEmpty())
    }

    @Test
    fun testPricePointRecordedOnlyOnChangeOrAfterTwentyHours() {
        val twentyHours = 20L * 60L * 60L * 1000L

        assertTrue(shouldRecordPricePoint(null, null, 10.0, now))
        assertTrue(shouldRecordPricePoint(10.0, now - twentyHours, 10.0, now))
        assertFalse(shouldRecordPricePoint(10.0, now - 2L * 60L * 60L * 1000L, 10.0, now))
        assertTrue(shouldRecordPricePoint(10.0, now - 1_000L, 11.0, now))
        assertFalse(shouldRecordPricePoint(10.0, now, 0.0, now))
        assertFalse(shouldRecordPricePoint(10.0, now, -1.0, now))
        assertFalse(shouldRecordPricePoint(10.0, now, Double.NaN, now))
    }

    @Test
    fun testFindPriceChangesUsesThresholdAndSortsLargestFirst() {
        val history = listOf(
            point(1, "small", 10.0, 2),
            point(2, "small", 11.0, 0),
            point(3, "large", 10.0, 2),
            point(4, "large", 15.0, 0)
        )

        val changes = findPriceChanges(history, thresholdPercent = 10.0, windowDays = 1, now = now)

        assertEquals(2, changes.size)
        assertEquals("large", changes.first().cardId)
        assertEquals(50.0, changes.first().changePercent, 0.001)
        assertEquals("small", changes.last().cardId)
        assertTrue(findPriceChanges(history, thresholdPercent = 60.0, windowDays = 1, now = now).isEmpty())
    }

    @Test
    fun testFindPriceChangesSkipsCardsWithoutOlderReferencePoint() {
        val history = listOf(
            PriceHistoryEntity(
                id = 1,
                cardId = "recent-only",
                marketPrice = 10.0,
                timestamp = now - 12L * 60L * 60L * 1000L
            ),
            point(2, "recent-only", 12.0, 0)
        )

        val changes = findPriceChanges(history, thresholdPercent = 5.0, windowDays = 1, now = now)

        assertTrue(changes.isEmpty())
    }

    @Test
    fun testFindPriceChangesUsesSelectedWindow() {
        val history = listOf(
            point(1, "card1", 10.0, 2),
            point(2, "card1", 12.0, 0)
        )

        assertEquals(1, findPriceChanges(history, thresholdPercent = 5.0, windowDays = 1, now = now).size)
        assertTrue(findPriceChanges(history, thresholdPercent = 5.0, windowDays = 7, now = now).isEmpty())
    }

    @Test
    fun testFindPriceChangesIncludesExactThreshold() {
        val history = listOf(
            point(1, "card1", 10.0, 2),
            point(2, "card1", 11.0, 0)
        )

        val changes = findPriceChanges(history, thresholdPercent = 10.0, windowDays = 1, now = now)

        assertEquals(1, changes.size)
        assertEquals(10.0, changes.single().changePercent, 0.001)
    }

    @Test
    fun testFindPriceChangesUsesAbsoluteChange() {
        val history = listOf(
            point(1, "card1", 10.0, 2),
            point(2, "card1", 8.0, 0)
        )

        val changes = findPriceChanges(history, thresholdPercent = 10.0, windowDays = 1, now = now)

        assertEquals(1, changes.size)
        assertEquals(-20.0, changes.single().changePercent, 0.001)
    }

    @Test
    fun testCanSendPriceAlertHonorsCooldownPermissionAndSwitch() {
        val enabled = PriceAlertSettings(
            enabled = true,
            thresholdPercent = 10.0,
            windowDays = 1,
            lastAlertTimestamp = 0L
        )

        assertTrue(canSendPriceAlert(enabled, now, notificationsAllowed = true))
        assertFalse(canSendPriceAlert(enabled.copy(enabled = false), now, notificationsAllowed = true))
        assertFalse(canSendPriceAlert(enabled, now, notificationsAllowed = false))
        assertFalse(
            canSendPriceAlert(
                enabled.copy(lastAlertTimestamp = now - 60L * 60L * 1000L),
                now,
                notificationsAllowed = true
            )
        )
        assertTrue(
            canSendPriceAlert(
                enabled.copy(lastAlertTimestamp = now - 25L * 60L * 60L * 1000L),
                now,
                notificationsAllowed = true
            )
        )
        assertTrue(
            canSendPriceAlert(
                enabled.copy(lastAlertTimestamp = now - 24L * 60L * 60L * 1000L),
                now,
                notificationsAllowed = true
            )
        )
    }

    private fun wish(cardId: String, target: Double?) =
        com.pokemontcg.sammlung.data.local.user.WishlistEntity(
            cardId = cardId, targetPrice = target, notes = null, addedAt = now
        )

    @Test
    fun testFindNewlyReachedTargetsDetectsCrossing() {
        val history = listOf(
            point(1, "c1", 30.0, 2),
            point(2, "c1", 24.0, 0),
            point(3, "c2", 10.0, 1),
            point(4, "c2", 9.0, 0)
        )

        val reached = findNewlyReachedTargets(
            history,
            listOf(wish("c1", 25.0), wish("c2", 5.0)),
            now
        )

        assertEquals(1, reached.size)
        assertEquals("c1", reached.single().cardId)
        assertEquals(24.0, reached.single().currentPrice, 0.001)
        assertEquals(25.0, reached.single().targetPrice, 0.001)
    }

    @Test
    fun testFindNewlyReachedTargetsDoesNotRenotifyOrUseStalePoints() {
        // Already below target in the previous point: not a new crossing.
        val alreadyBelow = listOf(point(1, "c1", 20.0, 1), point(2, "c1", 19.0, 0))
        assertTrue(findNewlyReachedTargets(alreadyBelow, listOf(wish("c1", 25.0)), now).isEmpty())

        // Crossing happened, but the newest point is older than the freshness window.
        val stale = listOf(point(1, "c1", 30.0, 3), point(2, "c1", 20.0, 2))
        assertTrue(findNewlyReachedTargets(stale, listOf(wish("c1", 25.0)), now).isEmpty())

        // No target set, empty wishlist, unknown card: never a hit.
        val history = listOf(point(1, "c1", 1.0, 0))
        assertTrue(findNewlyReachedTargets(history, listOf(wish("c1", null)), now).isEmpty())
        assertTrue(findNewlyReachedTargets(history, emptyList(), now).isEmpty())
        assertTrue(findNewlyReachedTargets(history, listOf(wish("unknown", 99.0)), now).isEmpty())
    }

    @Test
    fun testFindNewlyReachedTargetsFirstPointBelowTargetCounts() {
        val history = listOf(point(1, "c1", 10.0, 0))

        val reached = findNewlyReachedTargets(history, listOf(wish("c1", 12.0)), now)

        assertEquals(1, reached.size)
    }

    @Test
    fun testFilterHistoryForCards() {
        val history = listOf(
            point(1, "c1", 10.0, 1),
            point(2, "c2", 20.0, 1),
            point(3, "c1", 11.0, 0)
        )

        assertEquals(2, filterHistoryForCards(history, setOf("c1")).size)
        assertTrue(filterHistoryForCards(history, emptySet()).isEmpty())
        assertEquals(3, filterHistoryForCards(history, setOf("c1", "c2")).size)
    }
}
