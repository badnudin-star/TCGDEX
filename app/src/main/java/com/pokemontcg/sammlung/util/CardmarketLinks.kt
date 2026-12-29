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
     *  (before `/`). Cardmarket indexes without leading zeros (`025` → `25`), so pure
     *  numeric tokens are stripped (`001` → `1`). Prefixed promos like `SWSH123` keep
     *  their prefix. */
    internal fun cardmarketNumberToken(number: String?): String? {
        if (number.isNullOrBlank()) return null
        val trimmed = number.trim()
        val slash = trimmed.indexOf('/')
        var token = if (slash >= 0) trimmed.substring(0, slash).trim() else trimmed
        if (token.isEmpty()) return null
        // Strip leading zeros for pure numbers: 025 → 25, 001 → 1 (Cardmarket search v2)
        // Keep alphanumeric tokens like TG05, SWSH123, SV-P 001 unchanged.
        if (token.all { it.isDigit() }) {
            token = token.trimStart('0').ifEmpty { "0" }
        }
        return token
    }

    /** Search link for a card: name + number (+ set abbreviation when available).
     *  The number is critical – many reprints share name/set (e.g. Pikachu 025/198 vs 026/198).
     *  Cardmarket's search returns 0 hits for `Name + full set name` (e.g. `Pikachu 25 Scarlet & Violet`)
     *  but works with the official abbreviation (`Pikachu 25 SVI` → not, `Pikachu MEW 025` → hits).
     *  Therefore the abbreviation is preferred; the full set name is only used as fallback when no
     *  abbreviation exists (older sets still resolve, newer sets with abbreviation win). */
    fun forCard(
        cardName: String,
        setName: String,
        number: String? = null,
        setAbbreviation: String? = null
    ): String {
        val parts = mutableListOf<String>()
        if (cardName.trim().isNotEmpty()) parts.add(cardName.trim())
        val numToken = cardmarketNumberToken(number)
        if (!numToken.isNullOrBlank()) parts.add(numToken)
        val abbrev = setAbbreviation?.trim()?.takeIf { it.isNotEmpty() }
        if (abbrev != null) {
            parts.add(abbrev)
        } else if (setName.trim().isNotEmpty()) {
            parts.add(setName.trim())
        }
        val query = parts.joinToString(" ")
        if (query.isEmpty()) return SEARCH_URL
        // URLEncoder encodes spaces as '+', which is the correct form inside a query value.
        // Cardmarket v2 search handles `+` correctly; keep `&` encoded as `%26`.
        return SEARCH_URL + URLEncoder.encode(query, "UTF-8")
    }

    /** Backwards-compatible overload for callers without number/abbreviation. */
    fun forCard(cardName: String, setName: String): String = forCard(cardName, setName, null, null)

    /** Convenience overload when only name + number are relevant. */
    fun forCard(cardName: String, setName: String, number: String?): String =
        forCard(cardName, setName, number, null)
}
