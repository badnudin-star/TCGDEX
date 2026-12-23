package com.pokemontcg.sammlung.util

import java.net.URLEncoder

/**
 * Builds Cardmarket links for catalog cards.
 *
 * The catalog schema does not store Cardmarket product ids (they only exist per TCGdex variant
 * and would require another Room + catalog schema migration), so links target the Cardmarket
 * search with the card and set name prefilled. That URL is stable, never 404s for a valid card
 * and lands the user one tap away from the product page - including when opened from a shared
 * text file on another device.
 */
object CardmarketLinks {

    private const val SEARCH_URL = "https://www.cardmarket.com/de/Pokemon/Products/Search?searchString="

    /** Cardmarket's search tokenizes collector numbers lazily: `025/198` is indexed as
     *  `025` + `198` separately, so a search for `025/198` often yields 0 hits while
     *  `025` correctly narrows to that print. We therefore use only the numerator
     *  (before `/`). Prefixed promo numbers like `SWSH123` keep their prefix. */
    internal fun cardmarketNumberToken(number: String?): String? {
        if (number.isNullOrBlank()) return null
        val trimmed = number.trim()
        // Fraction: 025/198 -> 025 , TG05/TG30 -> TG05 , SV-P 001 -> SV-P 001 (no slash, keep)
        val slash = trimmed.indexOf('/')
        val token = if (slash >= 0) trimmed.substring(0, slash).trim() else trimmed
        return token.takeIf { it.isNotEmpty() }
    }

    /** Search link for a card: name + set + number disambiguates the result list.
     *  The number is critical – many reprints share name/set (e.g. Pikachu 025/198 vs 026/198). */
    fun forCard(cardName: String, setName: String, number: String? = null): String {
        val parts = mutableListOf<String>()
        if (cardName.trim().isNotEmpty()) parts.add(cardName.trim())
        val numToken = cardmarketNumberToken(number)
        if (!numToken.isNullOrBlank()) parts.add(numToken)
        if (setName.trim().isNotEmpty()) parts.add(setName.trim())
        val query = parts.joinToString(" ")
        if (query.isEmpty()) return SEARCH_URL
        // URLEncoder encodes spaces as '+', which is the correct form inside a query value.
        // Cardmarket v2 search handles `+` correctly; keep `&` encoded as `%26`.
        return SEARCH_URL + URLEncoder.encode(query, "UTF-8")
    }

    /** Backwards-compatible overload for callers without number. */
    fun forCard(cardName: String, setName: String): String = forCard(cardName, setName, null)
}
