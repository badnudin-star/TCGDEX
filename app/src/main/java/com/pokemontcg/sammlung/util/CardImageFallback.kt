package com.pokemontcg.sammlung.util

import com.pokemontcg.sammlung.data.local.entities.CardEntity
import com.pokemontcg.sammlung.data.model.MergedCatalogCard
import com.pokemontcg.sammlung.data.model.rawCardId

/**
 * Returns best available image for a single CardEntity by looking at its language siblings
 * (same rawCardId) inside the provided collection. Fixes Asian prints where the representative
 * has no image but the English variant does. Falls back to the card's own URLs.
 */
fun CardEntity.effectiveImageUrl(siblings: Collection<CardEntity>): String? {
    if (!imageUrl.isNullOrBlank()) return imageUrl
    val raw = rawCardId(id)
    return siblings.firstOrNull { rawCardId(it.id) == raw && !it.imageUrl.isNullOrBlank() }?.imageUrl
        ?: largeImageUrl?.takeIf { it.isNotBlank() }
}

fun CardEntity.effectiveLargeImageUrl(siblings: Collection<CardEntity>): String? {
    if (!largeImageUrl.isNullOrBlank()) return largeImageUrl
    val raw = rawCardId(id)
    return siblings.firstOrNull { rawCardId(it.id) == raw && !it.largeImageUrl.isNullOrBlank() }?.largeImageUrl
        ?: imageUrl?.takeIf { it.isNotBlank() }
}

/** Map rawCardId -> best image URL among its prints. */
fun buildBestImageMap(cards: Collection<CardEntity>): Map<String, String?> {
    return cards.groupBy { rawCardId(it.id) }.mapValues { (_, prints) ->
        prints.firstOrNull { !it.imageUrl.isNullOrBlank() }?.imageUrl
            ?: prints.firstOrNull { !it.largeImageUrl.isNullOrBlank() }?.largeImageUrl
    }
}

fun MergedCatalogCard.displayImageUrl(): String? = bestImageUrl ?: representative.imageUrl
fun MergedCatalogCard.displayLargeImageUrl(): String? = bestLargeImageUrl ?: representative.largeImageUrl
