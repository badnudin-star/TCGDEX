package com.pokemontcg.sammlung.data.export

import com.pokemontcg.sammlung.data.local.entities.CardEntity
import com.pokemontcg.sammlung.data.local.user.WishlistEntity
import com.pokemontcg.sammlung.util.CardmarketLinks

object WishlistCsvExporter {
    private const val HEADER = "Name,Set,SetAbbr,Number,Language,MarketPrice,TargetPrice,Notes,CardmarketUrl"

    fun buildCsv(
        wishlist: List<WishlistEntity>,
        cardsById: Map<String, CardEntity>
    ): String {
        val sb = StringBuilder()
        sb.appendLine(HEADER)
        for (wish in wishlist) {
            val card = cardsById[wish.cardId]
            val row = if (card == null) {
                listOf(wish.cardId, "", "", "", "", "", wish.targetPrice?.toString() ?: "", wish.notes?.trim() ?: "", "")
            } else {
                listOf(
                    card.name,
                    card.setName,
                    card.setAbbreviation ?: "",
                    card.number,
                    card.language,
                    card.marketPrice?.toString() ?: "",
                    wish.targetPrice?.toString() ?: "",
                    wish.notes?.trim() ?: "",
                    CardmarketLinks.forCard(card.name, card.setName, card.number, card.setAbbreviation)
                )
            }
            sb.appendLine(row.joinToString(",") { csvEscape(it) })
        }
        return sb.toString()
    }

    private fun csvEscape(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        val escaped = value.replace("\"", "\"\"")
        return if (needsQuotes) "\"$escaped\"" else escaped
    }
}
