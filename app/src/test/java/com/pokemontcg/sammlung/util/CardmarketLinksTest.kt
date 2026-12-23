package com.pokemontcg.sammlung.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardmarketLinksTest {

    @Test
    fun buildsAGermanSearchLinkFromCardAndSetName() {
        val url = CardmarketLinks.forCard("Pikachu V", "Scarlet & Violet")

        assertEquals(
            "https://www.cardmarket.com/de/Pokemon/Products/Search?searchString=Pikachu+V+Scarlet+%26+Violet",
            url
        )
    }

    @Test
    fun urlEncodesSpacesAndSpecialCharacters() {
        val url = CardmarketLinks.forCard("Nidoran♀", "Base Set")

        assertTrue(url.endsWith("searchString=Nidoran%E2%99%80+Base+Set"))
    }

    @Test
    fun emptyNamesStillProduceAValidSearchLink() {
        assertEquals(
            "https://www.cardmarket.com/de/Pokemon/Products/Search?searchString=Pikachu",
            CardmarketLinks.forCard(" Pikachu ", "")
        )
        assertEquals(
            "https://www.cardmarket.com/de/Pokemon/Products/Search?searchString=",
            CardmarketLinks.forCard(" ", "  ")
        )
    }

    @Test
    fun usesOnlyNumeratorForCardmarketSearch() {
        assertEquals(
            "https://www.cardmarket.com/de/Pokemon/Products/Search?searchString=Pikachu+025+Scarlet+%26+Violet",
            CardmarketLinks.forCard("Pikachu", "Scarlet & Violet", "025/198")
        )
        // Prefixed promo keeps prefix, fraction denominator dropped
        assertEquals(
            "https://www.cardmarket.com/de/Pokemon/Products/Search?searchString=Pikachu+SWSH123+Scarlet+%26+Violet",
            CardmarketLinks.forCard("Pikachu", "Scarlet & Violet", "SWSH123/189")
        )
    }

    @Test
    fun cardmarketNumberToken() {
        assertEquals("025", CardmarketLinks.cardmarketNumberToken("025/198"))
        assertEquals("TG05", CardmarketLinks.cardmarketNumberToken("TG05/TG30"))
        assertEquals("001", CardmarketLinks.cardmarketNumberToken("001"))
        assertEquals(null, CardmarketLinks.cardmarketNumberToken(null))
        assertEquals(null, CardmarketLinks.cardmarketNumberToken("   "))
    }
}
