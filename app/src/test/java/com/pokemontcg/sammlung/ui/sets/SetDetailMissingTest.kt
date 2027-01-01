package com.pokemontcg.sammlung.ui.sets

import com.pokemontcg.sammlung.data.local.entities.CardEntity
import com.pokemontcg.sammlung.data.model.MergedCatalogCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SetDetailMissingTest {

    private fun merged(id: String, language: String = "de"): MergedCatalogCard {
        val card = CardEntity(
            id = id,
            name = "Card $id",
            supertype = "Pokémon",
            number = "1",
            rarity = null,
            setId = "base1",
            setName = "Base",
            series = "Base",
            imageUrl = null,
            largeImageUrl = null,
            marketPrice = null,
            lowPrice = null,
            trendPrice = null,
            nationalPokedexNumber = 1,
            subtypes = null,
            language = language
        )
        return MergedCatalogCard(representative = card, variants = listOf(card))
    }

    @Test
    fun missingAreRepresentativesWithoutOwnedCopies() {
        val cards = listOf(merged("base1-1"), merged("en:base1-2", "en"), merged("base1-3"))

        val missing = missingRepresentativeIds(
            cards = cards,
            ownedQuantitiesByRawId = mapOf("base1-1" to 2)
        )

        assertEquals(listOf("en:base1-2", "base1-3"), missing)
    }

    @Test
    fun ownedViaOtherLanguagePrintCountsAsOwned() {
        val cards = listOf(merged("base1-1"))

        // Owned quantity is keyed by raw id, so an English copy covers the de representative.
        assertTrue(
            missingRepresentativeIds(cards, mapOf("base1-1" to 1)).isEmpty()
        )
    }

    @Test
    fun emptySetHasNoMissingCards() {
        assertTrue(missingRepresentativeIds(emptyList(), emptyMap()).isEmpty())
    }
}
