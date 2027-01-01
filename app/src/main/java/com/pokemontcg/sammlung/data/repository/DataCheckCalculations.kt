package com.pokemontcg.sammlung.data.repository

/** Pure calculations kept separate so diagnostic counts can be verified without a live database. */
object DataCheckCalculations {
    fun countUnassigned(userCardIds: Iterable<String>, catalogCardIds: Set<String>): Int =
        userCardIds.count { it !in catalogCardIds }

    fun countCardsByLanguage(
        languages: Iterable<String>,
        unknownLabel: String
    ): Map<String, Int> =
        languages.groupingBy { it.ifBlank { unknownLabel }.lowercase() }
            .eachCount()
            .toSortedMap()

    /** Same result as [countCardsByLanguage] from pre-aggregated SQL counts (no row list). */
    fun countCardsByLanguageCounts(
        countsByLanguage: Map<String, Int>,
        unknownLabel: String
    ): Map<String, Int> =
        countsByLanguage.entries
            .groupBy({ it.key.ifBlank { unknownLabel }.lowercase() }, { it.value })
            .mapValues { (_, counts) -> counts.sum() }
            .toSortedMap()
}
