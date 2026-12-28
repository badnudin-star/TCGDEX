package com.pokemontcg.sammlung.data.export

import com.pokemontcg.sammlung.data.local.entities.CardEntity
import com.pokemontcg.sammlung.data.local.user.WishlistEntity
import com.pokemontcg.sammlung.util.CardmarketLinks

object WishlistJsonExporter {
    fun buildJson(
        wishlist: List<WishlistEntity>,
        cardsById: Map<String, CardEntity>,
        exportedAt: String
    ): String {
        val sb = StringBuilder()
        sb.appendLine("{")
        sb.appendLine("  \"exportedAt\": \"${escape(exportedAt)}\",")
        sb.appendLine("  \"count\": ${wishlist.size},")
        sb.appendLine("  \"wishlist\": [")
        wishlist.forEachIndexed { idx, wish ->
            val card = cardsById[wish.cardId]
            sb.append("    {")
            sb.append("\"cardId\":\"${escape(wish.cardId)}\"")
            if (card != null) {
                sb.append(",\"name\":\"${escape(card.name)}\"")
                sb.append(",\"setName\":\"${escape(card.setName)}\"")
                sb.append(",\"setAbbreviation\":${card.setAbbreviation?.let { "\"${escape(it)}\"" } ?: "null"}")
                sb.append(",\"number\":\"${escape(card.number)}\"")
                sb.append(",\"language\":\"${escape(card.language)}\"")
                sb.append(",\"marketPrice\":${card.marketPrice?.toString() ?: "null"}")
                sb.append(",\"cardmarketUrl\":\"${escape(CardmarketLinks.forCard(card.name, card.setName, card.number, card.setAbbreviation))}\"")
            }
            sb.append(",\"targetPrice\":${wish.targetPrice?.toString() ?: "null"}")
            sb.append(",\"notes\":${wish.notes?.let { "\"${escape(it.trim())}\"" } ?: "null"}")
            sb.append(",\"addedAt\":${wish.addedAt}")
            sb.append("}")
            if (idx < wishlist.lastIndex) sb.append(",")
            sb.appendLine()
        }
        sb.appendLine("  ]")
        sb.appendLine("}")
        return sb.toString()
    }

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
}
